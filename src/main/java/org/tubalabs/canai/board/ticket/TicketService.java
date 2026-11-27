package org.tubalabs.canai.board.ticket;

public interface TicketService {

  /** throw TicketOptimisticLockingException if version mismatch */
  TicketDbo saveTicket(TicketDbo ticketDbo);
}
