package org.tubalabs.canai.board.ticket.persistence;

import java.time.OffsetDateTime;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.stream.IntStream;
import lombok.RequiredArgsConstructor;
import org.tubalabs.canai.board.ticket.TicketId;
import org.tubalabs.canai.board.ticket.testablegoal.TicketGoalService;
import org.tubalabs.canai.board.ticket.testablegoal.TicketTestableGoalDbo;

/** Unanswered goals. Response history and archival require the file adapter. */
@RequiredArgsConstructor
final class MemoryGoals implements TicketGoalService {
  private final MemoryRecords records;
  private final Map<TicketId, Map<UUID, TicketTestableGoalDbo>> children =
      new ConcurrentHashMap<>();

  void initialize(TicketId ticket, List<String> texts, String user, OffsetDateTime now) {
    final Map<UUID, TicketTestableGoalDbo> initial = new ConcurrentHashMap<>();
    IntStream.range(0, texts.size()).forEach(index -> {
      final UUID key = UUID.randomUUID();
      initial.put(key, new TicketTestableGoalDbo(ticket, key, index, user, texts.get(index),
          now, false));
    });
    children.put(ticket, initial);
  }

  @Override
  public TicketTestableGoalDbo add(TicketId ticket, int order, String user, String text) {
    return records.write(ticket, () -> {
      records.require(ticket);
      final TicketTestableGoalDbo goal = new TicketTestableGoalDbo(ticket, UUID.randomUUID(),
          order, user, text, OffsetDateTime.now(records.clock), false);
      children.get(ticket).put(goal.id(), goal);
      return goal;
    });
  }

  @Override
  public TicketTestableGoalDbo edit(TicketId ticket, UUID id, int order, String text) {
    return records.write(ticket, () -> {
      final TicketTestableGoalDbo edited = find(ticket, id).orElseThrow().toBuilder()
          .sortingValue(order).text(text).build();
      children.get(ticket).put(id, edited);
      return edited;
    });
  }

  @Override
  public Optional<TicketTestableGoalDbo> find(TicketId ticket, UUID id) {
    return records.read(ticket, () -> {
      records.require(ticket);
      return Optional.ofNullable(children.get(ticket).get(id));
    });
  }

  @Override
  public List<TicketTestableGoalDbo> list(TicketId ticket, boolean includeArchived) {
    return records.read(ticket, () -> {
      records.require(ticket);
      return children.get(ticket).values().stream()
          .sorted(Comparator.comparingInt(TicketTestableGoalDbo::sortingValue)
              .thenComparing(TicketTestableGoalDbo::id)).toList();
    });
  }

  @Override
  public void delete(TicketId ticket, UUID id) {
    records.write(ticket, () -> {
      find(ticket, id).orElseThrow();
      return children.get(ticket).remove(id);
    });
  }

  @Override
  public void addFirstTestGoal(TicketId ticket, int iteration, String user, String text) {
    throw new AssertionError("Unexpected human testing in MemoryGoals");
  }
}
