package org.tubalabs.canai.board.ticket.persistence;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import java.io.IOException;
import java.nio.file.Path;
import java.nio.file.attribute.BasicFileAttributes;
import java.nio.file.attribute.FileTime;
import java.time.YearMonth;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;
import lombok.RequiredArgsConstructor;
import org.tubalabs.canai.board.BoardSettingsDbo;
import org.tubalabs.canai.board.ticket.TicketId;
import org.tubalabs.canai.board.ticket.TicketMetadata;
import org.tubalabs.canai.board.ticket.TicketType;
import org.tubalabs.canai.board.ticket.persistence.files.IoSupplier;
import org.tubalabs.canai.board.ticket.persistence.files.TicketFiles;
import org.tubalabs.canai.board.ticket.persistence.files.TicketYaml;
import org.tubalabs.canai.integration.ai.EngineChoice;

/**
 * Only board and archive listings reuse headers. Edits always check the version on disk.
 */
@RequiredArgsConstructor
final class TicketHeaders {
  private final TicketFiles files;
  private final TicketLocations locations;
  private final TicketProblems problems;
  private final IoSupplier<BoardSettingsDbo> defaults;
  private final Map<TicketId, Cached> cache = new ConcurrentHashMap<>();

  TicketMetadata read(Path directory) {
    return read(files, directory);
  }

  TicketMetadata read(TicketFiles source, Path directory) {
    return problems.read(directory.resolve("ticket.yml"), () -> {
      source.requireFile(directory.resolve("description.md"));
      return load(source, directory).metadata();
    });
  }

  TicketMetadata forListing(Path directory) {
    final Path yaml = directory.resolve("ticket.yml");
    return problems.read(yaml, () -> {
      files.requireFile(directory.resolve("description.md"));
      final BasicFileAttributes attrs = files.fileAttributes(yaml);
      final Stamp stamp = new Stamp(directory, attrs.lastModifiedTime(), attrs.size(),
          attrs.fileKey());
      final TicketId id = TicketFiles.ticketId(directory);
      final Cached cached = cache.get(id);
      if (cached != null && cached.stamp().equals(stamp)) {
        return cached.metadata();
      }
      final Header header = load(files, directory);
      if (!header.usesDefaults()) {
        cache.put(id, new Cached(stamp, header.metadata()));
      }
      return header.metadata();
    });
  }

  private Header load(TicketFiles files, Path directory) throws IOException {
    final ObjectNode fields = TicketYaml.read(files, directory.resolve("ticket.yml"),
        ObjectNode.class);
    if (!fields.has("aiTests")) {
      fields.put("aiTests", false);
    }
    final String design = "suggestedDesignEngine";
    final String implementation = "suggestedImplementationEngine";
    final boolean missingDesign = needsDefault(fields.get(design));
    final boolean missingImplementation = needsDefault(fields.get(implementation));
    if (missingDesign || missingImplementation) {
      final BoardSettingsDbo settings = defaults.get();
      if (missingDesign) {
        supplyEngine(fields, design, settings.suggestedDesignEngine());
      }
      if (missingImplementation) {
        supplyEngine(fields, implementation, settings.suggestedImplementationEngine());
      }
    }
    if (!fields.has("skipDesign")) {
      fields.put("skipDesign", false);
    }
    final TicketMetadata data = TicketYaml.bind(fields, TicketMetadata.class);
    // Older completed maintenance records stay readable in the original board archive.
    if (!directory.equals(location(data)) && !(data.maintenance().isPresent()
        && data.completed().map(date -> locations.archive(data.id(), YearMonth.from(date), false))
            .filter(directory::equals).isPresent())) {
      throw new IOException("Ticket ID or completion date differs from its directory.");
    }
    return new Header(data, missingDesign || missingImplementation);
  }

  private static boolean needsDefault(JsonNode value) {
    return value == null || value.isNull()
        || (value.isObject() && !value.hasNonNull("harness"));
  }

  private static void supplyEngine(ObjectNode fields, String name, Optional<EngineChoice> value)
      throws IOException {
    final EngineChoice fallback = value.filter(engine -> engine.harness() != null)
        .orElseThrow(() -> new IOException("Configure a default for " + name + "."));
    if (fields.get(name) instanceof ObjectNode engine) {
      engine.put("harness", fallback.harness());
    } else {
      fields.set(name, TicketYaml.fields(fallback));
    }
  }

  Path location(TicketMetadata ticket) {
    if (ticket.type() == TicketType.YOLO) {
      return files.privateTickets().resolve(ticket.id().value());
    }
    return ticket.completed()
        .map(date -> locations.archive(ticket.id(), YearMonth.from(date),
            ticket.maintenance().isPresent()))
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

  private record Header(TicketMetadata metadata, boolean usesDefaults) {
  }
}
