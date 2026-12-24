package org.tubalabs.canai.board.ticket.persistence;

import java.io.IOException;
import java.nio.file.FileVisitResult;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.SimpleFileVisitor;
import java.nio.file.attribute.BasicFileAttributes;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/** Metadata only. The visitor never follows links or opens payloads. */
record TicketTree(Map<Path, BasicFileAttributes> files, Map<Path, List<Path>> directories) {
  static TicketTree scan(Path root, Path attempts, Path images) throws IOException {
    final Map<Path, BasicFileAttributes> files = new HashMap<>();
    final Map<Path, List<Path>> children = new HashMap<>();
    Files.walkFileTree(root, new SimpleFileVisitor<>() {
      @Override
      public FileVisitResult preVisitDirectory(Path path, BasicFileAttributes attrs)
          throws IOException {
        if (attrs.isOther() || !path.equals(path.toRealPath())) {
          throw new IOException("Redirected ticket directory " + path);
        }
        // Each item adds immutable evidence. The display cache only needs its progress
        // record. Ticket details read the requested page under the live ticket lock.
        if (path.equals(attempts) || path.equals(images)) {
          return FileVisitResult.SKIP_SUBTREE;
        }
        children.put(path, new ArrayList<>());
        if (!path.equals(root)) {
          children.get(path.getParent()).add(path);
        }
        return FileVisitResult.CONTINUE;
      }

      @Override
      public FileVisitResult visitFile(Path path, BasicFileAttributes attrs) throws IOException {
        if (!attrs.isRegularFile() || attrs.isOther()) {
          throw new IOException("Unexpected ticket file " + path);
        }
        files.put(path, attrs);
        children.get(path.getParent()).add(path);
        return FileVisitResult.CONTINUE;
      }
    });
    children.replaceAll((parent, paths) -> {
      paths.sort(Comparator.naturalOrder());
      return List.copyOf(paths);
    });
    return new TicketTree(Map.copyOf(files), Map.copyOf(children));
  }

  boolean unchanged(TicketTree previous) {
    if (!directories.equals(previous.directories)) {
      return false;
    }
    for (final Map.Entry<Path, BasicFileAttributes> entry : files.entrySet()) {
      final BasicFileAttributes now = entry.getValue();
      final BasicFileAttributes old = previous.files.get(entry.getKey());
      if (old == null || now.size() != old.size()
          || !now.lastModifiedTime().equals(old.lastModifiedTime())
          || !java.util.Objects.equals(now.fileKey(), old.fileKey())) {
        return false;
      }
    }
    return true;
  }
}
