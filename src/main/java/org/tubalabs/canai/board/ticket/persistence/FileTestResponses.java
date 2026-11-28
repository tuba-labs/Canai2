package org.tubalabs.canai.board.ticket.persistence;

import java.io.IOException;
import java.nio.file.Path;
import java.util.Collection;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.NoSuchElementException;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import org.tubalabs.canai.board.ticket.TicketId;
import org.tubalabs.canai.board.ticket.TicketMetadata;
import org.tubalabs.canai.board.ticket.TicketOptimisticLockingException;
import org.tubalabs.canai.board.ticket.TicketStatus;
import org.tubalabs.canai.board.ticket.persistence.files.TicketWrite;
import org.tubalabs.canai.board.ticket.testablegoal.TicketTestResponseService;
import org.tubalabs.canai.board.ticket.testablegoal.TicketTestableGoalDbo;
import org.tubalabs.canai.board.ticket.testablegoal.TicketTestableGoalTestDbo;
import org.tubalabs.canai.board.ticket.testablegoal.TicketTestableGoalTestDbo.TestResult;

@RequiredArgsConstructor
final class FileTestResponses implements TicketTestResponseService {
  private static final TicketDocument<TicketTestableGoalTestDbo> DOCUMENT = new TicketDocument<>(
      TicketTestableGoalTestDbo.class, "metadata.yml",
      Map.of("comment", "comment.md", "testedGoalText", "testedGoalText.md"));
  private final TicketBoard board;
  private final FileGoals goals;

  @Override
  public TicketTestableGoalTestDbo record(TicketId ticket, UUID goal, int version,
      String userId, TestResult result, String comment) {
    return board.at(ticket, dir -> {
      requireCurrent(dir, version);
      final TicketTestableGoalDbo tested = goals.active(dir, goal);
      final Path path = path(dir, goal, version);
      final Optional<TicketTestableGoalTestDbo> previous = find(dir, goal, version);
      final TicketTestableGoalTestDbo response = previous.map(TicketTestableGoalTestDbo::toBuilder)
          .orElseGet(() -> TicketTestableGoalTestDbo.builder().ticketId(ticket)
              .goalId(goal).responseVersion(version))
          .testedByUserId(userId).comment(comment).result(result).created(board.now())
          .testedGoalText(tested.text()).build();
      try (final TicketWrite write = board.writes.begin(ticket, path)) {
        DOCUMENT.stage(write, response, previous);
        if (previous.isPresent()) {
          write.update();
        } else {
          write.create();
        }
      }
      return response;
    });
  }

  @Override
  public void delete(TicketId ticket, UUID goal, int version) {
    board.at(ticket, dir -> {
      requireCurrent(dir, version);
      goals.active(dir, goal);
      find(dir, goal, version).orElseThrow(
          () -> new NoSuchElementException("Unknown test response."));
      board.writes.delete(ticket, path(dir, goal, version),
          Set.of("metadata.yml", "comment.md", "testedGoalText.md"));
      return null;
    });
  }

  private void requireCurrent(Path dir, int version) {
    final TicketMetadata state = board.headers.read(dir);
    if (state.status() != TicketStatus.TEST || state.responseVersion() != version) {
      throw new TicketOptimisticLockingException("Testing iteration " + version + " is not open.");
    }
  }

  @Override
  public Optional<TicketTestableGoalTestDbo> find(TicketId ticket, UUID goal, int version) {
    return board.at(ticket, dir -> find(dir, goal, version));
  }

  private Optional<TicketTestableGoalTestDbo> find(Path dir, UUID goal, int version) {
    final Path path = path(dir, goal, version);
    return board.problems.read(path, () -> board.files.directory(path)
        ? Optional.of(read(dir, goal, path)) : Optional.empty());
  }

  @Override
  public List<TicketTestableGoalTestDbo> forIteration(TicketId ticket, Collection<UUID> goalIds,
      int version) {
    requireVersion(version);
    return board.at(ticket, dir -> goalIds.stream().distinct().sorted()
        .flatMap(goal -> board.problems.inspect(path(dir, goal, version),
            () -> find(dir, goal, version)).flatMap(value -> value).stream()).toList());
  }

  @Override
  public List<TicketTestableGoalTestDbo> history(TicketId ticket, Collection<UUID> goalIds) {
    return board.at(ticket, dir -> goalIds.stream().distinct()
        .flatMap(
            goal -> board.rows(goals.responses(dir, goal), path -> read(dir, goal, path)).stream())
        .sorted(Comparator.comparingInt(TicketTestableGoalTestDbo::responseVersion)
            .thenComparing(TicketTestableGoalTestDbo::goalId)).toList());
  }

  private TicketTestableGoalTestDbo read(Path dir, UUID goal, Path path) throws IOException {
    final String name = path.getFileName().toString();
    final int iteration = Integer.parseInt(name);
    requireVersion(iteration);
    if (!name.equals(Integer.toString(iteration))) {
      throw new IOException("Expected a decimal testing iteration.");
    }
    final TicketTestableGoalTestDbo data = DOCUMENT.read(board.files, path);
    if (!data.ticketId().equals(ChildRecords.ticketId(dir)) || !data.goalId().equals(goal)
        || data.responseVersion() != iteration) {
      throw new IOException("Test response identity differs from its directory.");
    }
    return data;
  }

  private Path path(Path dir, UUID goal, int version) {
    requireVersion(version);
    return goals.responses(dir, goal).resolve(Integer.toString(version));
  }

  private static void requireVersion(int version) {
    if (version < 1) {
      throw new IllegalArgumentException("Testing iterations start at one.");
    }
  }
}
