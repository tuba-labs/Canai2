package org.tubalabs.canai.board.ticket.persistence;

import java.nio.file.Path;
import java.util.Map;
import java.util.UUID;
import org.tubalabs.canai.board.ticket.TicketMetadata;

record CachedTicket(Path directory, UUID revision, TicketMetadata header, TicketTree tree,
                    Map<Path, Object> records) {
  boolean archived() {
    return header.completed().isPresent();
  }
}
