package org.tubalabs.canai.app.restart;

import jakarta.annotation.PreDestroy;
import java.io.IOException;
import java.nio.channels.FileChannel;
import java.nio.channels.OverlappingFileLockException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import lombok.Getter;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;
import org.tubalabs.canai.app.runtime.CanaiRuntimeDirectory;

/** One lock for the runtime, including standalone launches from other checkouts. */
@Component
final class RuntimeOwnership {
  private final Path directory;
  @Getter
  private final boolean standby;
  private FileChannel owner;

  RuntimeOwnership(CanaiRuntimeDirectory runtime, @Value("${canai.standby:false}") boolean standby)
      throws IOException {
    directory = runtime.path();
    this.standby = standby;
    if (!standby) {
      acquire();
    }
  }

  synchronized void acquire() throws IOException {
    if (owner != null) {
      return;
    }
    final Path file = Files.createDirectories(directory).resolve("runtime.lock");
    final FileChannel channel = FileChannel.open(file, StandardOpenOption.CREATE,
        StandardOpenOption.WRITE);
    try {
      if (channel.tryLock() == null) {
        throw new IOException("Another Canai instance owns " + directory);
      }
      owner = channel;
    } catch (final OverlappingFileLockException e) {
      throw new IOException("Another Canai instance owns " + directory, e);
    } finally {
      if (owner == null) {
        channel.close();
      }
    }
  }

  @PreDestroy
  synchronized void release() throws IOException {
    if (owner != null) {
      owner.close();
      owner = null;
    }
  }
}
