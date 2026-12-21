package org.tubalabs.canai.board.ticket.testablegoal;

import org.tubalabs.canai.board.ticket.TicketMetadata;
import org.tubalabs.canai.board.ticket.persistence.TicketGitRepoStorage;

/** Only results for the current iteration and the exact goal text count. */
public enum ManualTestReadiness {
  NO_GOALS, INCOMPLETE, FAILED, PASSED;

  public static ManualTestReadiness check(TicketGitRepoStorage store, TicketMetadata ticket) {
    final ManualTestResults results = ManualTestResults.read(store, ticket);
    if (results.total() == 0) {
      return NO_GOALS;
    }
    if (results.failed()) {
      return FAILED;
    }
    return results.passed() == results.total() ? PASSED : INCOMPLETE;
  }
}
