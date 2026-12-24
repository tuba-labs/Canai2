package org.tubalabs.canai.board.ticket.persistence.files;

import static java.nio.charset.StandardCharsets.UTF_8;

import java.io.IOException;
import java.nio.file.NoSuchFileException;
import java.nio.file.Path;
import java.nio.file.attribute.BasicFileAttributes;
import java.nio.file.attribute.FileTime;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeSet;
import org.tubalabs.canai.tools.RepositoryFiles;

/** Logical directory index for the typed record codecs. Only payloads have physical paths. */
record TicketProjection(Path root, TicketState state, BasicFileAttributes stamp,
                        Map<Path, List<Path>> directories) {
  TicketProjection(Path root, TicketState state, BasicFileAttributes stamp) {
    this(root, state, stamp, index(root, state));
  }

  private static Map<Path, List<Path>> index(Path root, TicketState state) {
    final Map<Path, List<Path>> children = new HashMap<>();
    state.keys().forEach(key -> {
      Path path = root.resolve(key);
      while (!path.equals(root)) {
        final Path parent = path.getParent();
        final boolean known = children.containsKey(parent);
        children.computeIfAbsent(parent, ignored -> new ArrayList<>()).add(path);
        if (known) {
          break;
        }
        path = parent;
      }
    });
    children.replaceAll((dir, entries) -> List.copyOf(new TreeSet<>(entries)));
    return Map.copyOf(children);
  }

  String key(Path path) {
    return root.relativize(path).toString().replace('\\', '/');
  }

  boolean regular(Path file) {
    final String name = key(file);
    return state.text().containsKey(name) || state.binaries().containsKey(name);
  }

  Path binary(Path path) throws IOException {
    final String ref = state.binaries().get(key(path));
    if (ref == null) {
      throw new NoSuchFileException(path.toString());
    }
    return root.resolve(ref);
  }

  BasicFileAttributes attributes(Path file, RepositoryFiles disk) throws IOException {
    final String text = state.text().get(key(file));
    return text == null ? disk.fileAttributes(binary(file))
        : new TextAttributes(text.getBytes(UTF_8).length, stamp, state.revision(key(file)));
  }

  private record TextAttributes(long size, BasicFileAttributes stamp, Object fileKey)
      implements BasicFileAttributes {
    public FileTime lastModifiedTime() {
      return stamp.lastModifiedTime();
    }

    public FileTime lastAccessTime() {
      return stamp.lastAccessTime();
    }

    public FileTime creationTime() {
      return stamp.creationTime();
    }

    public boolean isRegularFile() {
      return true;
    }

    public boolean isDirectory() {
      return false;
    }

    public boolean isSymbolicLink() {
      return false;
    }

    public boolean isOther() {
      return false;
    }
  }
}
