package org.tubalabs.canai.integration.ai.prompts.contract;

import java.util.UUID;
import org.tubalabs.canai.board.ticket.testablegoal.AiTestDbo.Verdict;

/** The invocation schema requires the supporting fields specific to each verdict. */
public record GoalResult(UUID goalId, Verdict verdict, String comment, String observed,
                         String expected, String repairs, String manualCheck) {
  public String evidence() {
    return switch (verdict) {
      case PASSED -> comment + "\nObserved: " + observed;
      case FAILED -> "Expected: " + expected + "\nObserved: " + observed
          + "\nRepairs attempted: " + repairs + "\nRemaining problem: " + comment;
      case UNABLE_TO_TEST -> comment + "\nManual check: " + manualCheck;
    };
  }
}
