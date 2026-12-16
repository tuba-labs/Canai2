package org.tubalabs.canai.board.ticket.testablegoal;

import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.stream.Collectors;
import org.tubalabs.canai.board.ticket.TicketMetadata;
import org.tubalabs.canai.board.ticket.persistence.TicketGitRepoStorage;
import org.tubalabs.canai.board.ticket.testablegoal.TicketTestableGoalTestDbo.TestResult;

/** Only results for the current iteration and the exact goal text count. */
public enum ManualTestReadiness {
  NO_GOALS, INCOMPLETE, FAILED, PASSED;

  public static ManualTestReadiness check(TicketGitRepoStorage store, TicketMetadata ticket) {
    final List<TicketTestableGoalDbo> goals = store.goals().list(ticket.id(), false);
    if (goals.isEmpty()) {
      return NO_GOALS;
    }
    final Map<UUID, String> current = goals.stream().collect(Collectors.toMap(
        TicketTestableGoalDbo::id, TicketTestableGoalDbo::text));
    final List<TestResult> results = store.testResponses()
        .forIteration(ticket.id(), current.keySet(), ticket.responseVersion()).stream()
        .filter(result -> result.testedGoalText().equals(current.get(result.goalId())))
        .map(TicketTestableGoalTestDbo::result).toList();
    if (results.contains(TestResult.FAILED)) {
      return FAILED;
    }
    return results.size() == goals.size() && results.stream().allMatch(TestResult.PASSED::equals)
        ? PASSED : INCOMPLETE;
  }
}
