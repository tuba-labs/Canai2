package org.tubalabs.canai.board.ticket.subtask;

import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.tubalabs.canai.board.ticket.TicketId;
import org.tubalabs.canai.board.ticket.TicketOptimisticLockingException;
import org.tubalabs.canai.board.ticket.persistence.files.TicketWrite;
import org.tubalabs.canai.board.ticket.persistence.records.ChildRecords;
import org.tubalabs.canai.board.ticket.persistence.records.TicketDocuments;
import org.tubalabs.canai.board.ticket.persistence.records.TicketRecordStore;

public final class SubtaskService {
  private final TicketRecordStore board;
  private final ChildRecords<SubtaskPlanDbo> plans;
  private final ChildRecords<SubtaskProgressDbo> cursors;
  private final ChildRecords<SubtaskAttemptDbo> attempts;
  private final SubtaskImages images;

  public SubtaskService(TicketRecordStore board, TicketDocuments documents) {
    this.board = board;
    plans = new ChildRecords<>(board, documents.subtaskPlans());
    cursors = new ChildRecords<>(board, documents.subtaskProgress());
    attempts = new ChildRecords<>(board, documents.subtaskAttempts());
    images = new SubtaskImages(new ChildRecords<>(board, documents.subtaskImages()), attempts);
  }

  public SubtaskImages images() {
    return images;
  }

  public SubtaskProgressDbo progress(TicketId id) {
    return cursors.find(id, SubtaskProgressDbo.KEY).orElseThrow();
  }

  public String names(TicketId id) {
    return plans.find(id, SubtaskPlanDbo.KEY).orElseThrow().names();
  }

  public void initialize(TicketWrite write, TicketId id, SubtaskList list,
      Optional<SubtaskPlanDbo> previous, Optional<SubtaskProgressDbo> cursor) throws IOException {
    final List<String> names = list.ordered();
    plans.stage(write, new SubtaskPlanDbo(id, SubtaskPlanDbo.KEY, list.names()), previous);
    cursors.stage(write, SubtaskProgressDbo.builder().ticketId(id).id(SubtaskProgressDbo.KEY)
        .total(names.size()).current(names.getFirst()).head("").checks("").summary("")
        .lastExchange(Optional.empty())
        .limit(Optional.empty()).pending(Optional.empty()).failure(Optional.empty()).build(),
        cursor);
  }

  public Optional<SubtaskPlanDbo> plan(TicketId id) {
    return plans.find(id, SubtaskPlanDbo.KEY);
  }

  public List<SubtaskAttemptDbo> checkpoints(SubtaskProgressDbo state) {
    if (state.batchStart().isEmpty()) {
      return List.of();
    }
    return attempts.requireAll(state.ticketId()).stream()
        .filter(event -> event.sequence() > state.batchStart().orElseThrow())
        .sorted(java.util.Comparator.comparingLong(SubtaskAttemptDbo::sequence)).toList();
  }

  public List<SubtaskAttemptDbo> history(TicketId id, int item) {
    final List<SubtaskAttemptDbo> events = new ArrayList<>();
    while (true) {
      final Optional<SubtaskAttemptDbo> event = attempts.find(id, new UUID(item, events.size()));
      if (event.isEmpty()) {
        return List.copyOf(events);
      }
      events.add(event.get());
    }
  }

  public void stage(TicketWrite write, SubtaskProgressDbo previous, SubtaskProgressDbo next)
      throws IOException {
    cursors.stage(write, next, Optional.of(previous));
  }

  public SubtaskProgressDbo save(SubtaskProgressDbo before, SubtaskProgressDbo next) {
    return cursors.edit(before.ticketId(), before.id(), saved -> {
      requireCurrent(saved, before);
      return next;
    });
  }

  private UUID nextKey(TicketId ticket, int item) {
    return new UUID(item, history(ticket, item).size());
  }

  public List<SubtaskImageDbo> pendingImages(SubtaskProgressDbo state) {
    return images.list(state.ticketId(), nextKey(state.ticketId(), state.affected()));
  }

  /** Reserve the next attempt's evidence before Git, including across worker handover. */
  public SubtaskProgressDbo pending(SubtaskProgressDbo before, SubtaskProgressDbo next,
      List<SubtaskImages.Verified> selection) {
    final TicketId id = before.ticketId();
    return board.at(id, directory -> {
      requireCurrent(progress(id), before);
      final int item = next.pending().isPresent() ? next.affected() : before.affected();
      final UUID key = nextKey(id, item);
      final List<SubtaskImageDbo> discard = next.pending().isEmpty()
          ? images.list(id, key) : List.of();
      try (final TicketWrite write = board.writes().begin(id, directory)) {
        images.remove(write, discard);
        images.stage(write, id, key, selection);
        stage(write, before, next);
        write.update();
      }
      return next;
    });
  }

  public SubtaskProgressDbo record(SubtaskProgressDbo before, SubtaskProgressDbo next,
      int item, String outcome, String evidence, String commit) {
    return record(before, next, item, outcome, evidence, commit, List.of());
  }

  public SubtaskProgressDbo record(SubtaskProgressDbo before, SubtaskProgressDbo next,
      int item, String outcome, String evidence, String commit,
      List<SubtaskImages.Verified> selection) {
    final TicketId id = before.ticketId();
    return board.at(id, directory -> {
      requireCurrent(progress(id), before);
      final UUID key = nextKey(id, item);
      final SubtaskAttemptDbo event = new SubtaskAttemptDbo(id, key, item, next.sequence(),
          outcome, evidence, commit);
      try (final TicketWrite write = board.writes().begin(id, directory)) {
        attempts.stage(write, event, Optional.empty());
        images.stage(write, id, key, selection);
        stage(write, before, next);
        write.update();
      }
      return next;
    });
  }

  private static void requireCurrent(SubtaskProgressDbo saved, SubtaskProgressDbo before) {
    if (!saved.equals(before)) {
      throw new TicketOptimisticLockingException("The subtask changed.");
    }
  }
}
