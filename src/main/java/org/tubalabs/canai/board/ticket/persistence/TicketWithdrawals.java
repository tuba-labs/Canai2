package org.tubalabs.canai.board.ticket.persistence;

import java.util.Optional;
import java.util.function.Consumer;
import org.tubalabs.canai.board.ticket.TicketDbo;
import org.tubalabs.canai.board.ticket.TicketDraft;
import org.tubalabs.canai.board.ticket.TicketId;
import org.tubalabs.canai.board.ticket.boardstate.TicketStatus;
import org.tubalabs.canai.board.ticket.cancellation.TicketCancellationDbo;
import org.tubalabs.canai.board.ticket.persistence.records.ChildRecords;
import org.tubalabs.canai.board.ticket.work.TicketMergeDbo;

/** Start directly at the agent revert step, with the original ticket's published merge. */
record TicketWithdrawals(FileTickets tickets, ChildRecords<TicketMergeDbo> merges) {

  TicketId queue(TicketDbo original, TicketCancellationDbo job, String published,
                 Consumer<TicketId> reserve) {
    // A restart can occur between creating the withdrawal and archiving its source.
    if (job.withdrawal().isPresent()) {
      final TicketId existing = job.withdrawal().orElseThrow();
      if (tickets.find(existing).isPresent()) {
        merges.find(existing, TicketMergeDbo.key(existing))
            .filter(merge -> merge.withdrawalOf().equals(Optional.of(original.id()))
                && merge.source().equals(published))
            .orElseThrow(() -> new IllegalStateException("Withdrawal checkpoint changed."));
        return existing;
      }
    }
    final String title = "Withdraw " + original.id().value();
    final String text = "Revert the published changes for canceled ticket "
        + original.id().value() + " (" + original.title() + ").\n\nLatest merge " + published;
    final TicketDraft draft = new TicketDraft(title, text, original.priority(), true,
        original.suggestedDesignEngine(), original.suggestedImplementationEngine(), "",
        job.withdrawal());
    return tickets.createTicket(draft, ticket -> ticket.toBuilder().status(TicketStatus.RUNNING)
        .ticketSubState(Optional.of(TicketStatus.RUNNING.substate().REVERTING)).build(),
        (ticket, write) -> {
          reserve.accept(ticket.id());
          final TicketMergeDbo checkpoint = new TicketMergeDbo(ticket.id(),
              TicketMergeDbo.key(ticket.id()), published, Optional.empty(), Optional.empty())
              .toBuilder().withdrawalOf(Optional.of(original.id())).build();
          merges.stage(write, checkpoint, Optional.empty());
        }).id();
  }
}
