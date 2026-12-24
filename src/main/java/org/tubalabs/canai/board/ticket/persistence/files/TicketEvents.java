package org.tubalabs.canai.board.ticket.persistence.files;

import static java.nio.file.LinkOption.NOFOLLOW_LINKS;

import java.io.IOException;
import java.io.InputStream;
import java.lang.ref.SoftReference;
import java.nio.ByteBuffer;
import java.nio.channels.FileChannel;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.nio.file.attribute.BasicFileAttributes;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.concurrent.ConcurrentHashMap;
import org.tubalabs.canai.tools.RepositoryFiles;

final class TicketEvents {
  private final Map<Path, SoftReference<TicketProjection>> cache = new ConcurrentHashMap<>();
  private final List<Path> active;
  private final List<Path> archives;
  final RepositoryFiles disk;

  TicketEvents(TicketFiles files) {
    disk = new RepositoryFiles(files) {
      @Override
      protected Path storageRoot(Path path) {
        return files.storageRoot(path);
      }
    };
    active = List.of(files.activeTickets(), files.privateTickets(),
        files.yoloArchiveRoot());
    archives = files.archives();
  }

  Path root(Path path) {
    for (final Path parent : active) {
      if (path.startsWith(parent) && path.getNameCount() > parent.getNameCount()) {
        return parent.resolve(path.getName(parent.getNameCount()));
      }
    }
    for (final Path parent : archives) {
      final int index = parent.getNameCount();
      if (path.startsWith(parent) && path.getNameCount() > index + 1) {
        return parent.resolve(path.subpath(index, index + 2));
      }
    }
    return null;
  }

  void clear() {
    cache.clear();
  }

  void forget(Path root) {
    cache.remove(root);
  }

  void committed(Path source, Path destination, TicketState state) throws IOException {
    forget(source);
    cache.put(destination, new SoftReference<>(new TicketProjection(destination, state,
        disk.fileAttributes(destination.resolve(TicketEvent.NAME)))));
  }

  TicketProjection load(Path root) throws IOException {
    final Path file = root.resolve(TicketEvent.NAME);
    final SoftReference<TicketProjection> cached = cache.get(root);
    final TicketProjection previous = cached == null ? null : cached.get();
    final BasicFileAttributes attrs = previous == null ? disk.fileAttributes(file)
        : Files.readAttributes(file, BasicFileAttributes.class, NOFOLLOW_LINKS);
    if (previous != null && previous.stamp().size() == attrs.size()
        && previous.stamp().lastModifiedTime().equals(attrs.lastModifiedTime())
        && Objects.equals(previous.stamp().fileKey(), attrs.fileKey())) {
      return previous;
    }
    if (previous != null) {
      disk.requireFile(file);
    }
    final TicketState state;
    try (final FileChannel channel = FileChannel.open(file, StandardOpenOption.READ, NOFOLLOW_LINKS);
         final InputStream input = Files.newInputStream(file, NOFOLLOW_LINKS)) {
      final ByteBuffer end = ByteBuffer.allocate(1);
      if (attrs.size() == 0 || channel.read(end, attrs.size() - 1) != 1
          || end.get(0) != '\n') {
        throw new IOException("Incomplete ticket event. Recover the interrupted append.");
      }
      state = TicketEvent.replay(input, root.getFileName().toString());
    }
    final TicketProjection loaded = new TicketProjection(root, state, attrs);
    cache.put(root, new SoftReference<>(loaded));
    return loaded;
  }
}
