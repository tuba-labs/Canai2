package org.tubalabs.canai.http.ticket;

import java.util.Optional;
import org.tubalabs.canai.board.ticket.TicketId;
import org.tubalabs.canai.board.ticket.cancellation.TicketCancellationDbo;
import org.tubalabs.canai.board.ticket.cancellation.TicketCancellationDbo.State;
import org.tubalabs.canai.board.ticket.persistence.TicketGitRepoStorage;

record TicketCancellationView(TicketCancellationDbo job) {
  static Optional<TicketCancellationView> find(TicketGitRepoStorage store, TicketId id) {
    return store.cancellations().current(id).map(TicketCancellationView::new);
  }

  public boolean canceled() {
    return job.state() == State.CANCELED;
  }
}
