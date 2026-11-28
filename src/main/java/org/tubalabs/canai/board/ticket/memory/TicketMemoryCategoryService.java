package org.tubalabs.canai.board.ticket.memory;

import java.util.List;
import java.util.Optional;
import org.tubalabs.canai.board.ticket.TicketId;

public interface TicketMemoryCategoryService {
  TicketMemoryCategoryDbo add(TicketId ticket, String categoryId, String userId);

  Optional<TicketMemoryCategoryDbo> find(TicketId ticket, String categoryId);

  List<TicketMemoryCategoryDbo> list(TicketId ticket);

  void remove(TicketId ticket, String categoryId);
}
