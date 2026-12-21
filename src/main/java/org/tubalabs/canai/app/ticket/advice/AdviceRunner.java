package org.tubalabs.canai.app.ticket.advice;

import java.io.IOException;
import java.nio.file.Path;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import java.util.function.Consumer;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;
import org.tubalabs.canai.app.ai.HarnessRunManager;
import org.tubalabs.canai.app.board.registration.BoardBaseDbo;
import org.tubalabs.canai.app.board.registration.BoardBaseService;
import org.tubalabs.canai.app.prompts.BoardPromptManager;
import org.tubalabs.canai.app.runtime.CanaiRuntimeDirectory;
import org.tubalabs.canai.app.settings.BoardSettingsManager;
import org.tubalabs.canai.app.ticket.conversation.TicketSessionStore;
import org.tubalabs.canai.app.usage.Attempt;
import org.tubalabs.canai.board.investigation.AdviceStore;
import org.tubalabs.canai.board.investigation.Conversation;
import org.tubalabs.canai.board.investigation.Conversation.Turn;
import org.tubalabs.canai.board.investigation.ExchangeDbo.Status;
import org.tubalabs.canai.board.ticket.advice.AdviceContext;
import org.tubalabs.canai.board.ticket.advice.AdviceTopic;
import org.tubalabs.canai.board.ticket.evidence.EvidenceText;
import org.tubalabs.canai.integration.ai.AgentException;
import org.tubalabs.canai.integration.ai.ForkUnavailableException;
import org.tubalabs.canai.integration.ai.Harness;
import org.tubalabs.canai.integration.ai.HarnessProgress;
import org.tubalabs.canai.integration.ai.HarnessRegistry;
import org.tubalabs.canai.integration.ai.HarnessRequest;
import org.tubalabs.canai.integration.ai.HarnessResult;
import org.tubalabs.canai.integration.ai.HarnessRun;
import org.tubalabs.canai.integration.ai.prompts.PromptInput;
import org.tubalabs.canai.integration.ai.prompts.PromptType;
import org.tubalabs.canai.integration.ai.prompts.RenderedPrompt;

@Component
@RequiredArgsConstructor
class AdviceRunner {
  private final BoardBaseService boards;
  private final BoardSettingsManager settings;
  private final BoardPromptManager prompts;
  private final HarnessRegistry harnesses;
  private final HarnessRunManager runs;
  private final CanaiRuntimeDirectory runtime;
  private final TicketSessionStore sessions;
  private final AdviceThreads threads;

  record Updates(Consumer<HarnessProgress> progress, Consumer<HarnessRun> started) {
  }

  AdviceSession select(BoardBaseDbo board, AdviceTopic topic, Optional<Conversation> chat,
      AdviceContext context) throws IOException {
    final Optional<AdviceSession> saved = AdviceSession.saved(board.id(), topic, context, chat,
        sessions, threads).filter(session -> harnesses.find(session.engine().harness())
            .filter(Harness::enabled).isPresent());
    return saved.isPresent() ? saved.get() : fresh(board);
  }

  void run(BoardBaseDbo board, AdviceTopic topic, AdviceStore store, Turn turn,
      AdviceSession session, AdviceContext context, Updates updates)
      throws IOException {
    final String blocker = session.resume()
        ? "Continue discussing the same Needs input blocker on " + topic.ticket()
        : context.evidence();
    final PromptInput.Advice input = new PromptInput.Advice(blocker, turn.text());
    final RenderedPrompt prompt = prompts.forBoard(board).render(PromptType.ADVICE, input);
    try {
      invoke(board, topic, store, turn, session, prompt, updates);
    } catch (final ForkUnavailableException rejected) {
      if (!session.fork() || Thread.currentThread().isInterrupted()) {
        throw rejected;
      }
      final AdviceSession fresh = fresh(board);
      invoke(board, topic, store, store.freshAttempt(turn), fresh, prompt, updates);
    }
  }

  private AdviceSession fresh(BoardBaseDbo board) throws IOException {
    return new AdviceSession(settings.loadTicketDefaults(board).suggestedDesignEngine()
        .filter(choice -> harnesses.find(choice.harness()).filter(Harness::enabled).isPresent())
        .orElseThrow(() -> new AgentException("Choose an available Design engine.")),
        Optional.empty());
  }

  private void invoke(BoardBaseDbo board, AdviceTopic topic, AdviceStore store, Turn turn,
      AdviceSession session, RenderedPrompt prompt, Updates updates)
      throws IOException {
    final Harness harness = harnesses.find(session.engine().harness()).filter(Harness::enabled)
        .orElseThrow(() -> new AgentException("Advice engine unavailable."));
    final Path directory = runtime.runs().resolve(board.id()).resolve("advice")
        .resolve(turn.attempt().id().toString());
    final String text = EvidenceText.safe(prompt.text());
    store.exchanges().prepare(turn.message(), Optional.empty(), Optional.empty(),
        session.engine(), text);
    final HarnessRequest request = new HarnessRequest(session.engine(), text,
        boards.sourceCheckoutDirectory(board), directory, HarnessRequest.Access.READ_ONLY,
        updates.progress(), session.thread(), Optional.of((id, delta) -> {}));
    final HarnessResult result = runs.converse(board, harness, request, () -> {},
        updates.started(), Optional.empty(), new Attempt(board.id(), turn.attempt().id(),
            System.currentTimeMillis(), session.engine(), "Ask AI", Optional.of(topic.ticket()),
            List.of()));
    store.exchanges().record(turn.message(), result);
    prompt.validateReply(result.response());
    final UUID thread = session.validate(result);
    if (!session.resume()) {
      sessions.claimAdvice(board.id(), topic, thread);
    }
    threads.remember(new AdviceResumeDbo(board.id(), topic, turn.attempt().id(),
        result.usedEngine().orElse(session.engine()), thread), session.thread());
    store.exchanges().finish(turn.message(), Status.COMPLETED, Optional.of(thread),
        Optional.empty());
  }
}
