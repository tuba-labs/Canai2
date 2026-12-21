package org.tubalabs.canai.app.report;

import java.net.URI;
import java.time.OffsetDateTime;
import java.util.Optional;
import lombok.Builder;
import org.tubalabs.canai.app.report.ReportSnapshot.Status;
import org.tubalabs.canai.board.ticket.TicketId;
import org.tubalabs.canai.integration.notification.BlogPost;

/** Spring event. The board, ticket and revision identify a delivery across retries. */
@Builder(toBuilder = true)
public record ReportPublished(Type type, String board, TicketId ticket, URI articleUrl,
                              int revision, int iteration, Status status,
                              OffsetDateTime updatedAt, String title, String excerpt,
                              Optional<URI> screenshot, Optional<Status> previousStatus,
                              int previousIteration, Optional<BlogPost> post) {
  public enum Type {
    PUBLISHED, REPUBLISHED
  }
}
