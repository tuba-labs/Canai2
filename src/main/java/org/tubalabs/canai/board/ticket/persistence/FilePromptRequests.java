package org.tubalabs.canai.board.ticket.persistence;

import java.io.IOException;
import java.nio.file.Path;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import org.tubalabs.canai.board.ticket.TicketFields;
import org.tubalabs.canai.board.ticket.TicketId;
import org.tubalabs.canai.board.ticket.prompts.TicketPromptExchange;
import org.tubalabs.canai.board.ticket.prompts.TicketPromptRequestDbo;
import org.tubalabs.canai.board.ticket.prompts.TicketPromptService;
import org.tubalabs.canai.integration.ai.EngineChoice;
import org.tubalabs.canai.integration.ai.prompts.PromptType;

final class FilePromptRequests implements TicketPromptService {
  private static final TicketDocument<TicketPromptRequestDbo> REQUEST = new TicketDocument<>(
      TicketPromptRequestDbo.class, "request.yml", Map.of("message", "request.txt"));
  private final TicketBoard board;
  private final ChildRecords<TicketPromptRequestDbo> records;

  FilePromptRequests(TicketBoard board) {
    this.board = board;
    records = new ChildRecords<>(board, "prompts", REQUEST);
  }

  @Override
  public TicketPromptRequestDbo create(TicketId ticket, PromptType type, EngineChoice engine,
      String message, Optional<String> contextRevision) {
    return board.at(ticket, dir -> records.create(dir, new TicketPromptRequestDbo(ticket,
        UUID.randomUUID(), type, message, engine, board.now(), contextRevision)));
  }

  @Override
  public Optional<TicketPromptRequestDbo> find(TicketId ticket, UUID exchange) {
    return board.at(ticket, dir -> records.find(dir, exchange));
  }

  @Override
  public List<TicketPromptExchange> history(TicketId ticket) {
    final Comparator<TicketPromptExchange> order = Comparator
        .comparing((TicketPromptExchange item) -> item.request().timestamp().toInstant())
        .thenComparing(item -> item.request().id());
    return board.at(ticket, dir -> board.rows(dir.resolve("prompts"), path -> exchange(ticket, path))
        .stream().sorted(order).toList());
  }

  private TicketPromptExchange exchange(TicketId ticket, Path path) throws IOException {
    final UUID id = TicketFields.uuid(path.getFileName().toString());
    return new TicketPromptExchange(metadata(board, path, ticket, id),
        FilePromptResponses.metadata(board, path, ticket, id));
  }

  static TicketPromptExchange.Request metadata(TicketBoard board, Path path, TicketId ticket,
      UUID id) throws IOException {
    final TicketPromptExchange.Request data = REQUEST.metadata(board.files, path,
        TicketPromptExchange.Request.class);
    if (!id.equals(data.id()) || !ticket.equals(data.ticketId())) {
      throw new IOException("Request identity differs from its directory.");
    }
    return data;
  }
}
