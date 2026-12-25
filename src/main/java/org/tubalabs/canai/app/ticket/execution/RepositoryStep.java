package org.tubalabs.canai.app.ticket.execution;

import java.util.Optional;
import lombok.RequiredArgsConstructor;
import org.tubalabs.canai.app.settings.BoardProjectTrust;
import org.tubalabs.canai.board.ticket.prompts.TicketDiagnosticDbo;
import org.tubalabs.canai.board.ticket.prompts.TicketDiagnosticDbo.Origin;
import org.tubalabs.canai.board.ticket.prompts.TicketDiagnosticDbo.TicketDiagnosticDboBuilder;
import org.tubalabs.canai.integration.git.GitCommandException;
import org.tubalabs.canai.integration.git.GitOperationException;
import org.tubalabs.canai.integration.git.GitRemoteException;
import org.tubalabs.canai.integration.git.GitRemoteProblem;
import org.tubalabs.canai.integration.github.GitHubAppException;
import org.tubalabs.canai.integration.github.GitHubRepositoryAccessException;

@RequiredArgsConstructor
enum RepositoryStep {
  CHECKOUT_FAILED(Origin.CHECKOUT, "Prepare ticket checkout", "Pinned ticket workspace.",
      "Ticket selected. Harness not started.", "Workspace may be incomplete."),
  MERGE_PREPARATION_FAILED(Origin.CHECKOUT, "Prepare integration checkout",
      "Workspace with pinned source and target.", "Integration queued. Harness not started.",
      "Workspace may be incomplete."),
  IMPLEMENTATION_FAILED(Origin.GIT, "Verify and publish ticket branch",
      "Verified ticket commit on the local branch.", "Implementation reply validated.",
      "Local branch state unconfirmed."),
  VERIFICATION_FAILED(Origin.GIT, "Verify integration result",
      "Result matches the reported changes and pinned history.", "Agent reply validated.",
      "Result unverified. Publication not attempted."),
  PUBLICATION_FAILED(Origin.GIT, "Publish verified result", "Testing contains verified result.",
      "Result verified and checkpointed.", "Remote state unconfirmed.");

  private final Origin origin;
  private final String operation;
  private final String expected;
  private final String completed;
  private final String uncertainty;

  TicketDiagnosticDbo diagnostic(AttemptDiagnostics attempt, RuntimeException error,
      Optional<String> result) {
    final TicketDiagnosticDboBuilder evidence = attempt.failure(origin, name(), operation)
        .completed(completed).uncertainty(uncertainty).resultRevision(result)
        .expected(expected).observed("Repository operation failed.");
    if (error instanceof BoardProjectTrust.WorkspaceFailure) {
      evidence.observed(error.getMessage());
    } else if (error instanceof GitOperationException git) {
      evidence.code(git.failure().name()).expected(git.failure().expected())
          .observed(git.failure().observed()).expectedRevision(git.expectedRevision())
          .observedRevision(git.observedRevision());
      describePublication(evidence, git);
    } else if (error instanceof GitCommandException command) {
      evidence.operation(command.action()).observed("Git exited with status " + command.exit());
    }
    if (error instanceof GitHubAppException && this == PUBLICATION_FAILED) {
      evidence.operation("Authorize publication").uncertainty("No push attempted.");
    }
    final Optional<GitRemoteProblem> problem = remoteProblem(error);
    problem.ifPresent(value -> evidence.observed(value.problem() + " " + value.advice()));
    return evidence.remoteProblem(problem).build();
  }

  private static Optional<GitRemoteProblem> remoteProblem(RuntimeException error) {
    if (error instanceof GitHubRepositoryAccessException denied) {
      return Optional.of(switch (denied.reason()) {
        case WORKFLOWS -> GitRemoteProblem.WORKFLOWS;
        case ACCESS -> GitRemoteProblem.ACCESS;
        case AUTHENTICATION -> GitRemoteProblem.AUTHENTICATION;
      });
    }
    if (error instanceof GitOperationException git
        && git.getCause() instanceof GitRemoteException remote) {
      return remote.problem();
    }
    return error instanceof GitRemoteException remote ? remote.problem() : Optional.empty();
  }

  private void describePublication(TicketDiagnosticDboBuilder evidence, GitOperationException git) {
    switch (git.failure()) {
      case TARGET_CHANGED, TARGET_MISSING, REMOTE_READ_FAILED ->
          evidence.operation("Check target before push").uncertainty("No push attempted.");
      case TARGET_CHANGED_DURING_PUSH, PUSH_FAILED -> evidence.operation("Push verified result")
          .completed("Result verified. Push attempted.");
      case PUBLICATION_UNCONFIRMED -> evidence.operation("Confirm publication")
          .completed("Result verified. Push reported success.")
          .uncertainty("The push may have taken effect. Remote state unconfirmed.");
      case CHECKPOINT_CHANGED_AFTER_PUSH -> evidence.operation("Record manual testing")
          .completed("Remote publication confirmed.")
          .uncertainty("Manual testing has not started.");
      case PRIOR_PUBLICATION_UNCONFIRMED -> evidence.operation("Confirm previous publication")
          .uncertainty("No push attempted. Remote state unconfirmed.");
      case TRACKING_UPDATE_FAILED -> evidence.operation("Update local tracking ref")
          .completed("Remote publication confirmed.")
          .uncertainty("Local tracking ref may be stale.");
      case TICKET_PUBLICATION_FAILED, TICKET_PUBLICATION_UNCONFIRMED ->
          evidence.operation("Publish ticket branch").completed("Ticket commit verified.")
              .resultRevision(git.expectedRevision());
      case NO_CORRECTION -> evidence.completed("Local branch published.")
          .uncertainty("No new correction to test.");
      default -> {
        if (this == PUBLICATION_FAILED) {
          evidence.uncertainty("Publication precondition failed. No push attempted.");
        }
      }
    }
  }
}
