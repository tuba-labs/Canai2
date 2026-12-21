package org.tubalabs.canai.board.ticket.memory;

import java.util.List;
import java.util.Map;
import java.util.Optional;
import org.tubalabs.canai.board.memories.CategoryAliases;
import org.tubalabs.canai.board.ticket.TicketId;

public interface TicketMemoryCategoryService {
  CategoryAliases aliases();

  TicketMemoryCategoryDbo add(TicketId ticket, String categoryId, String userId);

  Optional<TicketMemoryCategoryDbo> find(TicketId ticket, String categoryId);

  List<TicketMemoryCategoryDbo> list(TicketId ticket);

  Map<TicketId, List<TicketMemoryCategoryDbo>> listForTickets(List<TicketId> tickets);

  void remove(TicketId ticket, String categoryId);
}
