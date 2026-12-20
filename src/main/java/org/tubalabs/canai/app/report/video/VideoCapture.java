package org.tubalabs.canai.app.report.video;

import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Instant;
import java.util.HexFormat;
import java.util.Optional;
import java.util.UUID;
import lombok.extern.slf4j.Slf4j;
import org.tubalabs.canai.app.board.registration.BoardBaseDbo;
import org.tubalabs.canai.app.report.BlogLocation;
import org.tubalabs.canai.app.report.video.webm.WebmRecording;
import org.tubalabs.canai.app.settings.BlogSettingsDbo;
import org.tubalabs.canai.board.ticket.TicketId;
import org.tubalabs.canai.integration.youtube.YouTubeApi.Upload;
import org.tubalabs.canai.tools.RepositoryFiles;

/** A recording can originate only in a local run. Ticket history never supplies a path. */
@Slf4j
public record VideoCapture(BoardBaseDbo board, Path checkout) {
  public void stage(Path runtime, Path report, TicketId ticket, UUID exchange, int iteration,
      Optional<String> caption) {
    final Path path = report.resolve("demo.webm");
    try {
      final RepositoryFiles files = new RepositoryFiles(runtime);
      if (!files.regular(path)) {
        if (caption.isPresent()) {
          log.warn("Missing report video for {}", ticket);
        }
        return;
      }
      try {
        if (caption.isPresent()) {
          stage(files, path, ticket, exchange, iteration, caption.get());
        }
      } finally {
        Files.deleteIfExists(path);
      }
    } catch (final IOException | RuntimeException e) {
      log.warn("Skipped unsafe, invalid or unavailable report video for {}", ticket);
    }
  }

  private void stage(RepositoryFiles files, Path path, TicketId ticket, UUID exchange,
      int iteration, String caption) throws IOException {
    final VideoStore store = new VideoStore(checkout, board);
    final Optional<YouTubeSettingsDbo> settings = store.settings()
        .filter(YouTubeSettingsDbo::enabled);
    if (settings.isEmpty() || store.job(exchange).isPresent() || store.linked(exchange)) {
      return;
    }
    if (caption.isBlank() || caption.codePointCount(0, caption.length()) > 100
        || files.fileAttributes(path).size() > WebmRecording.LIMIT
        || path.getFileSystem().supportedFileAttributeViews().contains("unix")
        && !Files.getAttribute(path, "unix:nlink", LinkOption.NOFOLLOW_LINKS).equals(1)) {
      throw new IOException("Expected one public recording and a short caption.");
    }
    final byte[] bytes;
    try (final InputStream input = files.input(path)) {
      bytes = new WebmRecording().sanitize(input.readNBytes(WebmRecording.LIMIT + 1));
    }
    store.stage(new VideoJobDbo(exchange, ticket, iteration, settings.get().authorization(),
        digest(bytes), caption, Instant.now(), Optional.empty(), Optional.empty(), Instant.EPOCH,
        Optional.empty(), false), bytes);
  }

  public void testing(TicketId ticket, int iteration, UUID exchange, BlogSettingsDbo blog) {
    try {
      final VideoStore store = new VideoStore(checkout, board);
      final Optional<VideoJobDbo> staged = store.job(exchange)
          .filter(row -> row.upload().isEmpty() && row.ticket().equals(ticket)
              && row.iteration() == iteration);
      if (staged.isEmpty()) {
        return;
      }
      final VideoJobDbo job = staged.get();
      final Optional<YouTubeSettingsDbo> settings = store.settings()
          .filter(row -> blog.publish() && row.enabled()
              && row.authorization().equals(job.authorization()));
      if (settings.isEmpty()) {
        store.discard(exchange);
        return;
      }
      final Upload metadata;
      try {
        metadata = settings.get().options().metadata(
            BlogLocation.videoArticle(checkout, board, blog, ticket),
            ticket, iteration, job.caption());
      } catch (final IllegalArgumentException invalid) {
        store.save(job.toBuilder().problem(Optional.of(
            "Invalid video metadata. Check upload settings and save again.")).build());
        return;
      }
      store.save(job.toBuilder().upload(Optional.of(metadata)).problem(Optional.empty()).build());
    } catch (final IOException | RuntimeException e) {
      log.warn("Could not queue YouTube video for {}", ticket);
    }
  }

  static String digest(byte[] media) {
    try {
      return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(media));
    } catch (final NoSuchAlgorithmException e) {
      throw new IllegalStateException(e);
    }
  }
}
