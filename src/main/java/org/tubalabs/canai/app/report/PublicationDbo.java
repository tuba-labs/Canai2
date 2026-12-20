package org.tubalabs.canai.app.report;

import java.time.OffsetDateTime;
import java.util.Optional;
import lombok.Builder;
import org.tubalabs.canai.board.ticket.TicketId;

@Builder(toBuilder = true)
record PublicationDbo(TicketId ticket, int revision, String title, ReportSnapshot.Status status,
                      OffsetDateTime published, boolean details, Optional<Preview> preview) {
  record Preview(String excerpt, boolean screenshot) {
  }
}
