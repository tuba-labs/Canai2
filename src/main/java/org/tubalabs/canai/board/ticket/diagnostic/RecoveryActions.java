package org.tubalabs.canai.board.ticket.diagnostic;

import java.util.ArrayList;
import java.util.List;
import org.tubalabs.canai.board.ticket.TicketBlocker;
import org.tubalabs.canai.board.ticket.TicketMetadata;
import org.tubalabs.canai.board.ticket.TicketType;
import org.tubalabs.canai.board.ticket.boardstate.TicketStatus;
import org.tubalabs.canai.board.ticket.persistence.MergeRework;
import org.tubalabs.canai.board.ticket.persistence.TicketGitRepoStorage;

/** The controls offered for this failure, independent of diagnostic text. */
public record RecoveryActions(boolean retryQueued, boolean rework, boolean archive,
                              boolean cancel, boolean draftRecovery) {
  static RecoveryActions forBlocker(TicketGitRepoStorage store, TicketMetadata ticket,
      TicketBlocker blocker) {
    final boolean invalid = blocker.kind() == TicketBlocker.Kind.INVALID_REPLY;
    final boolean queued = invalid ? store.currentRetry(ticket.id()).isPresent() : ticket.ready();
    final boolean rework = !invalid
        && new MergeRework(store).available(ticket, blocker.reference());
    final boolean cancel = ticket.type() != TicketType.YOLO
        && ticket.ticketSubState().filter(TicketStatus.RUNNING.substate().REVERTING::equals)
            .isEmpty() && ticket.releaseCandidate().isEmpty();
    final boolean draft = !queued && !store.recoveries().linked(ticket.id(), blocker.reference());
    return new RecoveryActions(queued, rework, invalid && cancel && ticket.responseVersion() == 0,
        cancel && ticket.maintenance().isEmpty() && ticket.type() != TicketType.DREAMING
            && ticket.health().filter(state -> state.investigating()).isEmpty(), draft);
  }

  static RecoveryActions cleanup(boolean linked) {
    return new RecoveryActions(false, false, false, false, !linked);
  }

  String next(DiagnosticStep step, String advice) {
    if (retryQueued) {
      return "Retry is already queued. Canai will " + step.retryEffect();
    }
    if (!draftRecovery) {
      return "Review the linked recovery before retrying.";
    }
    if (rework) {
      return "Choose Rework on latest testing branch to keep the implementation and fix the"
          + " combined code on the ticket branch. Retry repeats the merge with the same"
          + " limits on which files can change.";
    }
    return advice.isEmpty() ? "Choose Retry to " + step.retryEffect() : advice;
  }

  List<String> otherOptions(DiagnosticStep step, String advice) {
    final List<String> options = new ArrayList<>();
    if (draftRecovery && !rework && !advice.isEmpty()) {
      final String retry = step == DiagnosticStep.CLEANUP ? "Retry cleanup" : "Retry";
      options.add("Use " + retry + " to " + step.retryEffect());
    }
    if (archive) {
      options.add("Move to history archives the failed ticket without cleaning up its changes.");
    }
    if (cancel) {
      options.add("Cancel ticket archives this ticket. Published changes get a separate"
          + " withdrawal ticket.");
    }
    if (draftRecovery) {
      options.add("Draft recovery ticket opens a separate proposal for manual review.");
    }
    return List.copyOf(options);
  }
}
