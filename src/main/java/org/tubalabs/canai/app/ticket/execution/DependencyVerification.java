package org.tubalabs.canai.app.ticket.execution;

import java.nio.file.Path;
import java.util.Map;
import org.tubalabs.canai.board.ticket.TicketId;
import org.tubalabs.canai.board.ticket.TicketMetadata;
import org.tubalabs.canai.board.ticket.boardstate.TicketStatus;
import org.tubalabs.canai.board.ticket.persistence.TicketGitRepoStorage;
import org.tubalabs.canai.board.ticket.work.DependencyReviewDbo;
import org.tubalabs.canai.board.ticket.work.DependencyReviewDbo.Choice;
import org.tubalabs.canai.board.ticket.work.TicketMergeDbo;
import org.tubalabs.canai.integration.git.GitMerges;
import org.tubalabs.canai.integration.git.GitMerges.Membership;
import org.tubalabs.canai.integration.git.GitMerges.Membership.Status;
import org.tubalabs.canai.integration.git.GitTicketWorkspace.Pin;

/** A decision is applicable only after a fresh replay yields the same disputed change. */
record DependencyVerification(TicketGitRepoStorage store, GitMerges git, Path repo,
                              Map<TicketMergeDbo, Membership> testing) {
  Membership inspect(Pin pin, TicketMergeDbo change) {
    return git.inspect(repo, pin, change.inputs().orElseThrow().target(),
        change.verified().orElseThrow());
  }

  boolean accepted(TicketMetadata ticket, Pin pin, TicketMergeDbo change, Membership result) {
    if (result.status() != Status.AMBIGUOUS) {
      return result.status() == Status.RETAINED;
    }
    if (ticket.ticketSubState().filter(TicketStatus.RUNNING.substate().IMPLEMENTING::equals)
        .isPresent() && store.reviews().correction(ticket.id()).filter(review ->
            applies(review, pin, change, result)).isPresent()) {
      return true;
    }
    return approved(pin, change, result);
  }

  boolean approved(Pin pin, TicketMergeDbo change, Membership result) {
    for (final TicketId owner : store.reviews().owners()) {
      for (final DependencyReviewDbo review : store.reviews().history(owner)) {
        if (review.choice() == Choice.APPROVE && applies(review, pin, change, result)) {
          return true;
        }
      }
    }
    return false;
  }

  private boolean applies(DependencyReviewDbo review, Pin pin, TicketMergeDbo change,
      Membership result) {
    return review.prerequisite().equals(change.ticketId())
        && review.baseline().equals(change.inputs().orElseThrow().target())
        && review.verified().equals(change.verified().orElseThrow())
        && review.files().equals(result.files()) && review.diff().equals(result.diff())
        && (review.reviewed().equals(pin.revision())
            || git.includes(pin.repository(), pin.revision(), review.reviewed()));
  }

  static String failure(Membership result, String location) {
    return location + switch (result.status()) {
      case MISSING, OUTDATED -> " change missing or reverted. Review and restore it.";
      case UNAVAILABLE -> " history unavailable. Check Git objects and ancestry.";
      case INVALID -> " evidence invalid. Check dependency records and branch history.";
      case FAILED -> " verification inconclusive. Check Git access and retry.";
      case AMBIGUOUS -> " changes need review.";
      case RETAINED -> throw new IllegalArgumentException("No verification failure.");
    };
  }
}
