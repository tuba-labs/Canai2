package org.tubalabs.canai.app.notification;

import java.util.List;
import java.util.Optional;
import org.tubalabs.canai.board.ticket.TicketBlocker;
import org.tubalabs.canai.board.ticket.TicketId;
import org.tubalabs.canai.board.ticket.TicketMetadata;
import org.tubalabs.canai.board.ticket.boardstate.TicketStatus;
import org.tubalabs.canai.board.ticket.boardstate.TicketStatus.Running.Substates;
import org.tubalabs.canai.board.ticket.cancellation.TicketCancellationDbo;
import org.tubalabs.canai.board.ticket.cancellation.TicketCancellationDbo.State;
import org.tubalabs.canai.board.ticket.evidence.TicketLifecycle;
import org.tubalabs.canai.board.ticket.evidence.TicketSummary.Closure;
import org.tubalabs.canai.board.ticket.history.TicketTransitionDbo;
import org.tubalabs.canai.board.ticket.persistence.TicketGitRepoStorage;
import org.tubalabs.canai.integration.notification.Notification.Event;

record TicketAlerts(TicketGitRepoStorage store, TicketId id) {
  private static final Substates STEPS = TicketStatus.RUNNING.substate();

  Optional<OperationalAlert> read() {
    final TicketMetadata ticket = store.metadata(id);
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
      final List<TicketTransitionDbo> changes = store.history().transitions(id);
      return changes.size() >= 2 && changes.get(changes.size() - 2).step()
          .filter(STEPS.RELEASING::equals).isPresent()
          ? Optional.of(alert(Event.EXECUTION_FAILURE, Long.toString(ticket.version()),
              "Release approval failed")) : Optional.empty();
    }
    final Optional<TicketCancellationDbo> cleanup = store.cancellations().current(id);
    if (cleanup.isPresent()) {
      return cleanup.filter(TicketCancellationDbo::failed).map(job ->
          alert(Event.EXECUTION_FAILURE, job.exchange().orElseThrow().toString(),
              job.state() == State.INVALID_REPLY ? "Invalid cleanup reply" : "Cleanup failed"));
    }
    return store.blocker(id).map(this::blocker);
  }

  private OperationalAlert blocker(TicketBlocker blocker) {
    final String reference = blocker.reference().toString();
    return switch (blocker.kind()) {
      case INTERVIEW -> alert(Event.NEEDS_INPUT, reference, "Needs human input");
      case INVALID_REPLY -> alert(Event.EXECUTION_FAILURE, reference, "Invalid AI reply");
      case EXECUTION_ERROR -> alert(Event.EXECUTION_FAILURE, reference, "Execution failed");
    };
  }

  private OperationalAlert alert(Event event, String reference, String description) {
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
