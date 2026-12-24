package org.tubalabs.canai.app.ticket.execution;

import java.util.Optional;
import org.tubalabs.canai.board.ticket.TicketId;
import org.tubalabs.canai.board.ticket.TicketMetadata;
import org.tubalabs.canai.board.ticket.TicketType;
import org.tubalabs.canai.board.ticket.boardstate.TicketStatus;
import org.tubalabs.canai.board.ticket.boardstate.TicketStatus.Running.Substates;
import org.tubalabs.canai.board.ticket.evidence.TicketLifecycle;
import org.tubalabs.canai.board.ticket.evidence.TicketSummary.Closure;
import org.tubalabs.canai.board.ticket.persistence.TicketGitRepoStorage;
import org.tubalabs.canai.board.ticket.testablegoal.ManualTestResults;
import org.tubalabs.canai.board.ticket.work.TicketMergeDbo;
import org.tubalabs.canai.integration.git.GitMerges.Membership;

record DependencyEvidence(TicketGitRepoStorage store) {
  private static final Substates STEPS = TicketStatus.RUNNING.substate();

  void requireAccepted(TicketId id) {
    store.readConsistently(id, () -> {
      final TicketMetadata ticket = store.metadata(id);
      final boolean feature = ticket.type() == TicketType.TEST_FEATURE;
      final boolean review = store.reviewOnly(id, ticket.responseVersion());
      if (ticket.status() != TicketStatus.DONE) {
        final boolean attention = store.blocker(id).isPresent()
            || ManualTestResults.read(store, ticket).failed();
        throw new Waiting(id, review ? "waiting for review acceptance."
            : feature ? "waiting for feature report acceptance."
            : "waiting for maintenance verification and acceptance.", attention);
      }
      final Closure closure = TicketLifecycle.read(store, ticket).closure();
      if (closure != Closure.COMPLETED) {
        throw new Waiting(id, review ? "review acceptance missing."
            : feature ? "feature report acceptance missing."
            : "maintenance canceled or acceptance evidence missing.");
      }
      return true;
    });
  }

  TicketMergeDbo checkpoint(TicketId id) {
    return store.readConsistently(id, () -> {
      final TicketMetadata ticket = store.metadata(id);
      if (!ticket.type().implementation()) {
        throw new Waiting(id, "choose an implementation ticket on this board.");
      }
      store.batches().pending(id).ifPresent(reason -> {
        throw new Waiting(id, reason);
      });
      if (ticket.status() == TicketStatus.DONE) {
        final Closure closure = TicketLifecycle.read(store, ticket).closure();
        if (closure != Closure.COMPLETED) {
          throw new Waiting(id, closed(closure));
        }
      } else if (ticket.status() != TicketStatus.TEST) {
        throw pending(ticket);
      }
      if (ManualTestResults.read(store, ticket).failed()) {
        throw new Waiting(id, "manual test failed. Correct the change and merge again.");
      }
      return store.tested(id, ticket.responseVersion()).filter(merge -> merge.inputs()
          .filter(refs -> refs.tag().isEmpty()).isPresent()).orElseThrow(() ->
              new Waiting(id, "restore the verified testing checkpoint."));
    });
  }

  static String failure(Membership result, String location) {
    return location + switch (result) {
      case MISSING, OUTDATED -> " missing the verified commit. Restore the prerequisite history.";
      case UNAVAILABLE -> " history unavailable. Check Git objects and ancestry.";
      case INVALID -> " evidence invalid. Check dependency records and branch history.";
      case FAILED -> " verification inconclusive. Check Git access and retry.";
      case RETAINED -> throw new IllegalArgumentException("No verification failure.");
    };
  }

  private static String closed(Closure closure) {
    return switch (closure) {
      case REVERTED -> "change reverted. Restore it or replace this prerequisite.";
      case CANCELED -> "canceled. Replace this prerequisite.";
      case ARCHIVED_FAILURE -> "archived after failure. Replace this prerequisite.";
      default -> "completion unverified. Check ticket history and testing evidence.";
    };
  }

  private Waiting pending(TicketMetadata ticket) {
    final TicketId id = ticket.id();
    if (ticket.ticketSubState().filter(STEPS.REVERTING::equals).isPresent()) {
      return new Waiting(id, "revert in progress. Review the prerequisite.");
    }
    if (ticket.ticketSubState().filter(STEPS.CANCELING::equals).isPresent()) {
      return new Waiting(id, "cancellation in progress. Review the prerequisite.");
    }
    final Optional<String> blocker = store.blocker(id).filter(item -> !ticket.ready())
        .map(item -> switch (item.kind()) {
          case AI_TESTS -> "review failed AI tests and decide how to continue.";
          case INTERVIEW -> "answer the interview and wait for the testing merge.";
          case INVALID_REPLY, EXECUTION_ERROR -> "work failed. Resolve the failure and retry.";
        });
    return blocker.map(reason -> new Waiting(id, reason)).orElseGet(() -> new Waiting(id,
        ticket.responseVersion() > 0 ? "wait for a verified correction on testing."
            : "wait for a verified testing merge.", false));
  }

  static final class Waiting extends RuntimeException {
    private final TicketId id;
    private final String reason;
    private final boolean needsInput;

    Waiting(TicketId id, String reason) {
      this(id, reason, true);
    }

    Waiting(TicketId id, String reason, boolean needsInput) {
      super(id + " · " + reason);
      this.id = id;
      this.reason = reason;
      this.needsInput = needsInput;
    }

    boolean needsInput() {
      return needsInput;
    }

    String reasonFor(TicketId target) {
      return id.equals(target) ? reason : getMessage();
    }
  }
}
