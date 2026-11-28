package org.tubalabs.canai.board.ticket.persistence;

import java.util.List;
import java.util.Optional;
import org.tubalabs.canai.board.ticket.TicketId;
import org.tubalabs.canai.board.ticket.memory.TicketMemoryCategoryDbo;
import org.tubalabs.canai.board.ticket.memory.TicketMemoryCategoryService;
import org.tubalabs.canai.board.ticket.memory.TicketMemoryIds;

final class FileMemoryCategories implements TicketMemoryCategoryService {
  private final TicketBoard board;
  private final MemoryLinks<TicketMemoryCategoryDbo> links;

  FileMemoryCategories(TicketBoard board) {
    this.board = board;
    links = new MemoryLinks<>(board, "categories", TicketMemoryCategoryDbo.class,
        TicketMemoryCategoryDbo::categoryId, TicketMemoryIds::category);
  }

  @Override
  public TicketMemoryCategoryDbo add(TicketId ticket, String categoryId, String userId) {
    return links.add(
        new TicketMemoryCategoryDbo(ticket, TicketMemoryIds.category(ticket, categoryId),
            categoryId, userId, board.now()));
  }

  @Override
  public Optional<TicketMemoryCategoryDbo> find(TicketId ticket, String categoryId) {
    return links.find(ticket, categoryId);
  }

  @Override
  public List<TicketMemoryCategoryDbo> list(TicketId ticket) {
    return links.list(ticket);
  }

  @Override
  public void remove(TicketId ticket, String categoryId) {
    links.remove(ticket, categoryId);
  }
}
