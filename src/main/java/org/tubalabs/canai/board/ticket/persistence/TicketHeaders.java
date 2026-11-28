package org.tubalabs.canai.board.ticket.persistence;

import java.io.IOException;
import java.nio.file.Path;
import java.nio.file.attribute.BasicFileAttributes;
import java.nio.file.attribute.FileTime;
import java.time.YearMonth;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import lombok.RequiredArgsConstructor;
import org.tubalabs.canai.board.ticket.TicketId;
import org.tubalabs.canai.board.ticket.TicketMetadata;
import org.tubalabs.canai.board.ticket.persistence.files.TicketFiles;
import org.tubalabs.canai.board.ticket.persistence.files.TicketYaml;

/**
 * Only board and archive listings reuse headers. Edits always check the version on disk.
 */
@RequiredArgsConstructor
final class TicketHeaders {
  private final TicketFiles files;
  private final TicketLocations locations;
  private final TicketProblems problems;
  private final Map<TicketId, Cached> cache = new ConcurrentHashMap<>();

  TicketMetadata read(Path directory) {
    return problems.read(directory.resolve("ticket.yml"), () -> {
      files.requireFile(directory.resolve("description.md"));
      return load(directory);
    });
  }

  TicketMetadata forListing(Path directory) {
    final Path yaml = directory.resolve("ticket.yml");
    return problems.read(yaml, () -> {
      files.requireFile(directory.resolve("description.md"));
      final BasicFileAttributes attrs = files.fileAttributes(yaml);
      final Stamp stamp = new Stamp(directory, attrs.lastModifiedTime(), attrs.size(),
          attrs.fileKey());
      final TicketId id = ChildRecords.ticketId(directory);
      final Cached cached = cache.get(id);
      if (cached != null && cached.stamp().equals(stamp)) {
        return cached.metadata();
      }
      final TicketMetadata metadata = load(directory);
      cache.put(id, new Cached(stamp, metadata));
      return metadata;
    });
  }

  private TicketMetadata load(Path directory) throws IOException {
    final TicketMetadata data = TicketYaml.read(files, directory.resolve("ticket.yml"),
        TicketMetadata.class);
    if (!directory.equals(location(data))) {
      throw new IOException("Ticket ID or completion date differs from its directory.");
    }
    return data;
  }

  Path location(TicketMetadata ticket) {
    return ticket.completed()
        .map(date -> locations.archive(ticket.id(), YearMonth.from(date)))
        .orElseGet(() -> locations.active(ticket.id()));
  }

  void invalidate(TicketId id) {
    cache.remove(id);
  }

  void clear() {
    cache.clear();
  }

  private record Stamp(Path directory, FileTime modified, long size, Object key) {
  }

  private record Cached(Stamp stamp, TicketMetadata metadata) {
  }
}
