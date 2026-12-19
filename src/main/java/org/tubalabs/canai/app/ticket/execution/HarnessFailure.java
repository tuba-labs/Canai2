package org.tubalabs.canai.app.ticket.execution;

import java.time.Duration;
import java.util.concurrent.TimeoutException;
import org.tubalabs.canai.board.ticket.prompts.TicketDiagnosticDbo;
import org.tubalabs.canai.board.ticket.prompts.TicketDiagnosticDbo.Origin;
import org.tubalabs.canai.integration.ai.AgentException;
import org.tubalabs.canai.integration.ai.AgentExitException;

record HarnessFailure(String code, String operation, String expected, String observed,
                      String completed) {
  static final HarnessFailure UNAVAILABLE = new HarnessFailure("HARNESS_UNAVAILABLE",
      "Select harness", "An enabled harness supporting the requested access.",
      "No compatible harness available.", "Request saved. Harness not started.");
  static final HarnessFailure START = new HarnessFailure("HARNESS_START_FAILED",
      "Start harness", "Running harness.", "Harness startup failed.",
      "Request saved. Launch unconfirmed.");
  static final HarnessFailure RUN = new HarnessFailure("HARNESS_EXECUTION_FAILED",
      "Run harness", "Successful harness completion.", "Execution failed before returning a reply.",
      "Harness started.");

  HarnessFailure details(AgentException error, Duration timeout) {
    if (this == RUN && error.getCause() instanceof TimeoutException) {
      return new HarnessFailure("HARNESS_TIMEOUT", "Wait for harness",
          "Reply within " + timeout.toMillis() + " ms.", "The harness timed out after "
          + timeout.toMillis() + " ms.", "Harness started. Cancellation requested.");
    }
    // HarnessRun.await and adapters wrap completion failures. Never copy their messages.
    Throwable cause = error;
    for (int depth = 0; depth < 8 && cause != null; depth++) {
      if (cause instanceof AgentExitException exit) {
        return new HarnessFailure("HARNESS_EXIT_FAILED", "Run harness", "Exit status 0.",
            "Harness exited with status " + exit.exitCode() + ".", "Harness started.");
      }
      cause = cause.getCause();
    }
    return this;
  }

  TicketDiagnosticDbo diagnostic(AttemptDiagnostics attempt) {
    return attempt.failure(Origin.HARNESS, code, operation).expected(expected)
        .observed(observed).completed(completed).build();
  }
}
