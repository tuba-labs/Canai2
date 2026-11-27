package org.tubalabs.canai.board.ticket.attachments;

import lombok.NonNull;
import org.tubalabs.canai.board.ticket.TicketDbo;

public interface AttachmentService {
  record Response(
      /** The new dbo with the attachment added */
      TicketDbo dbo,
      /** The added attachment */
      AttachmentDbo changed) {
  }

  Response addAttachment(
      @NonNull TicketDbo ticketDbo,
      @NonNull String userId,
      @NonNull String fileName,
      @NonNull String mimeType,
      @NonNull byte[] bytes);

  Response deleteAttachment(@NonNull TicketDbo ticketDbo, @NonNull AttachmentDbo dbo);
}
