package org.tubalabs.canai.board.ticket.memory;

import static java.nio.charset.StandardCharsets.UTF_8;

import java.util.UUID;
import org.tubalabs.canai.board.ticket.TicketFields;
import org.tubalabs.canai.board.ticket.TicketId;
import org.tubalabs.canai.tools.PortableFilename;

/**
 * One stable association per ticket, catalog namespace and target.
 */
public final class TicketMemoryIds {
  private TicketMemoryIds() {
  }

  public static UUID category(TicketId ticket, String categoryId) {
    TicketFields.line(categoryId, "category ID", 256);
    if (categoryId.contains(",") || !categoryId.equals(categoryId.strip())) {
      throw new IllegalArgumentException("Expected a memory catalog category name.");
    }
    return id(ticket, "category", categoryId);
  }

  public static UUID memory(TicketId ticket, String memoryId) {
    TicketFields.line(memoryId, "memory ID", 255);
    if (!PortableFilename.valid(memoryId)) {
      throw new IllegalArgumentException("Expected a memory catalog filename.");
    }
    return id(ticket, "memory", memoryId);
  }

  private static UUID id(TicketId ticket, String kind, String target) {
    return UUID.nameUUIDFromBytes((ticket.value() + "/" + kind + "/" + target).getBytes(UTF_8));
  }
}
