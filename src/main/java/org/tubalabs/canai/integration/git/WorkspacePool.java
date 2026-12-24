package org.tubalabs.canai.integration.git;

import static java.nio.charset.StandardCharsets.UTF_8;
import static java.nio.file.StandardCopyOption.ATOMIC_MOVE;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.NoSuchFileException;
import java.nio.file.Path;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.tubalabs.canai.tools.RepositoryFiles;

/** Only a completed rename into this board's idle directory makes a checkout available. */
public record WorkspacePool(Path runs, Path source, String repository, int limit) {
  Path directory() {
    final String key = runs + "\0" + source + "\0" + repository;
    return runs.resolve(".pool-" + UUID.nameUUIDFromBytes(key.getBytes(UTF_8)));
  }

  boolean accepts(Path board, Path ticket) {
    return limit > 0 && repository != null && !repository.isBlank()
        && source.equals(board) && runs.equals(ticket.getParent());
  }

  private List<Path> idle(RepositoryFiles files) throws IOException {
    return files.entries(directory()).stream().filter(path -> path.getFileName().toString()
        .matches("[0-9a-f]{40}([0-9a-f]{24})?-[0-9a-f]{16}"))
        .toList();
  }

  Optional<String> claim(Path stage) throws IOException {
    final RepositoryFiles files = new RepositoryFiles(runs);
    for (final Path entry : idle(files)) {
      try {
        if (files.directory(entry)) {
          Files.move(entry, stage, ATOMIC_MOVE);
          return Optional.of(entry.getFileName().toString().split("-", 2)[0]);
        }
      } catch (final NoSuchFileException claimed) {
        // A concurrent ticket or trim won this entry.
      }
    }
    return Optional.empty();
  }

  void park(Path stage, String commit) throws IOException {
    final RepositoryFiles files = new RepositoryFiles(runs);
    files.createDirectories(directory());
    // Leave room for pack names under the Git for Windows path limit.
    final String suffix = "%016x".formatted(UUID.randomUUID().getLeastSignificantBits());
    Files.move(stage, directory().resolve(commit + "-" + suffix), ATOMIC_MOVE);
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
    for (final Path entry : idle(files).stream().skip(limit).toList()) {
      try {
        retired.move(entry);
      } catch (final NoSuchFileException claimed) {
        // Never follow an entry out of the pool.
      }
    }
    retired.purge();
  }
}
