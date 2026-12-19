package org.tubalabs.canai.http.ticket;

import jakarta.annotation.PostConstruct;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.time.Instant;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;
import java.util.stream.Stream;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;
import org.springframework.util.FileSystemUtils;
import org.tubalabs.canai.app.runtime.CanaiRuntimeDirectory;

/** Each directory is addressed by a digest of an independent browser cookie. */
@Component
@Slf4j
final class DraftHandoff {
  private static final Duration LIFETIME = Duration.ofMinutes(15);
  private final Instant started = Instant.now();
  private final Path root;
  private final RestartDraftStore store;

  DraftHandoff(CanaiRuntimeDirectory runtime, RestartDraftStore store) {
    this.root = runtime.path().resolve("restart-drafts");
    this.store = store;
  }

  @PostConstruct
  void expire() {
    if (Files.isDirectory(root)) {
      purge();
      CompletableFuture.delayedExecutor(LIFETIME.toMillis(), TimeUnit.MILLISECONDS)
          .execute(this::purge);
    }
  }

  private synchronized void purge() {
    try (final Stream<Path> paths = Files.list(root)) {
      for (final Path path : paths.toList()) {
        if (expired(path)) {
          FileSystemUtils.deleteRecursively(path);
        }
      }
    } catch (final IOException e) {
      log.warn("Could not remove expired restart drafts", e);
    }
  }

  private boolean expired(Path path) throws IOException {
    return Files.getLastModifiedTime(path).toInstant().plus(LIFETIME).isBefore(Instant.now());
  }

  synchronized TicketDraftSession take(String digest) throws IOException {
    final Path path = root.resolve(digest);
    if (Files.isDirectory(path) && !expired(path)
        && Files.getLastModifiedTime(path).toInstant().isBefore(started)) {
      final TicketDraftSession drafts = store.read(path);
      FileSystemUtils.deleteRecursively(path);
      return drafts;
    }
    return new TicketDraftSession();
  }

  synchronized void save(TicketDraftSession drafts, String digest) {
    if (drafts.rewrites().isEmpty() && drafts.releases().isEmpty()) {
      return;
    }
    try {
      final Path path = root.resolve(digest);
      final Path staging = Files.createTempDirectory(Files.createDirectories(root), "writing-");
      store.save(staging, drafts);
      FileSystemUtils.deleteRecursively(path);
      Files.move(staging, path);
    } catch (final IOException e) {
      throw new UncheckedIOException("Could not save drafts for restart.", e);
    }
  }
}
