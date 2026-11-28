package org.tubalabs.canai.board.ticket.memory;

import java.util.List;
import java.util.Optional;
import org.tubalabs.canai.board.ticket.TicketId;

public interface TicketMemoryService {
  ConnectedMemoryDbo connect(TicketId ticket, String memoryId, String userId);

  Optional<ConnectedMemoryDbo> find(TicketId ticket, String memoryId);

  List<ConnectedMemoryDbo> list(TicketId ticket);

  void disconnect(TicketId ticket, String memoryId);
}
