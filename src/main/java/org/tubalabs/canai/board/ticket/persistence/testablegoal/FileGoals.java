package org.tubalabs.canai.board.ticket.persistence.testablegoal;

import java.io.IOException;
import java.nio.file.Path;
import java.time.OffsetDateTime;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import org.tubalabs.canai.board.ticket.InvalidFeedbackField;
import org.tubalabs.canai.board.ticket.TicketId;
import org.tubalabs.canai.board.ticket.TicketMetadata;
import org.tubalabs.canai.board.ticket.TicketOptimisticLockingException;
import org.tubalabs.canai.board.ticket.boardstate.TicketStatus;
import org.tubalabs.canai.board.ticket.persistence.files.TicketWrite;
import org.tubalabs.canai.board.ticket.persistence.records.ChildRecords;
import org.tubalabs.canai.board.ticket.persistence.records.TicketDocument;
import org.tubalabs.canai.board.ticket.persistence.records.TicketRecordStore;
import org.tubalabs.canai.board.ticket.testablegoal.AiTestDbo;
import org.tubalabs.canai.board.ticket.testablegoal.TicketGoalEdit;
import org.tubalabs.canai.board.ticket.testablegoal.TicketGoalService;
import org.tubalabs.canai.board.ticket.testablegoal.TicketTestableGoalDbo;

public final class FileGoals implements TicketGoalService {
  private final TicketRecordStore board;
  private final ChildRecords<TicketTestableGoalDbo> records;
  private final String responseFolder;
  private final TicketTesting testing;
  private final ChildRecords<AiTestDbo> aiTests;

  public FileGoals(TicketRecordStore board, TicketDocument<TicketTestableGoalDbo> document,
      String responseFolder, ChildRecords<AiTestDbo> aiTests, TicketTesting testing) {
    this.testing = testing;
    this.aiTests = aiTests;
    this.board = board;
    records = new ChildRecords<>(board, document);
    this.responseFolder = responseFolder;
  }

  @Override
  public TicketTestableGoalDbo add(TicketId ticket, int sortingValue, String userId, String text) {
    return board.at(ticket, dir -> {
      final TicketTestableGoalDbo saved = records.create(dir,
          goal(ticket, sortingValue, userId, text, board.now()));
      board.testingChanged(ticket);
      return saved;
    });
  }

  @Override
  public void addFirstTestGoal(TicketId ticket, int iteration, String userId, String text) {
    if (text.isBlank()) {
      throw new InvalidFeedbackField("goal", "Enter a testable goal.");
    }
    board.at(ticket, directory -> {
      final TicketMetadata state = board.metadata(directory);
      if (state.status() != TicketStatus.TEST || state.responseVersion() != iteration
          || !list(ticket, false).isEmpty()) {
        throw new TicketOptimisticLockingException("The testing iteration or goals changed.");
      }
      testing.requireHumanTesting(state);
      return add(ticket, 0, userId, text);
    });
  }

  public void stageInitial(TicketWrite write, TicketId ticket, List<String> texts, String userId,
      OffsetDateTime created) throws IOException {
    for (int index = 0; index < texts.size(); index++) {
      final TicketTestableGoalDbo item = goal(ticket, index, userId, texts.get(index), created);
      records.stage(write, item, Optional.empty());
    }
  }

  private static TicketTestableGoalDbo goal(TicketId ticket, int sortingValue, String userId,
      String text, OffsetDateTime created) {
    return new TicketTestableGoalDbo(ticket, UUID.randomUUID(), sortingValue, userId, text,
        created, false);
  }

  public void stageEdits(TicketWrite write, TicketId ticket, List<TicketGoalEdit> edits,
      List<TicketTestableGoalDbo> previous, Set<UUID> withHistory, String userId, OffsetDateTime now)
      throws IOException {
    final Map<UUID, TicketTestableGoalDbo> existing = new HashMap<>();
    previous.forEach(goal -> existing.put(goal.id(), goal));
    for (int index = 0; index < edits.size(); index++) {
      final TicketGoalEdit edit = edits.get(index);
      if (edit.id().isEmpty()) {
        records.stage(write, goal(ticket, index, userId, edit.text(), now), Optional.empty());
      } else {
        final TicketTestableGoalDbo before = existing.remove(edit.id().orElseThrow());
        if (before == null) {
          throw new TicketOptimisticLockingException("The testable goals changed.");
        }
        if (before.sortingValue() != index || !before.text().equals(edit.text())) {
          records.stage(write, before.toBuilder().sortingValue(index).text(edit.text()).build(),
              Optional.of(before));
        }
      }
    }
    for (final TicketTestableGoalDbo removed : existing.values()) {
      if (withHistory.contains(removed.id())) {
        records.stage(write, removed.toBuilder().archived(true).build(), Optional.of(removed));
      } else {
        records.stageRemoval(write, removed.id());
      }
    }
  }

  public Set<UUID> withHistory(TicketId ticket, List<TicketTestableGoalDbo> previous) {
    return board.readAt(ticket, directory -> {
      final Set<UUID> result = new HashSet<>();
      aiTests.list(ticket).forEach(test -> result.add(test.goalId()));
      for (final TicketTestableGoalDbo goal : previous) {
        if (!board.files().entries(responses(directory, goal.id())).isEmpty()) {
          result.add(goal.id());
        }
      }
      return result;
    });
  }

  @Override
  public TicketTestableGoalDbo edit(TicketId ticket, UUID goal, int sortingValue, String text) {
    return board.at(ticket, dir -> {
      final TicketTestableGoalDbo current = active(dir, goal);
      final TicketTestableGoalDbo saved = records.update(dir,
          current.toBuilder().sortingValue(sortingValue).text(text).build(),
          Optional.of(current));
      board.testingChanged(ticket);
      return saved;
    });
  }

  TicketTestableGoalDbo active(Path ticket, UUID goal) {
    final TicketTestableGoalDbo current = records.require(ticket, goal);
    if (current.archived()) {
      throw new IllegalStateException("Goal " + goal + " is archived.");
    }
    return current;
  }

  @Override
  public Optional<TicketTestableGoalDbo> find(TicketId ticket, UUID goal) {
    return records.find(ticket, goal);
  }

  @Override
  public List<TicketTestableGoalDbo> list(TicketId ticket, boolean includeArchived) {
    return records.list(ticket).stream()
        .filter(goal -> includeArchived || !goal.archived())
        .sorted(Comparator.comparingInt(TicketTestableGoalDbo::sortingValue)
            .thenComparing(TicketTestableGoalDbo::id)).toList();
  }

  @Override
  public void delete(TicketId ticket, UUID goal) {
    board.at(ticket, dir -> {
      final TicketTestableGoalDbo current = records.require(dir, goal);
      if (board.files().entries(responses(dir, goal)).isEmpty()
          && aiTests.list(ticket).stream().noneMatch(item -> item.goalId().equals(goal))) {
        records.delete(dir, current, responseFolder);
      } else if (!current.archived()) {
        records.update(dir, current.toBuilder().archived(true).build(), Optional.of(current));
      }
      board.testingChanged(ticket);
      return null;
    });
  }

  Path responses(Path ticket, UUID goal) {
    return records.directory(ticket, goal).resolve(responseFolder);
  }
}
