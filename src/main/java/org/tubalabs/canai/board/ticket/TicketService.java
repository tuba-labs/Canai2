package org.tubalabs.canai.board.ticket;

import java.util.List;
import java.util.Optional;

public interface TicketService {
  TicketDbo createTicket(String title, String text, TicketPriority priority);

  Optional<TicketDbo> find(TicketId id);

  List<TicketMetadata> listActive();

  /**
   * Checks the supplied core version and owns the completion date and testing iteration.
   */
  TicketDbo saveTicket(TicketDbo ticket);
}
