package org.tubalabs.canai.board.ticket.persistence.testablegoal;

import java.io.IOException;
import java.nio.file.Path;
import java.util.Collection;
import java.util.Comparator;
import java.util.List;
import java.util.NoSuchElementException;
import java.util.Optional;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import org.tubalabs.canai.board.ticket.TicketId;
import org.tubalabs.canai.board.ticket.TicketMetadata;
import org.tubalabs.canai.board.ticket.TicketOptimisticLockingException;
import org.tubalabs.canai.board.ticket.attachments.TicketAttachmentTarget;
import org.tubalabs.canai.board.ticket.attachments.TicketAttachmentUpload;
import org.tubalabs.canai.board.ticket.boardstate.TicketStatus;
import org.tubalabs.canai.board.ticket.persistence.TicketDependencies;
import org.tubalabs.canai.board.ticket.persistence.attachments.FileAttachments;
import org.tubalabs.canai.board.ticket.persistence.files.TicketFiles;
import org.tubalabs.canai.board.ticket.persistence.files.TicketWrite;
import org.tubalabs.canai.board.ticket.persistence.records.TicketDocument;
import org.tubalabs.canai.board.ticket.persistence.records.TicketRecordStore;
import org.tubalabs.canai.board.ticket.testablegoal.TicketTestResponseService;
import org.tubalabs.canai.board.ticket.testablegoal.TicketTestableGoalDbo;
import org.tubalabs.canai.board.ticket.testablegoal.TicketTestableGoalTestDbo;
import org.tubalabs.canai.board.ticket.testablegoal.TicketTestableGoalTestDbo.TestResult;

@RequiredArgsConstructor
public final class FileTestResponses implements TicketTestResponseService {
  private final TicketRecordStore board;
  private final FileGoals goals;
  private final TicketDocument<TicketTestableGoalTestDbo> document;
  private final FileAttachments attachments;
  private final TicketDependencies dependencies;

  @Override
  public TicketTestableGoalTestDbo record(TicketId ticket, UUID goal, int version,
      String userId, TestResult result, String comment, List<TicketAttachmentUpload> uploads) {
    synchronized (dependencies) {
      return board.at(ticket, dir -> {
        requireCurrent(dir, version);
        final TicketTestableGoalDbo tested = goals.active(dir, goal);
        final Path path = path(dir, goal, version);
        final Optional<TicketTestableGoalTestDbo> previous = find(dir, goal, version);
        final TicketTestableGoalTestDbo response = response(tested, version, userId, result,
            comment, previous);
        try (final TicketWrite write = board.writes().begin(ticket, dir)) {
          document.stage(write.at(path), response, previous);
          attachments.stageFeedback(write, dir, ticket, uploads, userId, response.created(),
              TicketAttachmentTarget.testResponse(goal, version), comment);
          write.update();
        }
        return response;
      });
    }
  }

  @Override
  public boolean approveUnanswered(TicketId ticket, int version, String userId) {
    return board.at(ticket, dir -> {
      requireCurrent(dir, version);
      final List<TicketTestableGoalDbo> active = goals.list(ticket, false);
      if (active.isEmpty()) {
        return false;
      }
      boolean passed = true;
      try (final TicketWrite write = board.writes().begin(ticket, dir)) {
        for (final TicketTestableGoalDbo goal : active) {
          final Optional<TicketTestableGoalTestDbo> previous = find(dir, goal.id(), version);
          if (previous.isPresent() && previous.get().result() != TestResult.NOT_TESTED) {
            passed &= previous.get().result() == TestResult.PASSED
                && previous.get().testedGoalText().equals(goal.text());
            continue;
          }
          final String comment = previous.map(TicketTestableGoalTestDbo::comment).orElse("");
          document.stage(write.at(path(dir, goal.id(), version)),
              response(goal, version, userId, TestResult.PASSED, comment, previous), previous);
        }
        write.update();
      }
      return passed;
    });
  }

  private TicketTestableGoalTestDbo response(TicketTestableGoalDbo goal, int version,
      String userId, TestResult result, String comment,
      Optional<TicketTestableGoalTestDbo> previous) {
    return previous.map(TicketTestableGoalTestDbo::toBuilder)
        .orElseGet(() -> TicketTestableGoalTestDbo.builder().ticketId(goal.ticketId())
            .goalId(goal.id()).responseVersion(version))
        .testedByUserId(userId).comment(comment).result(result).created(board.now())
        .testedGoalText(goal.text()).build();
  }

  @Override
  public void delete(TicketId ticket, UUID goal, int version) {
    board.at(ticket, dir -> {
      requireCurrent(dir, version);
      goals.active(dir, goal);
      find(dir, goal, version).orElseThrow(
          () -> new NoSuchElementException("Unknown test response."));
      board.writes().delete(ticket, path(dir, goal, version), document.filenames());
      return null;
    });
  }

  private void requireCurrent(Path dir, int version) {
    final TicketMetadata state = board.metadata(dir);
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
    return board.read(path, () -> board.files().directory(path)
        ? Optional.of(read(dir, goal, path)) : Optional.empty());
  }

  @Override
  public List<TicketTestableGoalTestDbo> forIteration(TicketId ticket, Collection<UUID> goalIds,
      int version) {
    requireVersion(version);
    return board.at(ticket, dir -> goalIds.stream().distinct().sorted()
        .flatMap(goal -> board.inspect(path(dir, goal, version),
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
    final TicketTestableGoalTestDbo data = document.read(board.files(), path);
    if (!data.ticketId().equals(TicketFiles.ticketId(dir)) || !data.goalId().equals(goal)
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
