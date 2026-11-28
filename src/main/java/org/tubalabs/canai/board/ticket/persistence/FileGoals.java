package org.tubalabs.canai.board.ticket.persistence;

import java.nio.file.Path;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import org.tubalabs.canai.board.ticket.TicketId;
import org.tubalabs.canai.board.ticket.testablegoal.TicketGoalService;
import org.tubalabs.canai.board.ticket.testablegoal.TicketTestableGoalDbo;

final class FileGoals implements TicketGoalService {
  private final TicketBoard board;
  private final ChildRecords<TicketTestableGoalDbo> records;

  FileGoals(TicketBoard board) {
    this.board = board;
    records = new ChildRecords<>(board, "testableGoals", new TicketDocument<>(
        TicketTestableGoalDbo.class, "goal.yml", Map.of("text", "description.md")));
  }

  @Override
  public TicketTestableGoalDbo add(TicketId ticket, int sortingValue, String userId, String text) {
    return board.at(ticket, dir -> records.create(dir, new TicketTestableGoalDbo(ticket,
        UUID.randomUUID(), sortingValue, userId, text, board.now(), false)));
  }

  @Override
  public TicketTestableGoalDbo edit(TicketId ticket, UUID goal, int sortingValue, String text) {
    return board.at(ticket, dir -> {
      final TicketTestableGoalDbo current = active(dir, goal);
      return records.update(dir, current.toBuilder().sortingValue(sortingValue).text(text).build(),
          Optional.of(current));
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
    return board.at(ticket, dir -> records.find(dir, goal));
  }

  @Override
  public List<TicketTestableGoalDbo> list(TicketId ticket, boolean includeArchived) {
    return board.at(ticket, dir -> records.list(dir).stream()
        .filter(goal -> includeArchived || !goal.archived())
        .sorted(Comparator.comparingInt(TicketTestableGoalDbo::sortingValue)
            .thenComparing(TicketTestableGoalDbo::id)).toList());
  }

  @Override
  public void delete(TicketId ticket, UUID goal) {
    board.at(ticket, dir -> {
      final TicketTestableGoalDbo current = records.require(dir, goal);
      if (board.files.entries(responses(dir, goal)).isEmpty()) {
        records.delete(dir, current, Set.of("goal.yml", "description.md", "responses"));
      } else if (!current.archived()) {
        records.update(dir, current.toBuilder().archived(true).build(), Optional.of(current));
      }
      return null;
    });
  }

  Path responses(Path ticket, UUID goal) {
    return records.directory(ticket, goal).resolve("responses");
  }
}
