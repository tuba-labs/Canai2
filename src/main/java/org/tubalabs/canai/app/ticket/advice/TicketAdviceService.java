package org.tubalabs.canai.app.ticket.advice;

import java.io.IOException;
import java.util.HashSet;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.function.Consumer;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.tubalabs.canai.app.board.data.BoardTicketManager;
import org.tubalabs.canai.app.board.registration.BoardBaseDbo;
import org.tubalabs.canai.app.prompts.BoardPromptManager;
import org.tubalabs.canai.app.restart.RestartAdmission;
import org.tubalabs.canai.app.restart.RestartAdmission.Operation;
import org.tubalabs.canai.app.restart.RestartAdmission.Permit;
import org.tubalabs.canai.app.settings.BoardSettingsManager;
import org.tubalabs.canai.board.investigation.AdviceStore;
import org.tubalabs.canai.board.investigation.Conversation;
import org.tubalabs.canai.board.investigation.ExchangeDbo.Status;
import org.tubalabs.canai.board.investigation.InvestigationConflict;
import org.tubalabs.canai.board.investigation.TurnDbo;
import org.tubalabs.canai.board.ticket.advice.AdviceContext;
import org.tubalabs.canai.board.ticket.advice.AdviceTopic;
import org.tubalabs.canai.board.ticket.evidence.EvidenceText;
import org.tubalabs.canai.board.ticket.persistence.TicketGitRepoStorage;
import org.tubalabs.canai.integration.ai.HarnessProgress;
import org.tubalabs.canai.integration.ai.prompts.contract.InvalidPromptReplyException;

@Service
@RequiredArgsConstructor
public class TicketAdviceService {
  private final BoardTicketManager tickets;
  private final BoardSettingsManager settings;
  private final BoardPromptManager prompts;
  private final RestartAdmission admission;
  private final AdviceRunner runner;
  private final Set<UUID> active = new HashSet<>();

  /** Historical topics remain readable after a new attempt replaces the blocker. */
  public Optional<Conversation> history(BoardBaseDbo board, AdviceTopic topic) throws IOException {
    final TicketGitRepoStorage repository = tickets.forBoard(board);
    final AdviceStore store = new AdviceStore(repository.checkout(), board.id(), topic);
    synchronized (active) {
      final Optional<Conversation> chat = store.read();
      if (!active.contains(topic.conversation(board.id())) && chat.flatMap(Conversation::latest)
          .filter(turn -> turn.attempt().status() == Status.RUNNING).isPresent()) {
        stop(store, chat.get().turns().getLast().message(), true, "Advice interrupted.");
        return store.read();
      }
      return chat;
    }
  }

  /** Pass the displayed revision (empty for a new topic). Interrupt the caller to stop. */
  public Conversation ask(BoardBaseDbo board, AdviceTopic topic, Optional<String> revision,
      String message, Consumer<HarnessProgress> progress) throws IOException {
    if (message.isBlank() || message.length() > 100000) {
      throw new IllegalArgumentException("Enter an advice question (100,000 characters).");
    }
    try (final Permit permit = admission.interactive(Operation.INVESTIGATION)) {
      final TicketGitRepoStorage tickets = this.tickets.forBoard(board);
      final AdviceContext context = AdviceContext.read(tickets, topic, settings.loadBranches(board),
          prompts::validateSaved);
      final AdviceStore store = new AdviceStore(tickets.checkout(), board.id(), topic);
      final UUID id = topic.conversation(board.id());
      synchronized (active) {
        if (!active.add(id)) {
          throw new InvestigationConflict("Advice is already running for this blocker.");
        }
      }
      try {
        final Conversation chat = store.begin(revision, EvidenceText.safe(message));
        try {
          runner.run(board, topic, store, chat, context, progress);
        } catch (final IOException | RuntimeException e) {
          fail(store, chat.turns().getLast().message(), e);
          throw e;
        }
        return store.read().orElseThrow();
      } finally {
        synchronized (active) {
          active.remove(id);
        }
      }
    }
  }

  private static void fail(AdviceStore store, TurnDbo turn, Exception failure) {
    final boolean interrupted = Thread.interrupted();
    try {
      final String error = failure instanceof InvalidPromptReplyException
          ? "Invalid advice reply." : "Advice failed. Check engine settings and the run log.";
      stop(store, turn, interrupted, interrupted ? "Advice interrupted." : error);
    } catch (final IOException | RuntimeException e) {
      failure.addSuppressed(e);
    } finally {
      if (interrupted) {
        Thread.currentThread().interrupt();
      }
    }
  }

  private static void stop(AdviceStore store, TurnDbo turn, boolean interrupted, String error)
      throws IOException {
    store.exchanges().finish(turn, interrupted ? Status.STOPPED : Status.FAILED,
        Optional.empty(), Optional.of(error));
  }
}
