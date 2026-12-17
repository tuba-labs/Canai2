package org.tubalabs.canai.board.ticket.testablegoal;

import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.stream.Collectors;
import org.tubalabs.canai.board.ticket.TicketMetadata;
import org.tubalabs.canai.board.ticket.persistence.TicketGitRepoStorage;
import org.tubalabs.canai.board.ticket.testablegoal.TicketTestableGoalTestDbo.TestResult;

/** Only active goals tested in this iteration with their current text count. */
public record ManualTestResults(int total, long passed, boolean failed) {
  public static ManualTestResults read(TicketGitRepoStorage store, TicketMetadata ticket) {
    final Map<UUID, String> current = store.goals().list(ticket.id(), false).stream()
        .collect(Collectors.toMap(TicketTestableGoalDbo::id, TicketTestableGoalDbo::text));
    if (current.isEmpty()) {
      return new ManualTestResults(0, 0, false);
    }
    final List<TestResult> results = store.testResponses()
        .forIteration(ticket.id(), current.keySet(), ticket.responseVersion()).stream()
        .filter(result -> result.testedGoalText().equals(current.get(result.goalId())))
        .map(TicketTestableGoalTestDbo::result).toList();
    return new ManualTestResults(current.size(), results.stream().filter(TestResult.PASSED::equals)
        .count(), results.contains(TestResult.FAILED));
  }
}
