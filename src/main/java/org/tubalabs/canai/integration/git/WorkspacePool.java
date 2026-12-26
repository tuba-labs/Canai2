package org.tubalabs.canai.integration.git;

import static java.nio.charset.StandardCharsets.UTF_8;
import static java.nio.file.StandardCopyOption.ATOMIC_MOVE;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.NoSuchFileException;
import java.nio.file.Path;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import org.tubalabs.canai.tools.RepositoryFiles;

/** Only a completed rename into this board's idle directory makes a checkout available. */
public record WorkspacePool(Path runs, Path source, String repository, int limit, Trust trust) {
  /** Share the board trust monitor across pool instances and board-wide changes. */
  public interface Trust {
    void idle(Path source, Path checkout, boolean parked) throws IOException;
  }

  Path directory() {
    return directory(runs, source, repository);
  }

  private static Path directory(Path runs, Path source, String repository) {
    final String key = runs + "\0" + source + "\0" + repository;
    return runs.resolve(".pool-" + UUID.nameUUIDFromBytes(key.getBytes(UTF_8)));
  }

  boolean accepts(Path board, Path ticket) {
    return limit > 0 && repository != null && !repository.isBlank()
        && source.equals(board) && runs.equals(ticket.getParent());
  }

  public static Set<Path> checkouts(RepositoryFiles files, Path runs, Path source, String repository)
      throws IOException {
    final Set<Path> checkouts = new LinkedHashSet<>();
    for (final Path entry : idle(files, directory(runs, source, repository))) {
      if (files.directory(entry.resolve(".git"))) {
        checkouts.add(entry.toRealPath());
      }
    }
    return checkouts;
  }

  private static List<Path> idle(RepositoryFiles files, Path directory) throws IOException {
    return files.entries(directory).stream().filter(path -> path.getFileName().toString()
        .matches("[0-9a-f]{40}([0-9a-f]{24})?-[0-9a-f]{16}"))
        .toList();
  }

  Optional<String> claim(Path stage) throws IOException {
    final RepositoryFiles files = new RepositoryFiles(runs);
    for (final Path entry : idle(files, directory())) {
      if (remove(files, entry, () -> Files.move(entry, stage, ATOMIC_MOVE))) {
        return Optional.of(entry.getFileName().toString().split("-", 2)[0]);
      }
    }
    return Optional.empty();
  }

  void park(Path stage, String commit) throws IOException {
    final RepositoryFiles files = new RepositoryFiles(runs);
    files.createDirectories(directory());
    // Leave room for pack names under the Git for Windows path limit.
    final String suffix = "%016x".formatted(UUID.randomUUID().getLeastSignificantBits());
    final Path entry = directory().resolve(commit + "-" + suffix);
    synchronized (trust) {
      Files.move(stage, entry, ATOMIC_MOVE);
      try {
        trust.idle(source, entry, true);
      } catch (final IOException | RuntimeException failure) {
        Files.move(entry, stage, ATOMIC_MOVE);
        throw failure;
      }
    }
    trim();
  }

  void trim() throws IOException {
    if (Files.notExists(runs, LinkOption.NOFOLLOW_LINKS)) {
      return;
    }
    final RepositoryFiles files = new RepositoryFiles(runs);
    if (!files.directory(directory())) {
      return;
    }
    final RetiredWorkspace retired = new RetiredWorkspace(directory(), files);
    for (final Path entry : idle(files, directory()).stream().skip(limit).toList()) {
      remove(files, entry, () -> retired.move(entry));
    }
    retired.purge();
  }

  private interface Move {
    void run() throws IOException;
  }

  private boolean remove(RepositoryFiles files, Path entry, Move move) throws IOException {
    synchronized (trust) {
      if (!files.directory(entry)) {
        return false;
      }
      // Leave the checkout available for retry if its grant cannot be removed.
      trust.idle(source, entry, false);
      try {
        move.run();
        return true;
      } catch (final NoSuchFileException claimed) {
        return false;
      } catch (final IOException | RuntimeException failure) {
        trust.idle(source, entry, true);
        throw failure;
      }
    }
  }
}
