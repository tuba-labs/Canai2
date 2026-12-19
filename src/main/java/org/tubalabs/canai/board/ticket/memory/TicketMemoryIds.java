package org.tubalabs.canai.board.ticket.memory;

import static java.nio.charset.StandardCharsets.UTF_8;

import java.util.UUID;
import org.tubalabs.canai.board.memories.MemoryCategoryName;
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
    return id(ticket, "category", MemoryCategoryName.require(categoryId));
  }

  public static UUID memory(TicketId ticket, String memoryId) {
    TicketFields.line(memoryId, "entry ID", 255);
    if (!PortableFilename.valid(memoryId)) {
      throw new IllegalArgumentException("Expected an entry ID or a legacy filename.");
    }
    return id(ticket, "memory", memoryId);
  }

  private static UUID id(TicketId ticket, String kind, String target) {
    return UUID.nameUUIDFromBytes((ticket.value() + "/" + kind + "/" + target).getBytes(UTF_8));
  }
}
