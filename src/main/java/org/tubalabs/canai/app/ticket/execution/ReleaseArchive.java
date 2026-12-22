package org.tubalabs.canai.app.ticket.execution;

import java.util.List;
import java.util.Optional;
import org.tubalabs.canai.board.ticket.TicketDbo;
import org.tubalabs.canai.board.ticket.TicketOptimisticLockingException;
import org.tubalabs.canai.board.ticket.boardstate.TicketStatus;
import org.tubalabs.canai.board.ticket.work.ReleaseMemberDbo;
import org.tubalabs.canai.board.ticket.work.TicketMergeDbo;

/** Once tags are confirmed a restarted worker continues the per-ticket archive. */
record ReleaseArchive(TicketExecution execution, List<ReleaseMemberDbo> members) {
  void finish() {
    for (final ReleaseMemberDbo member : members) {
      TicketExecution.checkInterrupted();
      execution.store().readConsistently(member.included(), () -> {
        execution.owned(() -> null);
        final TicketDbo ticket = execution.store().tickets().find(member.included()).orElseThrow();
        if (ticket.status() == TicketStatus.DONE) {
          return ticket;
        }
        if (ticket.status() != TicketStatus.TEST || ticket.responseVersion() != member.iteration()
            || execution.store().tested(ticket.id(), member.iteration())
                .flatMap(TicketMergeDbo::verified).filter(member.commit()::equals).isEmpty()) {
          throw new TicketOptimisticLockingException("Released ticket changed during archival.");
        }
        return execution.store().releases().archiveMember(member, ticket);
      });
    }
    execution.owned(() -> close(execution.ticket()));
  }

  private TicketDbo close(TicketDbo ticket) {
    return execution.store().tickets().saveTicket(ticket.toBuilder().status(TicketStatus.DONE)
        .ticketSubState(Optional.empty()).ready(false).build());
  }
}
