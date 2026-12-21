package org.tubalabs.canai.board.ticket.diagnostic;

import java.util.Arrays;
import java.util.Optional;
import org.tubalabs.canai.board.ticket.prompts.TicketDiagnosticDbo;
import org.tubalabs.canai.board.ticket.prompts.TicketDiagnosticDbo.Origin;
import org.tubalabs.canai.integration.git.GitFailure;
import org.tubalabs.canai.integration.git.GitRemoteProblem;

final class RepositoryDiagnosis {
  private RepositoryDiagnosis() {
  }

  static Optional<GitFailure> condition(String code) {
    return Arrays.stream(GitFailure.values()).filter(value -> value.name().equals(code))
        .findFirst();
  }

  static Diagnosis explain(DiagnosticStep step, TicketDiagnosticDbo evidence) {
    final Optional<GitFailure> failure = condition(evidence.code());
    if (evidence.origin() == Origin.CHECKOUT) {
      if (evidence.remoteProblem().isPresent()) {
        final GitRemoteProblem problem = evidence.remoteProblem().orElseThrow();
        return new Diagnosis(problem.problem(), "The AI did not start.", problem.advice());
      }
      return new Diagnosis(failure.map(GitFailure::observed)
          .orElse("Canai could not prepare the workspace.") + " The AI did not start.",
          "The request is saved. The workspace may be incomplete.",
          "Check the branch settings and workspace before retrying.");
    }
    if (step == DiagnosticStep.IMPLEMENTATION) {
      return implementation(evidence.code(), failure);
    }
    if (evidence.remoteProblem().isPresent() && evidence.resultRevision().isPresent()
        && !evidence.code().startsWith("TARGET_CHANGED")) {
      final GitRemoteProblem problem = evidence.remoteProblem().orElseThrow();
      final String state = switch (evidence.code()) {
        case "PUSH_FAILED" -> "Git reported a failed push.";
        case "PUBLICATION_UNCONFIRMED" -> "Git reported a successful push.";
        default -> "No push was attempted this time.";
      };
      return new Diagnosis(problem.problem(), "Canai verified and saved the result. "
          + state + " Publication is unconfirmed.", problem.advice() + " Choose Retry.");
    }
    return switch (evidence.code()) {
      case "TARGET_CHANGED", "TARGET_CHANGED_DURING_PUSH" ->
          competingUpdate(step, evidence.code().equals("TARGET_CHANGED"));
      case "PUBLICATION_UNCONFIRMED" -> uncertain(step,
          "Git reported a successful push, but Canai could not confirm the remote result.");
      case "PUSH_FAILED" -> uncertain(step, "Git reported a failed push.");
      case "PUBLICATION_FAILED" -> uncertain(step, "Canai could not finish publication.");
      case "TESTING_FETCH_FAILED" -> uncertain(step, "Canai could not refresh the target.");
      case "TRACKING_UPDATE_FAILED" -> new Diagnosis(
          "Canai published the verified result but could not update its local record.",
          "Publication is confirmed. The local copy may be out of date.",
          "Check the local repository before retrying.");
      case "CHECKPOINT_CHANGED_AFTER_PUSH" -> new Diagnosis(failure.orElseThrow().observed(),
          "Manual testing has not started.", "Review the checkpoint before retrying.");
      case "CHECKPOINT_MISSING", "CHECKPOINT_CHANGED" -> new Diagnosis(
          failure.orElseThrow().observed(), "No push attempted. Remote state is unconfirmed.",
          "Restore the original merge checkpoint before retrying.");
      case "PRIOR_PUBLICATION_UNCONFIRMED" -> uncertain(step, failure.orElseThrow().observed());
      case "TARGET_MISSING", "REMOTE_READ_FAILED",
          "BRANCHES_CHANGED", "TEST_BRANCH_INVALID" -> new Diagnosis(
          failure.orElseThrow().observed() + " Canai stopped before pushing.",
          "The verified result is saved. The remote branch needs checking.",
          "Check branch settings and remote access before retrying.");
      case "VERIFICATION_FAILED" -> rejected(step, "Canai could not verify the result.");
      default -> failure.map(value -> rejected(step, reason(value)))
          .orElseGet(() -> Diagnosis.unknown(step));
    };
  }

  private static Diagnosis implementation(String code, Optional<GitFailure> failure) {
    final String check = "Check the ticket branch and workspace before retrying.";
    return switch (code) {
      case "TICKET_PUBLICATION_FAILED", "TICKET_PUBLICATION_UNCONFIRMED" ->
          new Diagnosis("Canai could not confirm that the ticket branch was updated.",
              "The implementation commit is saved in the workspace. The local branch may differ.",
              check);
      case "NO_CORRECTION" -> new Diagnosis("The correction produced no new changes.",
          "The ticket branch still contains the version already tested.", check);
      default -> new Diagnosis(failure.map(GitFailure::observed)
          .orElse("Canai could not verify or save the implementation on the ticket branch."),
          "The AI reply is saved. Canai has no new verified change to merge.", check);
    };
  }

  private static String reason(GitFailure failure) {
    return switch (failure) {
      case MERGE_PARENTS -> "The merge did not join the expected testing and ticket commits.";
      case REVERT_HISTORY -> "The revert did not start from the expected testing commit.";
      case MERGE_CONFLICT_SCOPE, REVERT_CONFLICT_SCOPE ->
          "The result included edits outside the conflicts Git identified.";
      case HEAD_MISMATCH -> "The commit the AI reported differs from the one in the workspace.";
      case MERGE_TREE_MISSING -> "Canai could not reproduce the merge to check the changes.";
      default -> failure.observed();
    };
  }

  private static Diagnosis rejected(DiagnosticStep step, String reason) {
    return new Diagnosis(reason + " Canai stopped before publishing.", step.unverified(),
        "Inspect the error and check the changes before retrying.");
  }

  private static Diagnosis competingUpdate(DiagnosticStep step, boolean beforePush) {
    final String branch = step == DiagnosticStep.RELEASE ? "deployment" : "testing";
    final String problem = "The " + branch + " branch changed "
        + (beforePush ? "before publication. Canai stopped to avoid overwriting newer work."
            : "during publication. Git reported a failed push. Publication is unconfirmed.");
    final String state = step == DiagnosticStep.MERGE
        ? "The implementation is preserved on the ticket branch. The saved merge used an older"
            + " version of testing."
        : "The verified result is saved against the previous " + branch + " revision.";
    return new Diagnosis(problem, state, step == DiagnosticStep.RELEASE
        ? "Check the deployment branch against the approved release before retrying." : "");
  }

  private static Diagnosis uncertain(DiagnosticStep step, String problem) {
    final String branch = step == DiagnosticStep.RELEASE ? "deployment" : "testing";
    return new Diagnosis(problem, "The verified result is saved. Publication is unconfirmed. "
        + "It may already be on the "
        + branch + " branch.", "Check the remote " + branch + " branch before retrying.");
  }
}
