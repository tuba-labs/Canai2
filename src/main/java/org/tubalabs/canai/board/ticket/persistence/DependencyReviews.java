package org.tubalabs.canai.board.ticket.persistence;

import java.util.Comparator;
import java.util.List;
import java.util.Optional;
import lombok.AccessLevel;
import lombok.RequiredArgsConstructor;
import org.tubalabs.canai.board.ticket.TicketId;
import org.tubalabs.canai.board.ticket.persistence.records.ChildRecords;
import org.tubalabs.canai.board.ticket.work.DependencyReviewDbo;
import org.tubalabs.canai.board.ticket.work.DependencyReviewDbo.Choice;

/** Read-only history from boards that supported prerequisite content reviews. */
@RequiredArgsConstructor(access = AccessLevel.PACKAGE)
public final class DependencyReviews {
  private final FileTickets tickets;
  private final ChildRecords<DependencyReviewDbo> records;

  public List<DependencyReviewDbo> history(TicketId id) {
    return records.requireAll(id).stream()
        .sorted(Comparator.comparingLong(DependencyReviewDbo::ticketVersion)).toList();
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
}
