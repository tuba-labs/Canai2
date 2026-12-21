package org.tubalabs.canai.app.report.video;

import java.io.IOException;
import java.net.URI;
import java.nio.file.NoSuchFileException;
import java.nio.file.Path;
import java.util.Optional;
import java.util.UUID;
import lombok.extern.slf4j.Slf4j;
import org.tubalabs.canai.app.board.registration.BoardBaseDbo;
import org.tubalabs.canai.board.ticket.TicketId;

/** A confirmed link, an active upload, or no video for this publication. */
@Slf4j
public record PublicationVideo(Optional<URI> url, boolean pending) {
  private static final PublicationVideo NONE = new PublicationVideo(Optional.empty(), false);

  public static PublicationVideo read(Path checkout, BoardBaseDbo board, TicketId ticket,
      int iteration, UUID exchange) {
    try {
      final VideoStore store = new VideoStore(checkout, board);
      // Delivery saves the link before removing the job. Check the link last so an
      // upload finishing during this read cannot look like a report without a video.
      final Optional<VideoJobDbo> job = pendingUpload(store, exchange)
          .filter(row -> ticket.equals(row.ticket()) && iteration == row.iteration())
          .filter(row -> row.upload().isPresent() && !row.held() && !row.expired());
      if (store.linked(exchange)) {
        final VideoLinkDbo link = store.link(exchange);
        return ticket.equals(link.ticket()) && iteration == link.iteration()
            ? new PublicationVideo(Optional.of(URI.create(link.url())), false) : NONE;
      }
      if (job.isPresent() && store.settings().filter(YouTubeSettingsDbo::enabled)
              .filter(account -> account.authorization().equals(job.get().authorization()))
              .isPresent()) {
        return new PublicationVideo(Optional.empty(), true);
      }
    } catch (final IOException | RuntimeException failure) {
      log.warn("Could not check publication video for {} on {}", ticket, board.id());
    }
    return NONE;
  }

  private static Optional<VideoJobDbo> pendingUpload(VideoStore store, UUID exchange)
      throws IOException {
    try {
      return store.job(exchange);
    } catch (final NoSuchFileException removed) {
      return Optional.empty();
    }
  }
}
