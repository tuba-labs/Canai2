package org.tubalabs.canai.board.ticket.attachments;

import java.time.OffsetDateTime;
import java.util.UUID;
import lombok.Builder;
import lombok.NonNull;
import org.tubalabs.canai.board.ticket.TicketChild;
import org.tubalabs.canai.board.ticket.TicketFields;
import org.tubalabs.canai.board.ticket.TicketId;

@Builder(toBuilder = true)
public record TicketAttachmentDbo(
    @NonNull TicketId ticketId,
    @NonNull UUID id,
    @NonNull String userId,
    @NonNull String originalFilename,
    @NonNull String storedFilename,
    @NonNull String mimeType,
    long size,
    @NonNull OffsetDateTime uploaded) implements TicketChild {

  public TicketAttachmentDbo {
    TicketFields.user(userId);
    TicketFields.line(originalFilename, "original filename", 512);
    if (originalFilename.indexOf('/') >= 0 || originalFilename.indexOf('\\') >= 0) {
      throw new IllegalArgumentException("Expected an original filename without path components.");
    }
    TicketFields.line(mimeType, "MIME type", 255);
    AttachmentNames.requireStored(storedFilename);
    if (size < 0) {
      throw new IllegalArgumentException("Negative attachment size.");
    }
  }

  /**
   * Opaque content reference within this ticket.
   */
  public String fileRef() {
    return id.toString();
  }
}
