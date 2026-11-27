package org.tubalabs.canai.board.ticket.memory;

import java.util.List;
import org.tubalabs.canai.board.ticket.TicketDbo;

public interface MemoryTicketService {

  void connectTicketToMemory(TicketDbo ticketDbo, String tickerDbo);

  /**
   * May point to deleted memories
   */
  List<String> getConnectedMemories(TicketDbo ticketDbo);
}
