package org.tubalabs.canai.app.report;

import java.net.URI;
import java.time.OffsetDateTime;
import org.tubalabs.canai.board.ticket.TicketId;

/** Spring event. The board, ticket and revision identify a delivery across retries. */
public record ReportPublished(Type type, String board, TicketId ticket, URI articleUrl,
                              int revision, int iteration, ReportSnapshot.Status status,
                              OffsetDateTime updatedAt) {
  public enum Type {
    PUBLISHED, REPUBLISHED
  }
}
