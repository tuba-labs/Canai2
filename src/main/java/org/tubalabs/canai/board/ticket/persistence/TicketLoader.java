package org.tubalabs.canai.board.ticket.persistence;

import com.fasterxml.jackson.databind.node.ObjectNode;
import java.io.IOException;
import java.nio.file.Path;
import java.util.HashMap;
import java.util.Map;
import java.util.UUID;
import org.tubalabs.canai.board.ticket.TicketMetadata;
import org.tubalabs.canai.board.ticket.persistence.files.TicketActivityDbo;
import org.tubalabs.canai.board.ticket.persistence.files.TicketActivityFile;
import org.tubalabs.canai.board.ticket.persistence.files.TicketFiles;
import org.tubalabs.canai.board.ticket.persistence.files.TicketYaml;
import org.tubalabs.canai.board.ticket.persistence.records.TicketDocument;
import org.tubalabs.canai.board.ticket.persistence.records.TicketDocuments;

/** Parse only declared records. Even an upload named request.txt must remain opaque. */
final class TicketLoader {
  private final TicketBoard board;
  private final Map<String, Map<String, TicketDocument<?>>> documents = new HashMap<>();
  private final String interviews;
  private final String attempts;
  private final String images;

  TicketLoader(TicketBoard board, TicketDocuments formats) {
    this.board = board;
    interviews = formats.interviewRounds().folder();
    attempts = formats.subtaskAttempts().folder();
    images = formats.subtaskImages().folder();
    for (final TicketDocument<?> document : formats.children()) {
      documents.computeIfAbsent(document.folder(), key -> new HashMap<>())
          .put(document.metadata(), document);
    }
  }

  CachedTicket load(Path directory, CachedTicket previous, boolean reload) throws IOException {
    final TicketFiles files = board.files();
    files.requireDirectory(directory);
    final TicketFiles scanned = files.snapshot(directory, reload);
    final TicketTree tree = TicketTree.scan(scanned, directory, directory.resolve(attempts),
        directory.resolve(images));
    if (previous != null && tree.unchanged(previous.tree())) {
      return previous;
    }
    final TicketMetadata header = board.headers.read(scanned, directory);
    final Map<Path, Object> records = new HashMap<>();
    for (final Path file : tree.files().keySet()) {
      if (previous != null && previous.records().containsKey(file)
          && previous.tree().files().get(file).fileKey() == tree.files().get(file).fileKey()) {
        records.put(file, previous.records().get(file));
      } else {
        read(scanned, directory, file, records, header.completed().isPresent());
      }
    }
    return new CachedTicket(directory, UUID.randomUUID(), header, tree, Map.copyOf(records));
  }

  private void read(TicketFiles files, Path root, Path file, Map<Path, Object> records,
      boolean archived) throws IOException {
    final String name = file.getFileName().toString();
    final Path parent = file.getParent();
    if (parent.equals(root)) {
      if (name.equals("description.md") || name.equals("design.md")) {
        records.put(file, files.text(file));
      } else if (name.equals(TicketActivityFile.NAME)) {
        records.put(file, TicketYaml.read(files, file, TicketActivityDbo.class));
      }
      return;
    }
    final String folder = parent.getParent().getFileName().toString();
    if (folder.equals(interviews)) {
      if (name.equals("metadata.yml")) {
        records.put(file, TicketYaml.read(files, file, ObjectNode.class));
      } else if (name.equals("question.md") || name.equals("answer.md")) {
        records.put(file, files.text(file));
      }
      return;
    }
    final TicketDocument<?> document = documents.getOrDefault(folder, Map.of()).get(name);
    if (document != null) {
      final Object record = document.read(files, parent);
      records.put(file, archived ? CachedPrompt.archive(record) : record);
    }
  }
}
