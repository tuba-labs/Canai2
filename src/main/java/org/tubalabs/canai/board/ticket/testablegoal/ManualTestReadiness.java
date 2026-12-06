package org.tubalabs.canai.board.ticket.testablegoal;

import java.util.List;
import java.util.Map;
import java.util.NoSuchElementException;
import java.util.UUID;
import java.util.function.Function;
import java.util.stream.Collectors;
import org.tubalabs.canai.board.ticket.TicketId;
import org.tubalabs.canai.board.ticket.TicketMetadata;
import org.tubalabs.canai.board.ticket.boardstate.TicketStatus;
import org.tubalabs.canai.board.ticket.persistence.TicketDataException;
import org.tubalabs.canai.board.ticket.persistence.TicketGitRepoStorage;
import org.tubalabs.canai.board.ticket.testablegoal.TicketTestableGoalTestDbo.TestResult;

/** Reads outstanding manual tests from the same iteration and goal text the tester saw. */
public final class ManualTestReadiness {
  private ManualTestReadiness() {
  }

  public static List<TicketMetadata> pending(TicketGitRepoStorage store) {
    return store.tickets().listActive().stream()
        .filter(ticket -> ticket.status() == TicketStatus.TEST)
        .filter(ticket -> pending(store, ticket.id())).toList();
  }

  private static boolean pending(TicketGitRepoStorage store, TicketId id) {
    try {
      return store.readConsistently(id, () -> {
        final TicketMetadata ticket = store.metadata(id);
        return ticket.status() == TicketStatus.TEST && !allPassed(store, ticket);
      });
    } catch (final TicketDataException e) {
      return true;
    } catch (final NoSuchElementException e) {
      return false;
    }
  }

  private static boolean allPassed(TicketGitRepoStorage store, TicketMetadata ticket) {
    final List<TicketTestableGoalDbo> goals = store.goals().list(ticket.id(), false);
    final List<UUID> ids = goals.stream().map(TicketTestableGoalDbo::id).toList();
    final Map<UUID, TicketTestableGoalTestDbo> passed = store.testResponses()
        .forIteration(ticket.id(), ids, ticket.responseVersion()).stream()
        .filter(response -> response.result() == TestResult.PASSED)
        .collect(Collectors.toMap(TicketTestableGoalTestDbo::goalId, Function.identity()));
    return !goals.isEmpty() && goals.stream().allMatch(goal -> passed.containsKey(goal.id())
        && goal.text().equals(passed.get(goal.id()).testedGoalText()));
  }
}
