package org.tubalabs.canai.board.ticket.persistence.files;

import static java.nio.file.StandardOpenOption.CREATE_NEW;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.stream.Stream;
import org.tubalabs.canai.tools.RepositoryFiles;

/** Preserve the observed records as a single import, without inferring earlier mutations. */
record LegacyTicket(Path original, Path stage) {
  void convert() throws IOException {
    final RepositoryFiles source = new RepositoryFiles(original);
    final Map<String, String> text = new TreeMap<>();
    final Map<String, String> binaries = new TreeMap<>();
    try (final Stream<Path> paths = Files.walk(original)) {
      for (final Path file : paths.toList()) {
        if (Files.isDirectory(file, java.nio.file.LinkOption.NOFOLLOW_LINKS)) {
          source.requireDirectory(file);
          continue;
        }
        source.requireFile(file);
        final String key = original.relativize(file).toString().replace('\\', '/');
        if (TicketEvent.binary(key)) {
          binaries.put(key, key);
          final Path copy = stage.resolve(key);
          Files.createDirectories(copy.getParent());
          Files.copy(file, copy);
        } else if (!key.equals(".gitattributes")) {
          text.put(key, source.text(file));
        }
      }
    }
    final String id = original.getFileName().toString();
    final TicketEvent event = new TicketEvent(1, 1, id, "import", text, List.of(), binaries);
    event.stage(stage.resolve(TicketEvent.NAME));
    Files.writeString(stage.resolve(".gitattributes"), TicketEvent.ATTRIBUTES, CREATE_NEW);
    final TicketFiles files = new TicketFiles(stage.getParent());
    final TicketProjection replay = files.events.load(stage);
    if (!text.equals(replay.state().text()) || !binaries.equals(replay.state().binaries())) {
      throw new IOException("Import replay differs from " + original);
    }
    for (final String name : binaries.keySet()) {
      if (Files.mismatch(original.resolve(name), replay.binary(stage.resolve(name))) != -1) {
        throw new IOException("Payload changed during import of " + original);
      }
    }
    new ImportValidation(files.snapshot(stage, false), replay).verify(original);
  }
}
