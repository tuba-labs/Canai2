package org.tubalabs.canai.board.ticket.testablegoal;

import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.stream.Collectors;
import org.tubalabs.canai.board.ticket.TicketMetadata;
import org.tubalabs.canai.board.ticket.persistence.TicketGitRepoStorage;
import org.tubalabs.canai.board.ticket.testablegoal.TicketTestableGoalTestDbo.TestResult;

/** Only active goals tested in this iteration with their current text count. */
public record ManualTestResults(int total, long passed, boolean failed, long replacements,
                                UUID revision) {
  public static ManualTestResults read(TicketGitRepoStorage store, TicketMetadata ticket) {
    final List<TicketTestableGoalDbo> goals = store.goals().list(ticket.id(), false);
    final List<UUID> ids = goals.stream().map(TicketTestableGoalDbo::id).toList();
    return from(goals, ids.isEmpty() ? List.of()
        : store.testResponses().forIteration(ticket.id(), ids, ticket.responseVersion()));
  }

  public static ManualTestResults from(List<TicketTestableGoalDbo> goals,
      List<TicketTestableGoalTestDbo> responses) {
    final Map<UUID, String> current = goals.stream()
        .collect(Collectors.toMap(TicketTestableGoalDbo::id, TicketTestableGoalDbo::text));
    final List<TestResult> results = responses.stream()
        .filter(result -> result.testedGoalText().equals(current.get(result.goalId())))
        .map(TicketTestableGoalTestDbo::result).toList();
    final long passed = results.stream().filter(TestResult.PASSED::equals).count();
    final long reviewed = responses.stream().filter(r -> r.result() != TestResult.NOT_TESTED)
        .count();
    final UUID revision = UUID.nameUUIDFromBytes(
        (goals + "/" + responses).getBytes(StandardCharsets.UTF_8));
    return new ManualTestResults(current.size(), passed, results.contains(TestResult.FAILED),
        reviewed - passed, revision);
  }

  public long unapproved() {
    return total - passed;
  }
}
