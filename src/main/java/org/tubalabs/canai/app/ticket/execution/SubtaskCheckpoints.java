package org.tubalabs.canai.app.ticket.execution;

import java.util.Optional;
import java.util.UUID;
import org.tubalabs.canai.board.ticket.TicketBranchName;
import org.tubalabs.canai.board.ticket.subtask.SubtaskAttemptDbo;
import org.tubalabs.canai.board.ticket.subtask.SubtaskProgressDbo;
import org.tubalabs.canai.board.ticket.subtask.SubtaskService;
import org.tubalabs.canai.board.ticket.subtask.SubtaskWorkflow;
import org.tubalabs.canai.integration.git.GitFailure;
import org.tubalabs.canai.integration.git.GitOperationException;
import org.tubalabs.canai.integration.git.GitTicketWorkspace.Checkout;

/** Serialized with testing calls and bound to the current worker's ticket and exchange. */
final class SubtaskCheckpoints {
  private final TestingSession session;
  private final SubtaskService items;
  private final SubtaskWorkflow workflow;
  private final TicketExecution run;

  SubtaskCheckpoints(TestingSession session) {
    this.session = session;
    run = session.execution();
    items = run.store().subtasks();
    workflow = new SubtaskWorkflow(session.items());
  }

  String apply(SubtaskCommand command) {
    final SubtaskProgressDbo state = items.progress(run.id());
    if (command.action().equals("inspect") && command.item() > 0
        && command.item() <= state.total()) {
      return session.items().get(command.item() - 1) + "\n"
          + items.history(run.id(), command.item());
    }
    if (state.failure().isPresent()) {
      return "PAUSED Return failed with the item evidence.";
    }
    if (state.pending().isPresent()) {
      return commit(state);
    }
    if (command.action().equals("status") || command.sequence() != state.sequence()) {
      return status(state);
    }
    if (command.evidence().isBlank() || TestingSession.active(run).isPresent()) {
      return "BLOCKED Supply focused check evidence before integration.";
    }
    final boolean correction = command.action().equals("correct");
    if (correction ? !completed(state, command.item())
        : state.finished() || state.item() != command.item()) {
      return "BLOCKED Review the current item and completed history.";
    }
    if (command.action().equals("fail")) {
      return status(fail(state, command.evidence()));
    }
    if (command.action().equals("no_change")) {
      return status(unchanged(state, command.evidence()));
    }
    if (!correction && !command.action().equals("complete")) {
      return "BLOCKED Unknown item action.";
    }
    final SubtaskProgressDbo pending = state.toBuilder().affected(command.item())
        .pending(Optional.of(UUID.randomUUID())).checks(command.evidence())
        .head(checkout(state).head()).build();
    return commit(items.save(state, pending));
  }

  private boolean completed(SubtaskProgressDbo state, int item) {
    return item > 0 && item < state.item() && items.history(run.id(), item).stream()
        .anyMatch(SubtaskAttemptDbo::completed);
  }

  private SubtaskProgressDbo unchanged(SubtaskProgressDbo state, String evidence) {
    final Checkout checkout = checkout(state);
    session.git().verifyImplementation(session.plan().board(), checkout);
    session.git().requireReviewed(checkout);
    final SubtaskProgressDbo next = workflow.unchanged(state, checkout.head(), evidence,
        session.attempt().exchange());
    return items.record(state, next, state.item(), SubtaskAttemptDbo.NO_CHANGE, evidence, "");
  }

  private SubtaskProgressDbo fail(SubtaskProgressDbo state, String evidence) {
    session.git().isolateFailedItem(session.plan().board(), checkout(state));
    final UUID exchange = session.attempt().exchange();
    final SubtaskProgressDbo next = workflow.failed(state, exchange).toBuilder()
        .lastExchange(Optional.of(exchange)).build();
    return items.record(state, next, state.item(), "Failed", evidence, "");
  }

  private String commit(SubtaskProgressDbo state) {
    final boolean correction = state.affected() != state.item();
    final String message = (correction ? "Correct " : "Complete ") + run.id().value()
        + " item " + state.affected() + " " + state.pending().orElseThrow();
    final String commit;
    try {
      commit = session.git().checkpoint(session.plan().board(), checkout(state), message);
    } catch (final GitOperationException problem) {
      if (problem.failure() != GitFailure.NO_TICKET_COMMIT) {
        throw problem;
      }
      items.save(state, state.toBuilder().pending(Optional.empty()).affected(0).checks("").build());
      return correction ? "NO_CHANGES A correction requires a commit."
          : "NO_CHANGES Review the item. If already satisfied, use no_change with evidence.";
    }
    final SubtaskProgressDbo next = workflow.committed(state, commit).toBuilder()
        .lastExchange(Optional.of(session.attempt().exchange())).build();
    return status(items.record(state, next, state.affected(),
        correction ? "Corrected" : "Completed", state.checks(), commit));
  }

  private Checkout checkout(SubtaskProgressDbo state) {
    final String branch = TicketBranchName.forTicket(run.ticket().metadata());
    final Checkout actual = session.git().open(session.plan().board(), session.directory(),
        branch, session.attempt().source().orElseThrow(), false);
    final String expected = state.head().isEmpty() ? actual.base() : state.head();
    if (state.pending().isEmpty() && !actual.head().equals(expected)) {
      throw GitFailure.SOURCE_CHANGED.failure();
    }
    return actual.toBuilder().head(expected).build();
  }

  private static String status(SubtaskProgressDbo state) {
    final String action = state.failure().isPresent() ? "PAUSED"
        : state.finished() ? "VERIFY" : "CONTINUE";
    return action + " sequence=" + state.sequence() + " head=" + state.head()
        + " attempts=" + state.attempts() + " " + state.label();
  }
}
