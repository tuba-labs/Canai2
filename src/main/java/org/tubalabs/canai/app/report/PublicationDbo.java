package org.tubalabs.canai.app.report;

import java.time.OffsetDateTime;
import java.util.Optional;
import java.util.UUID;
import lombok.Builder;
import org.tubalabs.canai.board.ticket.TicketId;
import org.tubalabs.canai.integration.notification.BlogPost;

@Builder(toBuilder = true)
record PublicationDbo(TicketId ticket, int revision, String title, ReportSnapshot.Status status,
                      OffsetDateTime published, boolean details, Optional<Preview> preview,
                      Optional<UUID> videos, Optional<Boolean> monthly,
                      Optional<String> separateRepository) {
  String path() {
    return folder() + ticket + ".html";
  }

  String folder() {
    return BlogLocation.folder(ticket, monthly.orElse(false));
  }

  record Preview(String excerpt, boolean screenshot, Optional<BlogPost> post) {
  }
}
