package org.tubalabs.canai.board.ticket.persistence;

import java.io.IOException;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import org.tubalabs.canai.board.ticket.TicketDbo;
import org.tubalabs.canai.board.ticket.TicketDraft;
import org.tubalabs.canai.board.ticket.TicketId;
import org.tubalabs.canai.board.ticket.TicketOptimisticLockingException;
import org.tubalabs.canai.board.ticket.TicketType;
import org.tubalabs.canai.board.ticket.combine.MergeReview;
import org.tubalabs.canai.board.ticket.persistence.records.ChildRecords;
import org.tubalabs.canai.board.ticket.persistence.records.TicketDocuments;

public final class TodoMerges {
  private final TicketBoard board;
  private final TicketGitRepoStorage store;
  private final TicketMergePreview preview;
  private final TodoMergePublication publication;
  private final TodoMergeJournal journal;

  TodoMerges(TicketBoard board, TicketGitRepoStorage store, FileTickets core,
      TicketDocuments documents) {
    this.board = board;
    this.store = store;
    preview = new TicketMergePreview(board, store);
    journal = new TodoMergeJournal(board);
    publication = new TodoMergePublication(board, store, core,
        new ChildRecords<>(board, documents.references()),
        new ChildRecords<>(board, documents.cancellations()));
  }

  public MergeReview review(TicketType mode, Map<TicketId, Long> selected) {
    synchronized (store.dependencies()) {
      return preview.review(mode, selected);
    }
  }

  public TicketId confirm(TicketType type, Map<TicketId, Long> selected, String revision,
      List<TicketId> order, String title, int design, int implementation, String user)
      throws IOException {
    synchronized (store.dependencies()) {
      return board.exclusive(() -> {
        recover();
        final MergeReview current = preview.review(type, selected);
        if (!current.blockers().isEmpty() || !revision(current).equals(revision)) {
          throw new TicketOptimisticLockingException(
              "Tickets, workers or dependencies changed. Return to the board and review again.");
        }
        final MergeReview ordered = current.ordered(order);
        final TicketDraft draft = ordered.draft(title, current.design().selected(design),
            current.implementation().selected(implementation));
        try {
          final TicketDbo ticket = store.registerMerge(ordered, draft, user, (created, write) -> {
            final TodoMergeDbo plan = TodoMergeDbo.prepare(created.id(), user, ordered);
            publication.stage(plan, write);
            journal.prepare(plan);
          });
          recover();
          return ticket.id();
        } finally {
          journal.isolate();
        }
      });
    }
  }

  public String revision(MergeReview review) throws IOException {
    return TicketGitRepoStorage.reviewRevision(review);
  }

  /** A single-ticket journal can require manual repair. Leave other tickets accessible. */
  void recoverOnOpen() throws IOException {
    try {
      recover();
    } catch (final IOException | RuntimeException failure) {
      if (board.unfinishedMerge.isEmpty()) {
        throw failure;
      }
      board.problems.invalid(board.writes().directory(),
          "Recover interrupted To do merge writes and reopen the board.", failure);
    }
  }

  /** Called before exposing the store, or with exclusive board ownership. */
  private void recover() throws IOException {
    board.unfinishedMerge = Set.of();
    try {
      final Optional<TodoMergeDbo> pending = journal.pending();
      if (pending.isPresent()) {
        publication.finish(pending.get());
        journal.complete();
      }
    } finally {
      journal.isolate();
    }
  }
}
