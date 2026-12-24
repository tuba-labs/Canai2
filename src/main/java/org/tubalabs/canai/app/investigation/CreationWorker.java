package org.tubalabs.canai.app.investigation;

import java.io.IOException;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.tubalabs.canai.app.board.data.BoardTicketManager;
import org.tubalabs.canai.app.board.registration.BoardBaseDbo;
import org.tubalabs.canai.app.restart.RestartAdmission;
import org.tubalabs.canai.app.restart.RestartAdmission.Operation;
import org.tubalabs.canai.app.restart.RestartAdmission.Permit;
import org.tubalabs.canai.app.ticket.edit.DraftEditing;
import org.tubalabs.canai.board.investigation.CreationLedger;
import org.tubalabs.canai.board.investigation.CreationStateDbo;
import org.tubalabs.canai.board.investigation.CreationStateDbo.Status;
import org.tubalabs.canai.board.investigation.InvestigationConflict;
import org.tubalabs.canai.board.investigation.InvestigationStore;
import org.tubalabs.canai.board.investigation.TicketCreation;

/** Own one plan independently from chat. Drain accepted writes at batch boundaries. */
@Slf4j
@RequiredArgsConstructor
final class CreationWorker {
  private final BoardBaseDbo board;
  private final InvestigationStore store;
  private final TicketCreation creation;
  private final BoardTicketManager tickets;
  private final InvestigationRunner runner;
  private final RestartAdmission admission;
  private Thread worker;
  private boolean generating;
  private volatile Status request;

  synchronized boolean running() {
    return worker != null;
  }

  synchronized CreationStateDbo progress() throws IOException {
    final CreationStateDbo state = creation.read();
    if (state.status() == Status.RUNNING && !running()) {
      return interrupted(state, Status.PAUSED, "");
    }
    return state;
  }

  private CreationStateDbo interrupted(CreationStateDbo state, Status status, String error)
      throws IOException {
    if (creation.reviewPending()) {
      final String reason = error.isEmpty() || error.equals(DraftEditing.WARNING)
          ? "" : " " + error;
      final String retry = status == Status.PAUSED
          ? " Resume with Edit AI drafts enabled to retry this batch." : "";
      error = DraftEditing.WARNING + reason + retry;
    } else if (error.isEmpty() && state.status() == Status.RUNNING && !running()) {
      error = "Interrupted. Resume to check the last batch before generating more.";
    }
    return state.toBuilder().status(status).error(error).build();
  }

  synchronized TicketCreation.History history() throws IOException {
    return creation.history();
  }

  synchronized void control(UUID revision, InvestigationRoom.Command command, String user,
      String feedback)
      throws IOException {
    final CreationStateDbo state = progress();
    if (!state.revision().equals(revision) || state.finished() || request != null
        || creation.plan().filter(plan -> !plan.board().equals(board.id())).isPresent()) {
      throw changed();
    }
    if ((command == InvestigationRoom.Command.REQUEST_CHANGES) == feedback.isBlank()
        || feedback.length() > 4000) {
      throw new IllegalArgumentException("Provide feedback only when requesting changes.");
    }
    switch (command) {
      case REJECT, REQUEST_CHANGES -> {
        if (running() || state.status() != Status.PLAN) {
          throw changed();
        }
        creation.decide(state, command.name(), user, feedback);
        creation.save(state.toBuilder().status(command == InvestigationRoom.Command.REJECT
            ? Status.REJECTED : Status.CHANGES_REQUESTED).build());
      }
      case APPROVE, RESUME -> {
        final boolean approve = command == InvestigationRoom.Command.APPROVE;
        if (running() || state.status() != (approve ? Status.PLAN : Status.PAUSED)) {
          throw changed();
        }
        creation.decide(state, command.name(), user, feedback);
        start(state.toBuilder().user(approve ? user : state.user()).build(), false);
      }
      case PAUSE -> {
        if (!running()) {
          throw changed();
        }
        creation.decide(state, command.name(), user, feedback);
        endGeneration(Status.PAUSED);
      }
      case STOP -> {
        creation.decide(state, command.name(), user, feedback);
        if (running()) {
          endGeneration(Status.STOPPED);
        } else if (state.status() == Status.PLAN) {
          creation.save(state.toBuilder().status(Status.STOPPED).build());
        } else {
          start(state, true);
        }
      }
    }
  }

  private void endGeneration(Status status) {
    request = status;
    if (generating) {
      worker.interrupt();
    }
  }

  private static InvestigationConflict changed() {
    return new InvestigationConflict("Ticket creation changed. Review its current progress.");
  }

  private void start(CreationStateDbo previous, boolean stopping) throws IOException {
    final Permit permit = admission.interactive(Operation.SUGGESTION, board);
    try {
      final CreationStateDbo state = creation.save(previous.toBuilder().status(Status.RUNNING)
          .error("").build());
      request = stopping ? Status.STOPPED : null;
      worker = Thread.ofVirtual().start(() -> execute(permit, state));
    } catch (final IOException | RuntimeException | Error failure) {
      request = null;
      permit.close();
      throw failure;
    }
  }

  private void execute(Permit permit, CreationStateDbo initial) {
    String error = "";
    try {
      final CreationLedger ledger = creation.ledger(tickets.forBoard(board));
      ledger.recover(initial);
      while (request == null) {
        final CreationStateDbo state = creation.read();
        if (state.finished()) {
          break;
        }
        if (state.registered() + ledger.edits().size() >= creation.maximum()) {
          creation.save(state.toBuilder().status(Status.LIMIT).build());
          break;
        }
        generate(ledger, state);
        if (request != null) {
          ledger.recover(state);
          break;
        }
        ledger.publish(state);
        final Permit next = admission.interactive(Operation.SUGGESTION, board);
        permit.close();
        permit = next;
      }
    } catch (final IOException | RuntimeException failure) {
      log.warn("Ticket creation interrupted for {}", initial.attempt(), failure);
      error = failure instanceof InvestigationConflict ? failure.getMessage()
          : "Plan interrupted. Check the engine and storage before resuming.";
    } finally {
      Thread.interrupted();
      try {
        finish(error);
      } finally {
        permit.close();
      }
    }
  }

  private void generate(CreationLedger ledger, CreationStateDbo state) throws IOException {
    synchronized (this) {
      if (request != null) {
        return;
      }
      generating = true;
    }
    try (final CreationSession session = new CreationSession(board, state,
        creation.maximum(), ledger, () -> request == null)) {
      runner.generate(board, store, creation, state, session);
    } catch (final IOException | RuntimeException failure) {
      if (request == null) {
        throw failure;
      }
      // A submitted batch can outlive its acknowledgement. Recover it before pausing.
    } finally {
      synchronized (this) {
        generating = false;
        Thread.interrupted();
      }
    }
  }

  private synchronized void finish(String error) {
    try {
      final CreationStateDbo state = creation.read();
      if (!state.finished()) {
        final Status next = request == Status.STOPPED && error.isEmpty()
            ? Status.STOPPED : Status.PAUSED;
        creation.save(interrupted(state, next, error));
      }
    } catch (final IOException failure) {
      log.error("Could not save ticket creation status", failure);
    } finally {
      worker = null;
      request = null;
    }
  }
}
