package org.tubalabs.canai.board.ticket.attachments;

import java.io.InputStream;
import java.io.OutputStream;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.tubalabs.canai.board.ticket.TicketId;

public interface TicketAttachmentService {
  TicketAttachmentDbo add(TicketId ticket, String userId, String filename, String mimeType,
      InputStream content);

  Optional<TicketAttachmentDbo> find(TicketId ticket, UUID id);

  List<TicketAttachmentDbo> list(TicketId ticket);

  /**
   * Streams the selected file under the ticket lock. The caller owns the destination.
   */
  void copyContent(TicketId ticket, UUID id, OutputStream destination);

  TicketAttachmentDbo replace(TicketId ticket, UUID id, String userId, String filename,
      String mimeType, InputStream content);

  void delete(TicketId ticket, UUID id);
}
