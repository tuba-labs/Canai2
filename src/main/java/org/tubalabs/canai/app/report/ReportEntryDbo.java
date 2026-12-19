package org.tubalabs.canai.app.report;

import java.time.OffsetDateTime;
import java.util.Optional;
import java.util.UUID;
import org.tubalabs.canai.board.ticket.TicketId;

record ReportEntryDbo(TicketId ticket, int revision, int iteration, UUID exchange,
                      String title, OffsetDateTime at, ReportSnapshot.Status status,
                      Optional<TicketId> replacement) {
}
