package org.tubalabs.canai.app.board.data;

import static java.nio.file.LinkOption.NOFOLLOW_LINKS;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.stream.Stream;
import org.springframework.util.FileSystemUtils;
import org.tubalabs.canai.board.ticket.TicketId;
import org.tubalabs.canai.tools.CanaiDirectory;

/** Import before opening a store. Originals and the completion receipt stay outside board Git. */
record BoardDataImport(Path source, Path data) {
  void knowledge() throws IOException {
    final Path receipt = data.resolveSibling(".knowledge-migrated");
    if (Files.isRegularFile(receipt, NOFOLLOW_LINKS)) {
      return;
    }
    final Path to = root(data);
    copy(root(source).resolve("memories"), to.resolve("memories"));
    for (final String collection : List.of("memory-suggestions", "knowledge")) {
      copy(root(source.getParent()).resolve(collection), to.resolve(collection));
    }
    Files.createFile(receipt);
  }

  void tickets() throws IOException {
    final Path receipt = data.resolveSibling(".tickets-migrated");
    if (Files.isRegularFile(receipt, NOFOLLOW_LINKS)) {
      return;
    }
    final Path from = root(source);
    final Path to = root(data);
    for (final Path path : List.of(from, to)) {
      for (final String privateFolder : List.of(".ticket-work", ".ticket-leases")) {
        for (final Path entry : children(path.resolve(privateFolder))) {
          if (!entry.getFileName().toString().startsWith(".")) {
            throw new IOException("Finish or recover ticket work before importing " + entry);
          }
        }
      }
    }
    final Map<TicketId, Path> existing = inventory(to);
    final Map<TicketId, Path> legacy = inventory(from);
    for (final Map.Entry<TicketId, Path> entry : legacy.entrySet()) {
      final Path path = entry.getValue();
      if (!path.equals(existing.getOrDefault(entry.getKey(), path))) {
        throw new IOException("Conflicting active and archived locations for " + entry.getKey());
      }
      copy(from.resolve(path), to.resolve(path));
    }
    copy(from.resolve("active-release.yml"), to.resolve("active-release.yml"));
    Files.createFile(receipt);
  }

  private static Map<TicketId, Path> inventory(Path root) throws IOException {
    final Map<TicketId, Path> locations = new HashMap<>();
    collect(root, root.resolve("tickets"), locations);
    for (final Path month : children(root.resolve("tickets_done"))) {
      if (!month.getFileName().toString().matches("[0-9]{4}-(0[1-9]|1[0-2])")) {
        throw new IOException("Check archive month at " + month);
      }
      collect(root, month, locations);
    }
    return locations;
  }

  private static void collect(Path root, Path parent, Map<TicketId, Path> locations)
      throws IOException {
    for (final Path ticket : children(parent)) {
      try {
        final TicketId id = new TicketId(ticket.getFileName().toString());
        if (!Files.isDirectory(ticket, NOFOLLOW_LINKS)
            || locations.putIfAbsent(id, root.relativize(ticket)) != null) {
          throw new IOException("Duplicate or invalid ticket location " + ticket);
        }
      } catch (final IllegalArgumentException e) {
        throw new IOException("Check ticket path " + ticket, e);
      }
    }
  }

  private static List<Path> children(Path directory) throws IOException {
    if (Files.notExists(directory, NOFOLLOW_LINKS)) {
      return List.of();
    }
    if (!Files.isDirectory(directory, NOFOLLOW_LINKS)) {
      throw new IOException("Unsafe board directory " + directory);
    }
    try (final Stream<Path> entries = Files.list(directory)) {
      return entries.toList();
    }
  }

  static Path root(Path checkout) throws IOException {
    final Path path = checkout.resolve(CanaiDirectory.NAME);
    if (Files.isSymbolicLink(path)) {
      throw new IOException("Unsafe board data root " + path);
    }
    return path;
  }

  static void copy(Path from, Path to) throws IOException {
    if (Files.notExists(from, NOFOLLOW_LINKS)) {
      return;
    }
    if (Files.exists(to, NOFOLLOW_LINKS)) {
      verify(from, to);
      return;
    }
    Files.createDirectories(to.getParent());
    Path root = to.getParent();
    while (!root.getFileName().toString().equals(CanaiDirectory.NAME)) {
      root = root.getParent();
    }
    final Path stage = Files.createTempDirectory(root.getParent().getParent(), ".import-");
    try {
      final Path staged = stage.resolve("data");
      for (final Path path : tree(from)) {
        final Path item = staged.resolve(from.relativize(path));
        Files.copy(path, item, StandardCopyOption.COPY_ATTRIBUTES, NOFOLLOW_LINKS);
      }
      verify(from, staged);
      Files.move(staged, to);
    } finally {
      FileSystemUtils.deleteRecursively(stage);
    }
  }

  private static List<Path> tree(Path root) throws IOException {
    try (final Stream<Path> walk = Files.walk(root)) {
      final List<Path> paths = walk.sorted().toList();
      for (final Path path : paths) {
        if (!Files.isRegularFile(path, NOFOLLOW_LINKS) && !Files.isDirectory(path, NOFOLLOW_LINKS)) {
          throw new IOException("Cannot migrate a link or special file at " + path);
        }
      }
      return paths;
    }
  }

  private static void verify(Path from, Path to) throws IOException {
    final List<Path> paths = tree(from);
    if (paths.size() != tree(to).size()) {
      throw new IOException("Conflicting board data. Compare " + from + " and " + to);
    }
    for (final Path path : paths) {
      final Path copy = to.resolve(from.relativize(path));
      if (Files.isDirectory(path, NOFOLLOW_LINKS) ? !Files.isDirectory(copy, NOFOLLOW_LINKS)
          : !Files.isRegularFile(copy, NOFOLLOW_LINKS) || Files.mismatch(path, copy) != -1) {
        throw new IOException("Conflicting board data. Compare " + path + " and " + copy);
      }
    }
  }
}
