package org.tubalabs.canai.app.ticket.execution;

import java.io.IOException;
import java.nio.file.Path;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.tubalabs.canai.board.ticket.TicketBranchName;
import org.tubalabs.canai.board.ticket.report.ImplementationReport.Image;
import org.tubalabs.canai.board.ticket.subtask.SubtaskAttemptDbo;
import org.tubalabs.canai.board.ticket.subtask.SubtaskImageDbo;
import org.tubalabs.canai.board.ticket.subtask.SubtaskImages.Verified;
import org.tubalabs.canai.board.ticket.subtask.SubtaskProgressDbo;
import org.tubalabs.canai.board.ticket.subtask.SubtaskService;
import org.tubalabs.canai.board.ticket.subtask.SubtaskWorkflow;
import org.tubalabs.canai.integration.ai.prompts.contract.PromptReply.Sequential;
import org.tubalabs.canai.integration.git.GitFailure;
import org.tubalabs.canai.integration.git.GitOperationException;
import org.tubalabs.canai.integration.git.GitTicketWorkspace;
import org.tubalabs.canai.integration.git.GitTicketWorkspace.Checkout;

/** Serialized with testing calls and bound to the current worker's ticket and exchange. */
final class SubtaskCheckpoints {
  private final Path board;
  private final Path directory;
  private final AttemptDiagnostics attempt;
  private final GitTicketWorkspace git;
  private final List<String> names;
  private final boolean intermediate;
  private final SubtaskService items;
  private final SubtaskWorkflow workflow;
  private final TicketExecution run;
  private final SubtaskMedia media;

  SubtaskCheckpoints(TestingSession session, SubtaskMedia media) {
    this(session.execution(), session.plan().board(), session.directory(), session.attempt(),
        session.git(), session.contract().sequential(), media);
  }

  SubtaskCheckpoints(TicketExecution run, Path board, Path directory, AttemptDiagnostics attempt,
      GitTicketWorkspace git, boolean intermediate, SubtaskMedia media) {
    this.media = media;
    this.run = run;
    this.board = board;
    this.directory = directory;
    this.attempt = attempt;
    this.git = git;
    this.intermediate = intermediate;
    items = run.store().subtasks();
    names = items.names(run.id()).lines().toList();
    workflow = new SubtaskWorkflow(names);
  }

  boolean finish(Sequential reply, boolean legacy) {
    final SubtaskProgressDbo state = items.progress(run.id());
    if (state.sequence() > reply.sequence()) {
      // Recovery after recording the final action but before requeueing.
      return state.lastExchange().filter(attempt.exchange()::equals).isPresent()
          && state.batchStart().isEmpty() && state.pending().isEmpty();
    }
    if (state.pending().isPresent() && (state.affected() != reply.item()
        || !state.checks().equals(reply.evidence())
        || !reply.action().equals(state.affected() == state.item() ? "complete" : "correct"))) {
      return false;
    }
    if (state.sequence() != reply.sequence() || state.failure().isPresent()
        || legacy && !items.checkpoints(state).stream().map(event -> new Sequential.Checkpoint(
            event.item(), switch (event.outcome()) {
              case "Completed" -> "complete";
              case "Corrected" -> "correct";
              case SubtaskAttemptDbo.NO_CHANGE -> "no_change";
              default -> throw new IllegalStateException("Invalid intermediate checkpoint.");
            })).toList().equals(reply.checkpoints())) {
      return false;
    }
    if (!legacy && state.pending().isPresent()) {
      commit(state);
    } else {
      apply(new SubtaskCommand(reply.action(), reply.sequence(), reply.item(), reply.evidence(),
          List.of(), reply.images()), reply.screenshots());
    }
    return items.progress(run.id()).sequence() > state.sequence();
  }

  String apply(SubtaskCommand command) {
    return apply(command, List.of());
  }

