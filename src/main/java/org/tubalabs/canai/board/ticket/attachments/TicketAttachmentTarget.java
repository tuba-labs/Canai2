package org.tubalabs.canai.board.ticket.attachments;

import java.util.UUID;
import lombok.NonNull;

/** Identifies the feedback record that owns a file within its ticket. */
public record TicketAttachmentTarget(@NonNull Kind kind, @NonNull UUID id, int iteration) {
  public TicketAttachmentTarget {
    if (kind == Kind.TEST_RESPONSE ? iteration < 1 : iteration != 0) {
      throw new IllegalArgumentException("Invalid attachment target iteration.");
    }
  }

  public static TicketAttachmentTarget comment(UUID id) {
    return new TicketAttachmentTarget(Kind.COMMENT, id, 0);
  }

  public static TicketAttachmentTarget answer(UUID id) {
    return new TicketAttachmentTarget(Kind.ANSWER, id, 0);
  }

  public static TicketAttachmentTarget testResponse(UUID goal, int iteration) {
    return new TicketAttachmentTarget(Kind.TEST_RESPONSE, goal, iteration);
  }

  public enum Kind {
    COMMENT, ANSWER, TEST_RESPONSE
  }
}
