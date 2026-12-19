package org.tubalabs.canai.app.ticket.advice;

import jakarta.annotation.PreDestroy;
import java.io.IOException;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.tubalabs.canai.app.ai.HarnessRunManager;
import org.tubalabs.canai.app.board.data.BoardTicketManager;
import org.tubalabs.canai.app.board.registration.BoardBaseDbo;
import org.tubalabs.canai.app.board.registration.BoardBaseService;
import org.tubalabs.canai.app.restart.RestartAdmission;
import org.tubalabs.canai.app.restart.RestartAdmission.Operation;
import org.tubalabs.canai.app.restart.RestartAdmission.Permit;
import org.tubalabs.canai.app.runtime.CanaiRuntimeDirectory;
import org.tubalabs.canai.app.ticket.advice.BlockerPrompt.Request;
import org.tubalabs.canai.board.ticket.advice.AdviceSubject;
import org.tubalabs.canai.board.ticket.advice.BlockerContext;
import org.tubalabs.canai.board.ticket.advice.BlockerMessageDbo;
import org.tubalabs.canai.board.ticket.evidence.EvidenceText;
import org.tubalabs.canai.board.ticket.persistence.TicketGitRepoStorage;
import org.tubalabs.canai.integration.ai.HarnessProgress;

@Service
@Slf4j
@RequiredArgsConstructor
public class BlockerChat {
  private final BoardTicketManager tickets;
  private final BoardBaseService boards;
  private final CanaiRuntimeDirectory runtime;
  private final BlockerPrompt prompts;
  private final AdviceThreads threads;
  private final RestartAdmission admission;
  private final HarnessRunManager runs;
  private final ExecutorService workers = Executors.newVirtualThreadPerTaskExecutor();
  private final Map<Attempt, AdviceRun> active = new ConcurrentHashMap<>();

  public AdviceConversation read(BoardBaseDbo board, AdviceSubject subject) throws IOException {
    final TicketGitRepoStorage store = tickets.forBoard(board);
    return store.readConsistently(subject.ticketId(), () -> {
      new BlockerContext(store, subject).current();
      return snapshot(store, subject);
    });
  }

  public AdviceConversation send(BoardBaseDbo board, AdviceSubject subject, String revision,
      String message) throws IOException {
    final TicketGitRepoStorage store = tickets.forBoard(board);
    final Path checkout = boards.sourceCheckoutDirectory(board);
    final Path logs = runtime.runs().resolve(board.id()).resolve("advice");
    return store.readConsistently(subject.ticketId(), () -> {
      final BlockerContext context = new BlockerContext(store, subject);
      final String evidence = context.current();
      final AdviceConversation chat = snapshot(store, subject);
      if (chat.live().isPresent() || !chat.revision().equals(revision)) {
        throw new ConversationChanged();
      }
      final String question = EvidenceText.safe(message);
      final Request request = prompts.prepare(board, context, evidence, chat.history(), question);
      final Permit permit = admission.interactive(Operation.ADVICE);
      try {
        final BlockerMessageDbo saved = store.blockerMessages().begin(subject,
            chat.history().size() + 1L, question, request.choice(), request.prompt().text());
        final Attempt key = new Attempt(store.checkout(), subject, saved.id());
        final AdviceRun run = new AdviceRun(store.blockerMessages(), saved, request, runs, threads);
        final List<BlockerMessageDbo> history = new ArrayList<>(chat.history());
        history.add(saved);
        final AdviceConversation started = new AdviceConversation(List.copyOf(history),
            Optional.of(run.progress()));
        start(key, run, permit, () -> run.execute(board, checkout, logs));
        return started;
      } catch (final RuntimeException | Error failure) {
        permit.close();
        throw failure;
      }
    });
  }

  private AdviceConversation snapshot(TicketGitRepoStorage store, AdviceSubject subject) {
    final List<BlockerMessageDbo> history = store.blockerMessages().history(subject);
    final Optional<HarnessProgress> live = history.isEmpty() || !history.getLast().pending()
        ? Optional.empty() : Optional.ofNullable(active.get(
            new Attempt(store.checkout(), subject, history.getLast().id())))
            .map(AdviceRun::progress);
    return new AdviceConversation(history, live);
  }

  private void start(Attempt key, AdviceRun run, Permit permit, Runnable work) {
    active.put(key, run);
    try {
      workers.execute(() -> {
        try (permit) {
          work.run();
        } catch (final RuntimeException failure) {
          log.error("Could not save advice for {}", key.subject(), failure);
        } finally {
          active.remove(key);
        }
      });
    } catch (final RuntimeException | Error failure) {
      active.remove(key);
      throw failure;
    }
  }

  @PreDestroy
  void close() {
    workers.shutdownNow();
    workers.close();
  }

  private record Attempt(Path checkout, AdviceSubject subject, UUID id) {
  }

  public static final class ConversationChanged extends RuntimeException {
  }
}