  private String apply(SubtaskCommand command, List<Image> screenshots) {
    final SubtaskProgressDbo state = items.progress(run.id());
    if (command.action().equals("inspect") && command.item() > 0
        && command.item() <= state.total()) {
      return names.get(command.item() - 1) + "\n"
          + items.history(run.id(), command.item());
    }
    if (state.failure().isPresent()) {
      return "PAUSED Return failed with the item evidence.";
    }
    if (state.pending().isPresent()) {
      if (!command.action().equals("status") && (command.sequence() != state.sequence()
          || state.affected() != command.item() || !state.checks().equals(command.evidence())
          || !command.action().equals(state.affected() == state.item() ? "complete" : "correct")
          || !items.pendingImages(state).stream().map(SubtaskImageDbo::reference).toList()
              .equals(command.images()))) {
        return "BLOCKED Reconcile the pending checkpoint using status.";
      }
      return commit(state);
    }
    if (command.action().equals("status") || command.sequence() != state.sequence()) {
      return status(state);
    }
    if (command.action().equals("images") && !state.finished()
        && (command.item() == state.item() || completed(state, command.item()))) {
      try {
        return media.register(run, attempt.exchange(), command);
      } catch (final IOException | IllegalArgumentException invalid) {
        return "BLOCKED Check screenshot names, format, size and current item directory.";
      }
    }
    if (command.evidence().isBlank() || TestingSession.active(run).isPresent()) {
      return "BLOCKED Supply focused check evidence before integration.";
    }
    final boolean correction = command.action().equals("correct");
    if (correction ? !completed(state, command.item())
        : state.finished() || state.item() != command.item()) {
      return "BLOCKED Review the current item and completed history.";
    }
    if (intermediate && (command.action().equals("fail")
        || !correction && state.item() == state.total())) {
      return "BLOCKED Return this final item decision in the batch reply.";
    }
    final List<Verified> images;
    try {
      images = screenshots.isEmpty() ? media.select(run, attempt.exchange(), command)
          : media.collect(run, attempt.exchange(), screenshots);
    } catch (final IOException | IllegalArgumentException invalid) {
      return "BLOCKED Use verified image references from this attempt.";
    }
    if (command.action().equals("fail")) {
      return status(fail(state, command.evidence(), images));
    }
    if (command.action().equals("no_change")) {
      return status(unchanged(state, command.evidence(), images));
    }
    if (!correction && !command.action().equals("complete")) {
      return "BLOCKED Unknown item action.";
    }
    final SubtaskProgressDbo pending = state.toBuilder().affected(command.item())
        .pending(Optional.of(UUID.randomUUID())).checks(command.evidence())
        .head(checkout(state).head()).build();
    return commit(items.pending(state, pending, images));
  }

  private boolean completed(SubtaskProgressDbo state, int item) {
    return item > 0 && item < state.item() && items.history(run.id(), item).stream()
        .anyMatch(SubtaskAttemptDbo::completed);
  }

  private SubtaskProgressDbo unchanged(SubtaskProgressDbo state, String evidence,
      List<Verified> images) {
    final Checkout checkout = checkout(state);
    git.verifyImplementation(board, checkout);
    git.requireReviewed(checkout);
    final SubtaskProgressDbo next = workflow.unchanged(state, checkout.head(), evidence,
        attempt.exchange());
    return items.record(state, batch(state, next), state.item(), SubtaskAttemptDbo.NO_CHANGE,
        evidence, "", images);
  }

  private SubtaskProgressDbo fail(SubtaskProgressDbo state, String evidence,
      List<Verified> images) {
    git.isolateFailedItem(board, checkout(state));
    final UUID exchange = attempt.exchange();
    final SubtaskProgressDbo next = workflow.failed(state, exchange).toBuilder()
        .lastExchange(Optional.of(exchange)).build();
    return items.record(state, batch(state, next), state.item(), "Failed", evidence, "", images);
  }

  private String commit(SubtaskProgressDbo state) {
    final boolean correction = state.affected() != state.item();
    final String message = (correction ? "Correct " : "Complete ") + run.id().value()
        + " item " + state.affected() + " " + state.pending().orElseThrow();
    final String commit;
    try {
      commit = git.checkpoint(board, checkout(state), message);
    } catch (final GitOperationException problem) {
      if (problem.failure() != GitFailure.NO_TICKET_COMMIT) {
        throw problem;
      }
      items.pending(state, state.toBuilder().pending(Optional.empty()).affected(0).checks("")
          .build(), List.of());
      return correction ? "NO_CHANGES A correction requires a commit."
          : "NO_CHANGES Review the item. If already satisfied, use no_change with evidence.";
    }
    final SubtaskProgressDbo next = workflow.committed(state, commit).toBuilder()
        .lastExchange(Optional.of(attempt.exchange())).build();
    return status(items.record(state, batch(state, next), state.affected(),
        correction ? "Corrected" : "Completed", state.checks(), commit));
  }

  private SubtaskProgressDbo batch(SubtaskProgressDbo before, SubtaskProgressDbo next) {
    return next.toBuilder().batchStart(intermediate
        ? before.batchStart().or(() -> Optional.of(before.sequence())) : Optional.empty()).build();
  }

  private Checkout checkout(SubtaskProgressDbo state) {
    final String branch = TicketBranchName.forTicket(run.ticket().metadata());
    final Checkout actual = git.open(board, directory,
        branch, attempt.source().orElseThrow(), false);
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
