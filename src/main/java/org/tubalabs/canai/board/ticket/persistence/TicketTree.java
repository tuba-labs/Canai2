package org.tubalabs.canai.board.ticket.persistence;

import java.io.IOException;
import java.nio.file.Path;
import java.nio.file.attribute.BasicFileAttributes;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import org.tubalabs.canai.board.ticket.persistence.files.TicketFiles;

record TicketTree(Map<Path, BasicFileAttributes> files, Map<Path, List<Path>> directories) {
  static TicketTree scan(TicketFiles source, Path root, Path attempts, Path images)
      throws IOException {
    final Map<Path, BasicFileAttributes> files = new HashMap<>();
    final Map<Path, List<Path>> children = new HashMap<>();
    final List<Path> pending = new ArrayList<>();
    pending.add(root);
    while (!pending.isEmpty()) {
      final Path directory = pending.removeLast();
      final List<Path> entries = source.entries(directory).stream()
          .filter(entry -> !entry.equals(attempts) && !entry.equals(images)).toList();
      children.put(directory, entries);
      for (final Path path : entries) {
        if (source.directory(path)) {
          pending.add(path);
        } else {
          files.put(path, source.fileAttributes(path));
        }
      }
    }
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
