package org.tubalabs.canai.board.ticket.persistence;

import java.util.Comparator;
import java.util.List;
import java.util.Optional;
import java.util.stream.Stream;
import lombok.AccessLevel;
import lombok.RequiredArgsConstructor;
import org.tubalabs.canai.board.ticket.TicketDbo;
import org.tubalabs.canai.board.ticket.TicketId;
import org.tubalabs.canai.board.ticket.TicketOptimisticLockingException;
import org.tubalabs.canai.board.ticket.persistence.records.ChildRecords;
import org.tubalabs.canai.board.ticket.work.DependencyReviewDbo;
import org.tubalabs.canai.board.ticket.work.DependencyReviewDbo.Choice;
import org.tubalabs.canai.board.ticket.work.TicketMergeDbo;

@RequiredArgsConstructor(access = AccessLevel.PACKAGE)
public final class DependencyReviews {
  private final TicketBoard board;
  private final FileTickets tickets;
  private final ChildRecords<DependencyReviewDbo> records;
  private final ChildRecords<TicketMergeDbo> merges;

  public List<DependencyReviewDbo> history(TicketId id) {
    return records.requireAll(id).stream()
        .sorted(Comparator.comparingLong(DependencyReviewDbo::ticketVersion)).toList();
  }

  /** Locate candidates in the display index, then validate records through this repository. */
  public List<TicketId> owners() {
    final PublishedTickets view = board.view == null ? board.cache.view() : board.view;
    return Stream.concat(view.active().values().stream(), view.archive().values().stream())
        .filter(ticket -> ticket.tree().directories().containsKey(
            ticket.directory().resolve(records.document().folder())))
        .map(ticket -> ticket.header().id()).toList();
  }

  public Optional<DependencyReviewDbo> correction(TicketId id) {
    final List<DependencyReviewDbo> decisions = history(id);
    if (decisions.isEmpty()) {
      return Optional.empty();
    }
    final long entry = tickets.transitions(id).getLast().ticketVersion();
    return decisions.stream().filter(item -> item.choice() == Choice.CORRECT
        && item.ticketVersion() + 1 == entry).findFirst();
  }

  /** The dependency monitor and owner ticket lock cover both validation and publication. */
  public void record(DependencyReviewDbo decision) {
    final TicketId id = decision.ticketId();
    final TicketDbo ticket = tickets.find(id).orElseThrow();
    if (ticket.version() != decision.ticketVersion()
        || records.find(id, decision.id()).isPresent()) {
      throw new TicketOptimisticLockingException("This review has already changed.");
    }
    if (decision.choice() == Choice.APPROVE) {
      if (ticket.ready()) {
        // Keep the version used by a queued retry, interview or unstarted merge.
        records.create(id, () -> decision);
      } else {
        tickets.saveWithChildren(ticket.toBuilder().ready(true).build(),
            (saved, write) -> records.stage(write, decision, Optional.empty()));
      }
      return;
    }
    final Optional<TicketMergeDbo> previous = merges.find(id, TicketMergeDbo.key(id));
    tickets.restart(ticket, (saved, write) -> {
      records.stage(write, decision, Optional.empty());
      if (previous.isPresent()) {
        // Preserve the original inputs and implementation receipt across replacement.
        merges.stage(write, previous.get().toBuilder().id(decision.id()).build(), Optional.empty());
        merges.stageRemoval(write, TicketMergeDbo.key(id));
      }
    });
  }
}
