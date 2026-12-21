package org.tubalabs.canai.app.report.video;

import java.time.Instant;
import java.util.UUID;
import lombok.Builder;
import org.tubalabs.canai.board.ticket.TicketId;

@Builder(toBuilder = true)
public record VideoLinkDbo(UUID exchange, TicketId ticket, int iteration, String video,
                           Instant verified) {
  public VideoLinkDbo {
    if (!video.matches("[a-zA-Z0-9_-]{11}")) {
      throw new IllegalArgumentException("Invalid YouTube video ID.");
    }
  }

  public String url() {
    return "https://www.youtube.com/watch?v=" + video;
  }
}
