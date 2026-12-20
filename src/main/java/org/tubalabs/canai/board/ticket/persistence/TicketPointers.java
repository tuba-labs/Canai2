package org.tubalabs.canai.board.ticket.persistence;

import java.io.IOException;
import java.nio.file.Path;
import java.util.HashSet;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import org.tubalabs.canai.board.ticket.persistence.files.TicketFiles;
import org.tubalabs.canai.board.ticket.persistence.files.TicketYaml;

record TicketPointers(Optional<ActiveReleaseDbo> release, Set<UUID> batches) {
  static final TicketPointers EMPTY = new TicketPointers(Optional.empty(), Set.of());

  static TicketPointers load(TicketFiles files) throws IOException {
    final Path pointer = files.root().resolve("active-release.yml");
    final Optional<ActiveReleaseDbo> release = files.regular(pointer)
        ? Optional.of(TicketYaml.read(files, pointer, ActiveReleaseDbo.class)) : Optional.empty();
    final Set<UUID> batches = new HashSet<>();
    for (final Path file : files.entries(files.root().resolve("promotion-batches"))) {
      final String name = file.getFileName().toString();
      if (name.endsWith(".txt")) {
        final UUID batch = UUID.fromString(files.text(file).strip());
        if (!name.equals(batch + ".txt")) {
          throw new IOException("Invalid promotion receipt " + file);
        }
        batches.add(batch);
      }
    }
    return new TicketPointers(release, Set.copyOf(batches));
  }
}
