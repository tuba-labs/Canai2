package org.tubalabs.canai.board.ticket.persistence;

import java.io.IOException;
import java.nio.file.Path;
import java.util.Map;
import java.util.NoSuchElementException;
import java.util.Optional;
import java.util.UUID;
import org.tubalabs.canai.board.ticket.TicketId;
import org.tubalabs.canai.board.ticket.prompts.TicketPromptExchange;
import org.tubalabs.canai.board.ticket.prompts.TicketPromptResponseDbo;
import org.tubalabs.canai.board.ticket.prompts.TicketPromptResponseService;

final class FilePromptResponses implements TicketPromptResponseService {
  private static final TicketDocument<TicketPromptResponseDbo> RESPONSE = new TicketDocument<>(
      TicketPromptResponseDbo.class, "response.yml", Map.of("message", "response.txt"));
  private final TicketBoard board;
  private final ChildRecords<TicketPromptResponseDbo> records;

  FilePromptResponses(TicketBoard board) {
    this.board = board;
    records = new ChildRecords<>(board, "prompts", RESPONSE);
  }

  @Override
  public void record(TicketPromptResponseDbo response) {
    board.at(response.ticketId(), dir -> {
      final Path path = records.directory(dir, response.id());
      if (!board.files.directory(path)) {
        throw new NoSuchElementException("Unknown prompt exchange " + response.id());
      }
      board.problems.read(path, () -> FilePromptRequests.metadata(board, path, response.ticketId(),
          response.id()));
      if (board.problems.read(path, () -> present(board, path))) {
        throw new IllegalStateException("This exchange already has a response.");
      }
      return records.update(dir, response, Optional.empty());
    });
  }

  @Override
  public Optional<TicketPromptResponseDbo> find(TicketId ticket, UUID exchange) {
    return board.at(ticket, dir -> {
      final Path path = records.directory(dir, exchange);
      return board.problems.read(path, () -> {
        if (!board.files.directory(path)) {
          return Optional.empty();
        }
        FilePromptRequests.metadata(board, path, ticket, exchange);
        return present(board, path) ? records.find(dir, exchange) : Optional.empty();
      });
    });
  }

  static Optional<TicketPromptExchange.Response> metadata(TicketBoard board, Path path,
      TicketId ticket, UUID id) throws IOException {
    if (!present(board, path)) {
      return Optional.empty();
    }
    final TicketPromptExchange.Response data = RESPONSE.metadata(board.files, path,
        TicketPromptExchange.Response.class);
    if (!id.equals(data.id()) || !ticket.equals(data.ticketId())) {
      throw new IOException("Response identity differs from its directory.");
    }
    return Optional.of(data);
  }

  private static boolean present(TicketBoard board, Path path) throws IOException {
    final boolean metadata = board.files.regular(path.resolve("response.yml"));
    if (metadata != board.files.regular(path.resolve("response.txt"))) {
      throw new IOException("Incomplete prompt response.");
    }
    return metadata;
  }
}
