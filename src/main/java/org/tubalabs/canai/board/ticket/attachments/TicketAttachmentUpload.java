package org.tubalabs.canai.board.ticket.attachments;

import java.io.IOException;
import java.io.InputStream;
import java.util.UUID;
import lombok.NonNull;

/** An attachment whose content can be opened when the ticket is staged. */
public record TicketAttachmentUpload(
    @NonNull UUID id, @NonNull String filename, @NonNull String mimeType, @NonNull Content content) {
  public TicketAttachmentUpload(String filename, String mimeType, Content content) {
    this(UUID.randomUUID(), filename, mimeType, content);
  }

  @FunctionalInterface
  public interface Content {
    InputStream open() throws IOException;
  }
}
