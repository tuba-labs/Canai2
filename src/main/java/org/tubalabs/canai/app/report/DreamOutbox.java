package org.tubalabs.canai.app.report;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import org.tubalabs.canai.board.ticket.persistence.files.TicketFiles;
import org.tubalabs.canai.board.ticket.persistence.files.TicketYaml;
import org.tubalabs.canai.tools.RepositoryFiles;

/** Retain acknowledged IDs across rebuilds and switches between publishing targets. */
final class DreamOutbox {
  private final RepositoryFiles files;
  private final Path pending;
  private final Path sent;

  DreamOutbox(Path root) throws IOException {
    files = new RepositoryFiles(root.getParent());
    pending = root.resolve("dream-announcements");
    sent = pending.resolve("sent");
  }

  void record(DreamPublished event) throws IOException {
    final Path file = pending.resolve(event.finding().id() + ".yml");
    if (!files.regular(file) && !files.regular(sent.resolve(file.getFileName()))) {
      files.writeText(file, new String(TicketYaml.bytes(event), StandardCharsets.UTF_8));
    }
  }

  void drain(String board, ReportOutbox.DreamSink sink) throws IOException {
    for (final Path file : files.entries(pending)) {
      if (!file.getFileName().toString().endsWith(".yml")) {
        continue;
      }
      final DreamPublished event = TicketYaml.read(files, file, DreamPublished.class);
      if (!board.equals(event.board()) || event.finding().publicSummary().isEmpty()
          || !file.equals(pending.resolve(event.finding().id() + ".yml"))) {
        throw new IOException("Unexpected Dreaming announcement.");
      }
      sink.accept(event);
      files.createDirectories(sent);
      TicketFiles.move(file, sent.resolve(file.getFileName()));
    }
  }
}
