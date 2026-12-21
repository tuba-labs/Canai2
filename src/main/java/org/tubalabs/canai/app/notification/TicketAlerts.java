package org.tubalabs.canai.app.notification;

import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.tubalabs.canai.board.ticket.TicketBlocker.Kind;
import org.tubalabs.canai.board.ticket.TicketId;
import org.tubalabs.canai.board.ticket.TicketMetadata;
import org.tubalabs.canai.board.ticket.TicketWorkflowChange;
import org.tubalabs.canai.board.ticket.TicketWorkflowChange.Failure;
import org.tubalabs.canai.board.ticket.TicketWorkflowChange.Interview;
import org.tubalabs.canai.board.ticket.TicketWorkflowChange.Transition;
import org.tubalabs.canai.board.ticket.boardstate.TicketStatus;
import org.tubalabs.canai.board.ticket.boardstate.TicketStatus.Running.Substates;
import org.tubalabs.canai.board.ticket.cancellation.TicketCancellationDbo;
import org.tubalabs.canai.board.ticket.cancellation.TicketCancellationDbo.State;
import org.tubalabs.canai.board.ticket.evidence.TicketLifecycle;
import org.tubalabs.canai.board.ticket.evidence.TicketSummary.Closure;
import org.tubalabs.canai.board.ticket.history.TicketTransitionDbo;
import org.tubalabs.canai.board.ticket.persistence.TicketGitRepoStorage;
import org.tubalabs.canai.integration.notification.Notification.Event;

record TicketAlerts(TicketGitRepoStorage store, TicketWorkflowChange change) {
  private static final Substates STEPS = TicketStatus.RUNNING.substate();

  Optional<OperationalAlert> read() {
    final TicketMetadata ticket = store.metadata(change.ticket());
    final boolean parked = ticket.status() == TicketStatus.RUNNING && !ticket.ready();
    return switch (change) {
      case Transition step -> ticket.version() == step.version()
          ? transition(ticket) : Optional.empty();
      case Interview interview -> store.input().current(ticket.id())
          .filter(round -> parked && interview.round().equals(round.id()))
          .map(round -> alert(Event.NEEDS_INPUT, round.id().toString(),
              round.yoloReview() ? "YOLO approval required" : round.maintenanceReview()
                  ? "Maintenance approval required" : "Needs human input"));
      case Failure failure -> parked ? failure(failure.exchange()) : Optional.empty();
    };
  }

  private Optional<OperationalAlert> transition(TicketMetadata ticket) {
    if (ticket.status() == TicketStatus.TEST) {
      return Optional.of(alert(Event.MANUAL_TEST, Integer.toString(ticket.responseVersion()),
          "Ready for manual testing · iteration " + ticket.responseVersion()));
    }
    if (ticket.status() == TicketStatus.DONE) {
      final TicketLifecycle life = TicketLifecycle.read(store, ticket);
      final String reference = life.transitions().isEmpty() ? Long.toString(ticket.version())
          : life.transitions().getLast().id().toString();
      return Optional.of(alert(Event.TICKET_CLOSED, reference, outcome(life.closure())));
    }
    if (ticket.status() != TicketStatus.RUNNING || ticket.ready()) {
      return Optional.empty();
    }
    if (ticket.ticketSubState().filter(STEPS.PREPARATION_FAILED::equals).isPresent()) {
      return Optional.of(alert(Event.EXECUTION_FAILURE, Long.toString(ticket.version()),
          "Release preparation failed"));
    }
    if (ticket.ticketSubState().filter(STEPS.AWAITING_ACCEPTANCE::equals).isPresent()) {
      final List<TicketTransitionDbo> changes = store.history().transitions(ticket.id());
      return changes.size() >= 2 && changes.get(changes.size() - 2).step()
          .filter(STEPS.RELEASING::equals).isPresent()
          ? Optional.of(alert(Event.EXECUTION_FAILURE, Long.toString(ticket.version()),
              "Release approval failed")) : Optional.empty();
    }
    return Optional.empty();
  }

  private Optional<OperationalAlert> failure(UUID exchange) {
    final Optional<TicketCancellationDbo> cleanup = store.cancellations().current(change.ticket());
    if (cleanup.isPresent()) {
      return cleanup.filter(TicketCancellationDbo::failed)
          .filter(job -> job.exchange().filter(exchange::equals).isPresent()).map(job ->
          alert(Event.EXECUTION_FAILURE, exchange.toString(),
              job.state() == State.INVALID_REPLY ? "Invalid cleanup reply" : "Cleanup failed"));
    }
    return store.blocker(change.ticket())
        .filter(blocker -> blocker.kind() != Kind.INTERVIEW)
        .filter(blocker -> exchange.equals(blocker.reference()))
        .map(blocker -> alert(Event.EXECUTION_FAILURE, exchange.toString(),
            blocker.kind() == Kind.AI_TESTS ? "AI tests failed"
                : blocker.kind() == Kind.INVALID_REPLY ? "Invalid AI reply" : "Execution failed"));
  }

  private OperationalAlert alert(Event event, String reference, String description) {
    final TicketId id = change.ticket();
    return new OperationalAlert(event, event + "/" + id + "/" + reference, id.value(),
        description, "tickets/" + id);
  }

  private static String outcome(Closure closure) {
    return switch (closure) {
      case COMPLETED -> "Ticket completed";
      case REVERTED -> "Change withdrawn from testing";
      case CANCELED -> "Ticket cancelled";
      case ARCHIVED_FAILURE -> "Archived after an invalid reply";
      case RELEASE_ACCEPTED -> "Release accepted";
      case RELEASE_ABANDONED -> "Release abandoned";
      case UNKNOWN -> "Ticket closed · outcome unconfirmed";
      case ACTIVE -> throw new IllegalArgumentException("Ticket is still active.");
    };
  }
}
