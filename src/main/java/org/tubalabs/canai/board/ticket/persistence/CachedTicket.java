package org.tubalabs.canai.board.ticket.persistence;

import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.tubalabs.canai.board.ticket.TicketMetadata;
import org.tubalabs.canai.board.ticket.persistence.files.TicketChange;
import org.tubalabs.canai.board.ticket.persistence.files.TicketNotice;
import org.tubalabs.canai.board.ticket.work.ReleaseMemberDbo;

record CachedTicket(Path directory, UUID revision, TicketMetadata header, TicketTree tree,
                    Map<Path, Object> records, List<ReleaseMemberDbo> members, TicketChange change,
                    TicketNotice notice) {
  boolean archived() {
    return header.completed().isPresent();
  }
}
