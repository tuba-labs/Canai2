package org.tubalabs.canai.http;

import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.tubalabs.canai.board.ticket.TicketMetadata;
import org.tubalabs.canai.board.ticket.persistence.TicketDataException;
import org.tubalabs.canai.board.ticket.persistence.TicketGitRepoStorage;
import org.tubalabs.canai.board.ticket.work.TicketRepairDbo;
import org.tubalabs.canai.board.ticket.work.TicketRepairDbo.Operation;

public record TicketRepairView(Optional<Action> action, List<TicketRepairDbo> history) {
  public static TicketRepairView read(TicketGitRepoStorage store, TicketMetadata ticket,
      Optional<UUID> executionError) {
    try {
      final Optional<Action> action = executionError
          .flatMap(id -> store.repairs().offered(ticket, id))
          .flatMap(Action::forOperation);
      return new TicketRepairView(action, store.repairs().history(ticket.id()).reversed());
    } catch (final TicketDataException unavailable) {
      return new TicketRepairView(Optional.empty(), List.of());
    }
  }

  public boolean build() {
    return action.filter(item -> item.operation() == Operation.BUILD).isPresent();
  }

  public record Action(Operation operation, String label, String resumption) {
    static Optional<Action> forOperation(Operation operation) {
      return switch (operation) {
        case CHECKOUT -> Optional.of(new Action(operation, "Restore Git base and retry",
            "After verifying the restored base and checkout, Canai automatically retries"
                + " the failed step."));
        case MERGE -> Optional.of(new Action(operation, "Recreate merge checkout and retry",
            "After verifying the new checkout against both saved commits, Canai automatically"
                + " retries the merge."));
        case BUILD -> Optional.of(new Action(operation, "Repair build and resume",
            "Canai applies source edits and automatically resumes implementation only after"
                + " Verify build repair and Git checks pass."));
        case EXECUTION -> Optional.empty();
      };
    }
  }

  public String label(TicketRepairDbo attempt) {
    return switch (attempt.state()) {
      case QUEUED -> "Repair queued";
      case RUNNING -> "Repair running";
      case FAILED -> "Repair unsuccessful";
      case VERIFIED -> "Repair verified";
    };
  }

  public boolean pending() {
    return !history.isEmpty() && history.getFirst().pending();
  }
}
