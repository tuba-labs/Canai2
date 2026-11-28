package org.tubalabs.canai.board.ticket.comments;

import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.tubalabs.canai.board.ticket.TicketId;

public interface TicketCommentService {
  TicketCommentDbo add(TicketId ticket, String userId, String content);

  Optional<TicketCommentDbo> find(TicketId ticket, UUID id);

  List<TicketCommentDbo> list(TicketId ticket);

  TicketCommentDbo edit(TicketId ticket, UUID id, String content);

  void delete(TicketId ticket, UUID id);
}
