package org.tubalabs.canai.board.ticket.report;

import java.nio.charset.StandardCharsets;
import java.util.UUID;
import org.tubalabs.canai.board.ticket.TicketChild;
import org.tubalabs.canai.board.ticket.TicketId;

/** The owning implementation exchange holds the original image reference and alt text. */
public record ReportImageDbo(TicketId ticketId, UUID id, UUID exchange, String filename)
    implements TicketChild {
  public static UUID key(UUID exchange, String filename) {
    return UUID.nameUUIDFromBytes((exchange + "/" + filename).getBytes(StandardCharsets.UTF_8));
  }
}
