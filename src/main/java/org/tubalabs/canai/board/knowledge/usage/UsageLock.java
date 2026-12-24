package org.tubalabs.canai.board.knowledge.usage;

import static java.nio.file.LinkOption.NOFOLLOW_LINKS;
import static java.nio.file.StandardOpenOption.CREATE;
import static java.nio.file.StandardOpenOption.WRITE;

import java.io.IOException;
import java.nio.channels.FileChannel;
import java.nio.channels.FileLock;
import java.nio.file.Path;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import org.tubalabs.canai.board.ticket.persistence.files.IoSupplier;
import org.tubalabs.canai.tools.RepositoryFiles;

/** Serialize independent statistics instances and board Git operations across handovers. */
record UsageLock(RepositoryFiles files, Path root) {
  private static final Map<Path, Object> LOCKS = new ConcurrentHashMap<>();

  <T> T exclusive(IoSupplier<T> operation) throws IOException {
    synchronized (LOCKS.computeIfAbsent(root, ignored -> new Object())) {
      final Path work = root.resolve(".tmp");
      files.prepareIgnoredDirectory(work);
      final Path lock = work.resolve("usage.lock");
      files.regular(lock);
      try (final FileChannel channel = FileChannel.open(lock, CREATE, WRITE, NOFOLLOW_LINKS);
           final FileLock ignored = channel.lock()) {
        return operation.get();
      }
    }
  }
}
