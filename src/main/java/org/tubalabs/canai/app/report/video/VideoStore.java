package org.tubalabs.canai.app.report.video;

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.tubalabs.canai.app.board.registration.BoardBaseDbo;
import org.tubalabs.canai.app.report.BlogLocation;
import org.tubalabs.canai.app.report.video.webm.WebmRecording;
import org.tubalabs.canai.board.ticket.persistence.files.TicketYaml;
import org.tubalabs.canai.integration.youtube.YouTubeApi.Client;
import org.tubalabs.canai.tools.RepositoryFiles;

/** Private registration storage, separate from all three Git histories. */
final class VideoStore {
  private final BoardBaseDbo board;
  private final RepositoryFiles files;
  private final Path root;
  private final Path clientFile;

  VideoStore(Path checkout, BoardBaseDbo board) throws IOException {
    this.board = board;
    files = new RepositoryFiles(checkout.getParent());
    root = BlogLocation.directory(checkout, board).resolve("youtube");
    clientFile = checkout.resolveSibling("youtube-client.yml");
  }

  Client client() throws IOException {
    return savedClient().orElseThrow(() -> new IOException("Configure Google OAuth.")).client();
  }

  Optional<YouTubeClientDbo> savedClient() throws IOException {
    if (!files.regular(clientFile)) {
      return Optional.empty();
    }
    final YouTubeClientDbo client = TicketYaml.read(files, clientFile, YouTubeClientDbo.class);
    YouTubeClientSettings.callback(board.id(), client.redirectUri().toString());
    if (client.clientId().isBlank() || client.clientSecret().isBlank()) {
      throw new IOException("Check Google OAuth settings.");
    }
    return Optional.of(client);
  }

  void save(YouTubeClientDbo client) throws IOException {
    save(clientFile, client);
  }

  Optional<YouTubeSettingsDbo> settings() throws IOException {
    final Path path = root.resolve("settings.yml");
    if (!files.regular(path)) {
      return Optional.empty();
    }
    final YouTubeSettingsDbo settings = TicketYaml.read(files, path, YouTubeSettingsDbo.class);
    return Optional.of(settings).filter(row -> board.gitPath().equals(row.repository()));
  }

  void save(YouTubeSettingsDbo settings) throws IOException {
    save(root.resolve("settings.yml"), settings);
  }

  void disconnect() throws IOException {
    Files.deleteIfExists(root.resolve("settings.yml"));
    for (final UUID exchange : ids("jobs")) {
      discard(exchange);
    }
    for (final UUID exchange : ids("links")) {
      unlink(exchange);
    }
  }

  void save(VideoJobDbo job) throws IOException {
    save(path("jobs", job.exchange()), job);
  }

  Optional<VideoJobDbo> job(UUID exchange) throws IOException {
    final Path path = path("jobs", exchange);
    if (!files.regular(path)) {
      return Optional.empty();
    }
    final VideoJobDbo job = TicketYaml.read(files, path, VideoJobDbo.class);
    if (!job.exchange().equals(exchange)) {
      throw new IOException("Mismatched video exchange.");
    }
    return Optional.of(job);
  }

  List<UUID> ids(String folder) throws IOException {
    final List<UUID> ids = new ArrayList<>();
    for (final Path path : files.entries(root.resolve(folder))) {
      final String name = path.getFileName().toString();
      if (name.endsWith(".yml")) {
        ids.add(UUID.fromString(name.substring(0, name.length() - 4)));
      }
    }
    return List.copyOf(ids);
  }

  VideoLinkDbo link(UUID exchange) throws IOException {
    final VideoLinkDbo link = TicketYaml.read(files, path("links", exchange), VideoLinkDbo.class);
    if (!link.exchange().equals(exchange)) {
      throw new IOException("Mismatched video link.");
    }
    return link;
  }

  boolean linked(UUID exchange) throws IOException {
    return files.regular(path("links", exchange));
  }

  void save(VideoLinkDbo link) throws IOException {
    save(path("links", link.exchange()), link);
  }

  void unlink(UUID exchange) throws IOException {
    Files.deleteIfExists(path("links", exchange));
  }

  void stage(VideoJobDbo job, byte[] media) throws IOException {
    files.createDirectories(root.resolve("jobs"));
    final Path path = media(job.exchange());
    final OutputStream output = Files.newOutputStream(path, StandardOpenOption.CREATE_NEW);
    try {
      try (output) {
        output.write(media);
      }
      save(job);
    } catch (final IOException e) {
      Files.deleteIfExists(path);
      throw e;
    }
  }

  void cleanOrphans() throws IOException {
    for (final Path file : files.entries(root.resolve("jobs"))) {
      final String name = file.getFileName().toString();
      if (name.endsWith(".webm") && files.fileAttributes(file).lastModifiedTime()
          .toInstant().isBefore(Instant.now().minusSeconds(3600))) {
        final UUID exchange = UUID.fromString(name.substring(0, name.length() - 5));
        if (!files.regular(path("jobs", exchange))) {
          Files.deleteIfExists(file);
        }
      }
    }
  }

  byte[] mediaContent(UUID exchange) throws IOException {
    try (final InputStream input = files.input(media(exchange))) {
      return input.readNBytes(WebmRecording.LIMIT + 1);
    }
  }

  void discard(UUID exchange) throws IOException {
    files.directory(root.resolve("jobs"));
    Files.deleteIfExists(media(exchange));
    Files.deleteIfExists(path("jobs", exchange));
  }

  private Path media(UUID exchange) {
    return root.resolve("jobs").resolve(exchange + ".webm");
  }

  private Path path(String folder, UUID exchange) {
    return root.resolve(folder).resolve(exchange + ".yml");
  }

  private void save(Path path, Object value) throws IOException {
    files.writeText(path, new String(TicketYaml.bytes(value), StandardCharsets.UTF_8));
  }
}
