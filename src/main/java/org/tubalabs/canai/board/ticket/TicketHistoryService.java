package org.tubalabs.canai.board.ticket;

import java.time.LocalDate;
import java.util.List;

public interface TicketHistoryService {

  void moveTicketToHistory(TicketDbo dbo);

  /** createdDate is part of ticketId. Does not need to read tickets, only ids */
  TicketDbo getById(String ticketId);

  /** createdDate is part of ticketId. Does not need to read tickets, only ids */
  PaginatedResponse getByCreatedDate(LocalDate fromInclusive, LocalDate toInclusive, int pageNo);

  record PaginatedResponse(List<TicketDbo> dbo, int fromInclusive, int pageNo, int totalResults) {
  }
}
