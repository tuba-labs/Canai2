package org.tubalabs.canai.board.ticket.persistence.prompts;

import java.io.IOException;
import java.nio.file.Path;
import java.util.Optional;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import org.tubalabs.canai.board.ticket.TicketId;
import org.tubalabs.canai.board.ticket.persistence.PublicationFailures;
import org.tubalabs.canai.board.ticket.persistence.files.TicketWrite;
import org.tubalabs.canai.board.ticket.persistence.records.ChildRecords;
import org.tubalabs.canai.board.ticket.persistence.records.TicketRecordStore;
import org.tubalabs.canai.board.ticket.prompts.TicketPromptRequestDbo;
import org.tubalabs.canai.board.ticket.prompts.TicketPromptService;
import org.tubalabs.canai.board.ticket.prompts.TicketPublicationDbo;
import org.tubalabs.canai.board.ticket.prompts.TicketRetryDbo;
import org.tubalabs.canai.integration.ai.prompts.PromptType;

@RequiredArgsConstructor
public final class FilePromptRetries {
  private final TicketRecordStore board;
  private final TicketPromptService prompts;
  private final PublicationFailures publications;
  private final ChildRecords<TicketRetryDbo> records;

  public TicketRetryDbo queue(TicketPromptRequestDbo request) {
    return queue(request, Optional.empty(), Optional.empty());
  }

  public TicketRetryDbo queue(TicketPromptRequestDbo request, Optional<String> guidance,
      Optional<String> instructions) {
    final TicketId ticket = request.ticketId();
    final UUID id = request.id();
    return board.at(ticket, dir -> {
      final Optional<TicketRetryDbo> existing = find(ticket, dir, id);
      if (existing.isPresent()) {
        return existing.orElseThrow();
      }
      try (final TicketWrite write = board.writes().begin(ticket, dir)) {
        final long version = board.stageReadiness(write, dir, true);
        final TicketRetryDbo retry = new TicketRetryDbo(ticket, id, version, request.type(),
            board.now(), Optional.empty(), Optional.empty(), guidance, instructions);
        records.stage(write, retry, Optional.empty());
        write.update();
        return retry;
      }
    });
  }

  public TicketRetryDbo stage(TicketWrite write, TicketId ticket, UUID exchange, long version,
      PromptType operation) throws IOException {
    return stage(write, ticket, exchange, version, operation, Optional.empty());
  }

  public TicketRetryDbo stage(TicketWrite write, TicketId ticket, UUID exchange, long version,
      PromptType operation, Optional<Integer> automaticRetry) throws IOException {
    final TicketRetryDbo retry = new TicketRetryDbo(ticket, exchange, version, operation,
        board.now(), automaticRetry);
    records.stage(write, retry, Optional.empty());
    return retry;
  }

  public Optional<TicketRetryDbo> current(TicketId ticket) {
    return board.readAt(ticket, dir -> prompts.currentInvalidReply(ticket)
        .map(failure -> failure.id()).or(() -> prompts.currentExecutionFailure(ticket)
            .map(failure -> publications.latest(ticket, failure.request().id())))
        .flatMap(exchange -> find(ticket, dir, exchange))
        .filter(retry -> retry.operation() != PromptType.CANCEL)
        .filter(retry -> retry.ticketVersion() == board.metadata(dir).version()));
  }

  public Optional<TicketRetryDbo> find(TicketId ticket, UUID exchange) {
    return board.readAt(ticket, dir -> find(ticket, dir, exchange));
  }

  public long countAfter(TicketId ticket, long version) {
    return board.readAt(ticket, dir -> {
      long count = publications.records().requireAll(dir).stream()
          .flatMap(item -> item.retry().stream())
          .filter(retry -> retry.ticketVersion() > version).count();
      for (final Path path : board.files().entries(dir.resolve(records.document().folder()))) {
        if (board.files().regular(path.resolve(records.document().metadata()))
            && records.read(ticket, path).ticketVersion() > version) {
          count++;
        }
      }
      return count;
    });
  }

  private Optional<TicketRetryDbo> find(TicketId ticket, Path dir, UUID id) {
    final Path path = records.directory(dir, id);
    return board.read(path, () -> board.files().regular(path.resolve(records.document().metadata()))
        ? Optional.of(records.read(ticket, path))
        : publications.records().find(dir, id).flatMap(TicketPublicationDbo::retry));
  }
}
