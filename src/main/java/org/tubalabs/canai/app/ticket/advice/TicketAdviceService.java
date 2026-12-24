package org.tubalabs.canai.app.ticket.advice;

import java.io.IOException;
import java.util.HashMap;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.function.Consumer;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.tubalabs.canai.app.board.data.BoardTicketManager;
import org.tubalabs.canai.app.board.registration.BoardBaseDbo;
import org.tubalabs.canai.app.restart.RestartAdmission;
import org.tubalabs.canai.app.restart.RestartAdmission.Operation;
import org.tubalabs.canai.app.restart.RestartAdmission.Permit;
import org.tubalabs.canai.app.settings.BoardSettingsManager;
import org.tubalabs.canai.app.ticket.conversation.TicketConversationLookup;
import org.tubalabs.canai.app.ticket.execution.DependencyGate;
import org.tubalabs.canai.app.ticket.execution.DependencyGate.Decision;
import org.tubalabs.canai.board.investigation.AdviceStore;
import org.tubalabs.canai.board.investigation.Conversation;
import org.tubalabs.canai.board.investigation.ExchangeDbo.Status;
import org.tubalabs.canai.board.investigation.InvestigationConflict;
import org.tubalabs.canai.board.ticket.TicketMetadata;
import org.tubalabs.canai.board.ticket.advice.AdviceContext;
import org.tubalabs.canai.board.ticket.advice.AdviceTopic;
import org.tubalabs.canai.board.ticket.boardstate.TicketStatus;
import org.tubalabs.canai.board.ticket.evidence.EvidenceText;
import org.tubalabs.canai.board.ticket.persistence.TicketGitRepoStorage;
import org.tubalabs.canai.integration.ai.HarnessProgress;

@Service
@RequiredArgsConstructor
public class TicketAdviceService {
  private final BoardTicketManager tickets;
  private final BoardSettingsManager settings;
  private final TicketConversationLookup origins;
  private final RestartAdmission admission;
  private final AdviceRunner runner;
  private final DependencyGate dependencies;
  private final Map<UUID, AdviceRun> active = new HashMap<>();

  record Snapshot(Optional<Conversation> history, Optional<HarnessProgress> progress) {
  }

  /** Historical topics remain readable after a new attempt replaces the blocker. */
  public Optional<Conversation> history(BoardBaseDbo board, AdviceTopic topic) throws IOException {
    return snapshot(board, topic).history();
  }

  Snapshot snapshot(BoardBaseDbo board, AdviceTopic topic) throws IOException {
    final TicketGitRepoStorage repository = tickets.forBoard(board);
    final AdviceStore store = new AdviceStore(repository.checkout(), board.id(), topic);
    synchronized (active) {
      final AdviceRun running = active.get(topic.conversation(board.id()));
      if (running != null) {
        // Keep a rejected fork and its replacement attempt in one running turn while polling.
        return new Snapshot(Optional.of(running.chat()), Optional.of(running.progress()));
      }
      final Optional<Conversation> chat = store.read();
      if (chat.flatMap(Conversation::latest)
          .filter(turn -> turn.attempt().status() == Status.RUNNING).isPresent()) {
        store.exchanges().finish(chat.orElseThrow().turns().getLast().message(), Status.STOPPED,
            Optional.empty(), Optional.of("Advice interrupted."));
        return new Snapshot(store.read(), Optional.empty());
      }
      return new Snapshot(chat, Optional.empty());
    }
  }

  /** Pass the displayed revision (empty for a new topic). Interrupt the caller to stop. */
  public Conversation ask(BoardBaseDbo board, AdviceTopic topic, Optional<String> revision,
      String message, Consumer<HarnessProgress> progress) throws IOException {
    try (final AdviceRun run = begin(board, topic, revision, message)) {
      return run.execute(progress);
    }
  }

  Optional<AdviceContext> dependency(BoardBaseDbo board, TicketGitRepoStorage store,
      AdviceTopic topic) {
    if (topic.question().isPresent() || store.blocker(topic.ticket()).isPresent()
        || store.cancellations().current(topic.ticket()).isPresent()) {
      return Optional.empty();
    }
    final TicketMetadata ticket = store.metadata(topic.ticket());
    if (ticket.status() != TicketStatus.RUNNING) {
      return Optional.empty();
    }
    final Decision decision = dependencies.display(board, store).forCard(ticket);
    if (!decision.needsInput()
        || !decision.adviceReference(ticket.version()).equals(topic.reference())) {
      return Optional.empty();
    }
    final String recovery = decision.refreshRevision().isPresent()
        ? "Refresh preserves the previous checkout and restarts from current testing."
        : "Resolve the prerequisite problem before resuming. Review the linked tickets.";
    return Optional.of(new AdviceContext(EvidenceText.safe(ticket.title() + "\n"
        + decision.reason() + "\n" + decision.blockers() + "\n" + recovery), Optional.empty()));
  }

  AdviceRun begin(BoardBaseDbo board, AdviceTopic topic, Optional<String> revision,
      String message) throws IOException {
    if (message.isBlank() || message.length() > 100000) {
      throw new IllegalArgumentException("Enter an advice question (100,000 characters).");
    }
    final TicketGitRepoStorage repository = tickets.forBoard(board);
    final Optional<AdviceContext> dependency = dependency(board, repository, topic);
    final AdviceContext context = dependency.isPresent() ? dependency.orElseThrow()
        : AdviceContext.read(repository, topic, settings.loadBranches(board),
            blocker -> origins.exchange(repository, topic.ticket(), blocker, topic.question()));
    final AdviceStore store = new AdviceStore(repository.checkout(), board.id(), topic);
    final UUID id = topic.conversation(board.id());
    final Permit permit = admission.interactive(Operation.ADVICE, board);
    try {
      synchronized (active) {
        if (active.containsKey(id)) {
          throw new InvestigationConflict("Advice is already running for this blocker.");
        }
        final AdviceSession session = runner.select(board, topic, store.reviewed(revision),
            context);
        final Conversation chat = store.begin(revision, EvidenceText.safe(message));
        final AdviceRun run = new AdviceRun(board, topic, store, chat, session, context,
            runner, permit, () -> release(id));
        active.put(id, run);
        return run;
      }
    } catch (final IOException | RuntimeException | Error failure) {
      permit.close();
      throw failure;
    }
  }

  private void release(UUID id) {
    synchronized (active) {
      active.remove(id);
    }
  }
}
