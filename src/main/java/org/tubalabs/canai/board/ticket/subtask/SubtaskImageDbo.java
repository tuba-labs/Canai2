package org.tubalabs.canai.board.ticket.subtask;

import java.nio.charset.StandardCharsets;
import java.util.UUID;
import org.tubalabs.canai.board.ticket.TicketChild;
import org.tubalabs.canai.board.ticket.TicketId;

public record SubtaskImageDbo(TicketId ticketId, UUID id, UUID attempt, int position,
                              String name, UUID fileId, String alt) implements TicketChild {
  public static UUID key(TicketId ticket, UUID attempt, int position) {
    return UUID.nameUUIDFromBytes((ticket + "/" + attempt + "/" + position)
        .getBytes(StandardCharsets.UTF_8));
  }

  public SubtaskImage reference() {
    return new SubtaskImage(name, fileId, alt);
  }
}
