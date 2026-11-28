package org.tubalabs.canai.board.ticket.persistence;

import java.util.List;
import java.util.Optional;
import org.tubalabs.canai.board.ticket.TicketId;
import org.tubalabs.canai.board.ticket.memory.ConnectedMemoryDbo;
import org.tubalabs.canai.board.ticket.memory.TicketMemoryIds;
import org.tubalabs.canai.board.ticket.memory.TicketMemoryService;

final class FileConnectedMemories implements TicketMemoryService {
  private final TicketBoard board;
  private final MemoryLinks<ConnectedMemoryDbo> links;

  FileConnectedMemories(TicketBoard board) {
    this.board = board;
    links = new MemoryLinks<>(board, "memories", ConnectedMemoryDbo.class,
        ConnectedMemoryDbo::memoryId, TicketMemoryIds::memory);
  }

  @Override
  public ConnectedMemoryDbo connect(TicketId ticket, String memoryId, String userId) {
    return links.add(new ConnectedMemoryDbo(ticket, TicketMemoryIds.memory(ticket, memoryId),
        memoryId, userId, board.now()));
  }

  @Override
  public Optional<ConnectedMemoryDbo> find(TicketId ticket, String memoryId) {
    return links.find(ticket, memoryId);
  }

  @Override
  public List<ConnectedMemoryDbo> list(TicketId ticket) {
    return links.list(ticket);
  }

  @Override
  public void disconnect(TicketId ticket, String memoryId) {
    links.remove(ticket, memoryId);
  }
}
