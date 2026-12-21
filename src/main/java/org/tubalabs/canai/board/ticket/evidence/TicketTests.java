package org.tubalabs.canai.board.ticket.evidence;

import java.time.OffsetDateTime;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.function.Function;
import java.util.stream.Collectors;
import java.util.stream.IntStream;
import org.tubalabs.canai.board.ticket.TicketId;
import org.tubalabs.canai.board.ticket.TicketMetadata;
import org.tubalabs.canai.board.ticket.persistence.TicketDataException;
import org.tubalabs.canai.board.ticket.persistence.TicketGitRepoStorage;
import org.tubalabs.canai.board.ticket.testablegoal.TicketTestableGoalDbo;
import org.tubalabs.canai.board.ticket.testablegoal.TicketTestableGoalTestDbo;
import org.tubalabs.canai.board.ticket.testablegoal.TicketTestableGoalTestDbo.TestResult;
import org.tubalabs.canai.board.ticket.work.TicketMergeDbo;

public record TicketTests(TicketId id, List<Iteration> iterations) {
  public record Iteration(int responseVersion, Optional<String> testedCommit,
                          List<Result> results) {
  }

  public record Result(UUID goalId, boolean retired, String testedGoalText, TestResult result,
                       String comment, OffsetDateTime created) {
  }

  static TicketTests read(TicketGitRepoStorage store, TicketMetadata ticket) {
    final TicketId id = ticket.id();
    final Map<UUID, TicketTestableGoalDbo> goals = store.goals().list(id, true).stream()
        .collect(Collectors.toMap(TicketTestableGoalDbo::id, Function.identity()));
    final Map<Integer, List<Result>> history = store.testResponses().history(id, goals.keySet())
        .stream().collect(Collectors.groupingBy(TicketTestableGoalTestDbo::responseVersion,
            Collectors.mapping(test -> result(test, goals.get(test.goalId())),
                Collectors.toList())));
    return new TicketTests(id, iterations(ticket).mapToObj(version -> new Iteration(version,
        store.tested(id, version).flatMap(TicketMergeDbo::verified),
        history.getOrDefault(version, List.of()))).toList());
  }

  private static Result result(TicketTestableGoalTestDbo test, TicketTestableGoalDbo goal) {
    return new Result(test.goalId(), goal.archived(), EvidenceText.safe(test.testedGoalText()),
        test.result(), EvidenceText.safe(test.comment()), test.created());
  }

  static IntStream iterations(TicketMetadata ticket) {
    if (ticket.responseVersion() >= ticket.version()) {
      throw new TicketDataException("Impossible testing iteration.");
    }
    return IntStream.rangeClosed(1, ticket.responseVersion());
  }
}
