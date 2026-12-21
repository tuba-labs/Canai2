package org.tubalabs.canai.board.ticket.recovery;

import java.util.Optional;
import org.tubalabs.canai.board.ticket.TicketMetadata;
import org.tubalabs.canai.board.ticket.TicketType;
import org.tubalabs.canai.board.ticket.boardstate.TicketStatus;
import org.tubalabs.canai.board.ticket.evidence.TicketLifecycle;
import org.tubalabs.canai.board.ticket.evidence.TicketSummary.Closure;
import org.tubalabs.canai.board.ticket.persistence.TicketGitRepoStorage;
import org.tubalabs.canai.board.ticket.testablegoal.ManualTestReadiness;

/** A successful ticket is evidence. Only the operator can confirm the affected environment. */
public record RecoveryStatus(TicketRecoveryDbo link, String message, boolean replaceable,
                             Optional<String> confirmation) {
  static RecoveryStatus inspect(TicketGitRepoStorage store, TicketRecoveryDbo link) {
    final TicketMetadata ticket = store.metadata(link.recovery());
    final boolean done = ticket.status() == TicketStatus.DONE;
    final boolean testing = ticket.status() == TicketStatus.TEST;
    if (!done && !testing) {
      return waiting(link, "Recovery is still open. Resolve any errors on that ticket.", false);
    }
    final TicketLifecycle lifecycle = TicketLifecycle.read(store, ticket);
    if (done && lifecycle.closure() != Closure.COMPLETED) {
      return waiting(link, "Recovery ended without verified completion.", true);
    }
    final String evidence;
    if (ticket.type() == TicketType.MAINTENANCE && lifecycle.acceptedMaintenance()) {
      evidence = "Maintenance verified and accepted. Inspection alone may leave work outstanding.";
    } else if (ticket.type() == TicketType.IMPLEMENTATION && lifecycle.tested().isPresent()
        && ManualTestReadiness.check(store, ticket) == ManualTestReadiness.PASSED) {
      evidence = "Tests passed for " + lifecycle.tested().orElseThrow()
          + ". Verify the fix is active, including any required deployment or Canai restart.";
    } else {
      return waiting(link, "Waiting for verified work and successful human testing"
          + " or maintenance acceptance.", done);
    }
    final String confirmation = link.id() + "." + ticket.version() + "."
        + lifecycle.tested().orElse("accepted");
    return new RecoveryStatus(link, evidence, done, Optional.of(confirmation));
  }

  static RecoveryStatus waiting(TicketRecoveryDbo link, String message, boolean replaceable) {
    return new RecoveryStatus(link, message, replaceable, Optional.empty());
  }
}
