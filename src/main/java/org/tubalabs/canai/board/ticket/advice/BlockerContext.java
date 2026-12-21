package org.tubalabs.canai.board.ticket.advice;

import java.util.NoSuchElementException;
import java.util.Optional;
import org.tubalabs.canai.board.ticket.TicketBlocker;
import org.tubalabs.canai.board.ticket.TicketBlocker.Kind;
import org.tubalabs.canai.board.ticket.TicketId;
import org.tubalabs.canai.board.ticket.cancellation.TicketCancellationDbo;
import org.tubalabs.canai.board.ticket.persistence.TicketGitRepoStorage;

/** Check that a polling request still belongs to the displayed blocker. */
public record BlockerContext(TicketGitRepoStorage store, AdviceSubject subject) {
  public void requireCurrent() {
    final TicketId id = subject.ticketId();
    final Optional<TicketCancellationDbo> cleanup = store.cancellations().current(id);
    if (cleanup.isPresent()) {
      cleanup.filter(TicketCancellationDbo::failed)
          .filter(item -> subject.question().isEmpty()
              && item.exchange().orElseThrow().equals(subject.reference())).orElseThrow();
      return;
    }
    final TicketBlocker blocker = store.blocker(id)
        .filter(item -> item.reference().equals(subject.reference()))
        .filter(item -> (item.kind() == Kind.INTERVIEW) == subject.question().isPresent())
        .orElseThrow(() -> new NoSuchElementException("This blocker changed."));
    if (blocker.kind() == Kind.INTERVIEW) {
      store.inputQuestions().find(id, subject.reference(), subject.question().orElseThrow())
          .orElseThrow();
    }
  }
}
