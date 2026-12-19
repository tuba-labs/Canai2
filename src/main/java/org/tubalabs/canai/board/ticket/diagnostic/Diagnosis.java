package org.tubalabs.canai.board.ticket.diagnostic;

import org.tubalabs.canai.board.ticket.prompts.TicketDiagnosticDbo;

record Diagnosis(String problem, String state, String advice) {
  static Diagnosis invalid(DiagnosticStep step, String requirement) {
    return new Diagnosis(requirement + " Canai needs a valid reply to continue.",
        step.unverified(), "Inspect the reply and prompt before requesting another attempt.");
  }

  static Diagnosis buildConflict(DiagnosticStep step) {
    return new Diagnosis("The combined code failed to build. The AI needs to edit files outside"
        + " the conflicts Git identified. Canai limits merge edits to those conflicts.",
        step.unverified(), "Review the build error before repeating the merge.");
  }

  static Diagnosis unknown(DiagnosticStep step) {
    return new Diagnosis("Canai could not finish this step. The exact cause is unavailable.",
        step == DiagnosticStep.MERGE || step == DiagnosticStep.REVERT
            ? "The ticket history is saved. Whether testing changed is unknown."
            : step.unverified(), "Inspect the error before deciding how to continue.");
  }

  static Diagnosis execution(DiagnosticStep step, TicketDiagnosticDbo evidence) {
    return switch (evidence.origin()) {
      case CHECKOUT, GIT -> RepositoryDiagnosis.explain(step, evidence);
      case HARNESS -> harness(step, evidence.code());
      case AGENT -> new Diagnosis("The AI reported that it could not finish the work.",
          step.unverified(), "Inspect the error and address the reported problem first.");
      case CLEANUP -> new Diagnosis("Canai could not confirm that cleanup would spare the testing"
          + " and deployment branches.",
          "The cancellation request is saved. Cleanup did not start.",
          "Check that both board branches are set and separate from the ticket branch.");
      case VALIDATION -> new Diagnosis("The proposed knowledge changes conflict with the board's"
          + " current records.", "The verified result is saved. Publication may be incomplete.",
          "Check the testing branch and knowledge history before retrying.");
    };
  }

  private static Diagnosis harness(DiagnosticStep step, String code) {
    final String check = "Check that the selected AI engine is enabled and available.";
    return switch (code) {
      case "HARNESS_UNAVAILABLE" -> new Diagnosis(
          "No available AI engine could run this step.",
          "The request is saved. The AI did not start.", check);
      case "HARNESS_START_FAILED" -> new Diagnosis(
          "Canai could not confirm that the AI started.", step.unverified(), check);
      case "HARNESS_TIMEOUT" -> new Diagnosis("The AI did not reply in time.",
          step.unverified(), "Check whether the previous run stopped before retrying.");
      default -> new Diagnosis("The AI process stopped without returning a usable reply.",
          step.unverified(), "Inspect the error and check the AI engine before retrying.");
    };
  }
}
