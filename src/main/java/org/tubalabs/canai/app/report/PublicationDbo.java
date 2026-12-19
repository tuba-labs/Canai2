package org.tubalabs.canai.app.report;

import java.time.OffsetDateTime;
import org.tubalabs.canai.board.ticket.TicketId;

record PublicationDbo(TicketId ticket, int revision, String title, ReportSnapshot.Status status,
                      OffsetDateTime published, boolean details) {
}
