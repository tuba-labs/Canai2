package org.tubalabs.canai.board.ticket.persistence.prompts;

import java.io.IOException;
import java.nio.file.Path;
import java.util.Optional;
import java.util.UUID;
import org.tubalabs.canai.board.ticket.TicketChild;
import org.tubalabs.canai.board.ticket.TicketId;
import org.tubalabs.canai.board.ticket.TicketMetadata;
import org.tubalabs.canai.board.ticket.TicketWorkflowChange;
import org.tubalabs.canai.board.ticket.history.TicketTimeDbo.Phase;
import org.tubalabs.canai.board.ticket.persistence.files.TicketWrite;
import org.tubalabs.canai.board.ticket.persistence.records.ChildRecords;
import org.tubalabs.canai.board.ticket.prompts.TicketDiagnosticDbo;

/** Optional write-once evidence, journaled with the failure under the owning ticket lock. */
public record FilePromptDiagnostics(ChildRecords<TicketDiagnosticDbo> records) {
  Optional<TicketDiagnosticDbo> find(TicketId ticket, UUID exchange) {
    return records.board().readAt(ticket, dir -> {
      final Path path = records.directory(dir, exchange);
      return records.board().read(path, () -> records.board().files().regular(
          path.resolve(records.document().metadata()))
          ? Optional.of(records.read(ticket, path)) : Optional.empty());
    });
  }

  public <T extends TicketChild> T update(Path dir, ChildRecords<T> children, T value,
      Optional<T> previous, UUID exchange, Optional<TicketDiagnosticDbo> diagnostic,
      boolean blocked)
      throws IOException {
    return update(dir, children, value, previous, exchange, diagnostic, blocked, Optional.empty());
  }

  @FunctionalInterface
  interface Evidence {
    void stage(TicketWrite write) throws IOException;
  }

  <T extends TicketChild> T update(Path dir, ChildRecords<T> children, T value,
      Optional<T> previous, UUID exchange, Optional<TicketDiagnosticDbo> diagnostic,
      boolean blocked, Optional<Evidence> evidence) throws IOException {
    if (diagnostic.isEmpty() && !blocked && evidence.isEmpty()) {
      return children.update(dir, value, previous);
    }
    final Optional<TicketDiagnosticDbo> existing = find(value.ticketId(), exchange);
    if (existing.isPresent() && diagnostic.isPresent() && !existing.equals(diagnostic)) {
      throw new IllegalStateException("This exchange already has a diagnostic.");
    }
    try (final TicketWrite write = records.board().writes().begin(value.ticketId(), dir)) {
      children.stage(write, value, previous);
      if (evidence.isPresent()) {
        evidence.orElseThrow().stage(write);
      }
      if (blocked) {
        final TicketMetadata ticket = records.board().metadata(dir);
        records.board().timeLog().stage(write, ticket.id(), ticket.version(), records.board().now(),
            Phase.PAUSED);
      }
      if (existing.isEmpty() && diagnostic.isPresent()) {
        stage(write, value.ticketId(), exchange, diagnostic.orElseThrow());
      }
      write.update();
    }
    if (blocked) {
      records.board().workflowChanged(
          new TicketWorkflowChange.Failure(value.ticketId(), exchange));
    }
    return value;
  }

  void stage(TicketWrite write, TicketId ticket, UUID exchange, TicketDiagnosticDbo diagnostic)
      throws IOException {
    if (!ticket.equals(diagnostic.ticketId()) || !exchange.equals(diagnostic.id())) {
      throw new IllegalArgumentException("The diagnostic belongs to another exchange.");
    }
    records.stage(write, diagnostic, Optional.empty());
  }
}
