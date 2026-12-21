package org.tubalabs.canai.app.report.video;

import java.net.URI;
import java.time.Instant;
import java.util.Optional;
import java.util.UUID;
import lombok.Builder;
import org.tubalabs.canai.board.ticket.TicketId;
import org.tubalabs.canai.integration.youtube.YouTubeApi.Upload;

@Builder(toBuilder = true)
record VideoJobDbo(UUID exchange, TicketId ticket, int iteration, UUID authorization,
                   String digest, String caption, Instant created, Optional<Upload> upload,
                   Optional<URI> session, Instant retry, Optional<String> problem, boolean held) {
  @Override
  public String toString() {
    return "Video delivery for " + ticket;
  }
}
