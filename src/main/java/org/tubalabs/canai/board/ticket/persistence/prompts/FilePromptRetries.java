package org.tubalabs.canai.board.ticket.persistence.prompts;

import java.nio.file.Path;
import java.util.Optional;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import org.tubalabs.canai.board.ticket.TicketId;
import org.tubalabs.canai.board.ticket.persistence.files.TicketWrite;
import org.tubalabs.canai.board.ticket.persistence.records.ChildRecords;
import org.tubalabs.canai.board.ticket.persistence.records.TicketRecordStore;
import org.tubalabs.canai.board.ticket.prompts.TicketPromptRequestDbo;
import org.tubalabs.canai.board.ticket.prompts.TicketPromptService;
import org.tubalabs.canai.board.ticket.prompts.TicketRetryDbo;

@RequiredArgsConstructor
public final class FilePromptRetries {
  private final TicketRecordStore board;
  private final TicketPromptService prompts;
  private final ChildRecords<TicketRetryDbo> records;

  public TicketRetryDbo queue(TicketPromptRequestDbo request) {
    final TicketId ticket = request.ticketId();
    final UUID id = request.id();
    return board.at(ticket, dir -> {
      final Optional<TicketRetryDbo> existing = find(ticket, dir, id);
      if (existing.isPresent()) {
        return existing.orElseThrow();
      }
      try (final TicketWrite write = board.writes().begin(ticket, dir)) {
        final long version = board.stageReadiness(write, dir, true);
        final TicketRetryDbo retry =
            new TicketRetryDbo(ticket, id, version, request.type(), board.now());
        records.stage(write, retry, Optional.empty());
        write.update();
        return retry;
      }
    });
  }

  public Optional<TicketRetryDbo> current(TicketId ticket) {
    return board.at(ticket, dir -> prompts.currentInvalidReply(ticket)
        .map(failure -> failure.id()).or(() -> prompts.currentExecutionFailure(ticket)
            .map(failure -> failure.request().id()))
        .flatMap(exchange -> find(ticket, dir, exchange))
        .filter(retry -> retry.ticketVersion() == board.metadata(dir).version()));
  }

  private Optional<TicketRetryDbo> find(TicketId ticket, Path dir, UUID id) {
    final Path path = records.directory(dir, id);
    return board.read(path, () -> board.files().regular(path.resolve(records.document().metadata()))
        ? Optional.of(records.read(ticket, path)) : Optional.empty());
  }
}
