package org.tubalabs.canai.integration.notification;

import java.net.URI;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.stream.IntStream;
import lombok.Builder;
import org.tubalabs.canai.board.ticket.report.Excitement;

/** Frozen public copy for one iteration. The board identifies the local generated assets. */
@Builder(toBuilder = true)
public record BlogPost(String board, String body, Optional<URI> video, String imagePrefix,
                       int imageCount, String imageDigest, Excitement excitement) {
  public BlogPost(String board, String body, Optional<URI> video, String imagePrefix,
      int imageCount, String imageDigest) {
    this(board, body, video, imagePrefix, imageCount, imageDigest, Excitement.AVERAGE);
  }

  public BlogPost {
    // Older publication journals and queued messages predate ratings.
    excitement = Objects.requireNonNullElse(excitement, Excitement.AVERAGE);
    if (imageCount < 0 || imageCount > 4
        || !imagePrefix.matches("(?:20\\d{2}/(?:0[1-9]|1[0-2])/)?CA-\\d{6}-[A-Z2-9]{6}-\\d+-")) {
      throw new IllegalArgumentException("Invalid blog screenshots.");
    }
    if (video.isPresent() && !video.get().toString()
        .matches("https://www\\.youtube\\.com/watch\\?v=[A-Za-z0-9_-]{11}")) {
      throw new IllegalArgumentException("Invalid blog video.");
    }
  }

  public List<String> images() {
    final String name = imagePrefix.substring(imagePrefix.lastIndexOf('/') + 1);
    return IntStream.range(0, imageCount).mapToObj(i -> name + i + ".png").toList();
  }
}
