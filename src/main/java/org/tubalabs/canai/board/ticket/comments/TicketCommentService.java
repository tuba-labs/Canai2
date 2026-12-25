package org.tubalabs.canai.board.ticket.comments;

import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.tubalabs.canai.board.ticket.TicketId;
import org.tubalabs.canai.board.ticket.attachments.TicketAttachmentUpload;

public interface TicketCommentService {
  default TicketCommentDbo add(TicketId ticket, String userId, String content) {
    return add(ticket, userId, content, Optional.empty());
  }

  TicketCommentDbo add(TicketId ticket, String userId, String content,
      Optional<TicketCommentDbo.AuthorType> authorType);

  TicketCommentDbo add(TicketId ticket, String userId, String content,
      Optional<TicketCommentDbo.AuthorType> authorType, List<TicketAttachmentUpload> uploads);

  void recordSteering(TicketCommentDbo comment, List<TicketAttachmentUpload> uploads);

  Optional<TicketCommentDbo> find(TicketId ticket, UUID id);

  List<TicketCommentDbo> list(TicketId ticket);

  TicketCommentDbo edit(TicketId ticket, UUID id, String content);

  void delete(TicketId ticket, UUID id);
}
