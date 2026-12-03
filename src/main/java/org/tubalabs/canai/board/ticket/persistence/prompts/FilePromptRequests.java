package org.tubalabs.canai.board.ticket.persistence.prompts;

import java.io.IOException;
import java.nio.file.Path;
import java.util.Comparator;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import org.tubalabs.canai.board.ticket.TicketId;
import org.tubalabs.canai.board.ticket.persistence.files.TicketWrite;
import org.tubalabs.canai.board.ticket.persistence.records.ChildRecords;
import org.tubalabs.canai.board.ticket.persistence.records.TicketRecordStore;
import org.tubalabs.canai.board.ticket.prompts.TicketPromptAttempt;
import org.tubalabs.canai.board.ticket.prompts.TicketPromptExchange;
import org.tubalabs.canai.board.ticket.prompts.TicketPromptRequestDbo;
import org.tubalabs.canai.board.ticket.prompts.TicketPromptService;
import org.tubalabs.canai.integration.ai.EngineChoice;
import org.tubalabs.canai.integration.ai.prompts.PromptType;

@RequiredArgsConstructor
public final class FilePromptRequests implements TicketPromptService {
  private final TicketRecordStore board;
  private final ChildRecords<TicketPromptRequestDbo> records;
  private final FilePromptResponses responses;

  @Override
  public TicketPromptRequestDbo create(TicketId ticket, PromptType type, EngineChoice engine,
      String message, Optional<String> contextRevision) {
    return records.create(ticket, () -> new TicketPromptRequestDbo(ticket, UUID.randomUUID(), type,
        message, engine, board.now(), contextRevision));
  }

  @Override
  public Optional<TicketPromptRequestDbo> find(TicketId ticket, UUID exchange) {
    return records.find(ticket, exchange);
  }

  public void stageInitial(TicketWrite write, TicketId id, List<TicketPromptAttempt> attempts)
      throws IOException {
    for (final TicketPromptAttempt attempt : attempts) {
      records.stage(write, attempt.request().toBuilder().ticketId(id).build(), Optional.empty());
      if (attempt.response().isPresent()) {
        responses.stageInitial(write, attempt.response().orElseThrow().toBuilder()
            .ticketId(id).build());
      }
    }
  }

  @Override
  public List<TicketPromptExchange> history(TicketId ticket) {
    final Comparator<TicketPromptExchange> order = Comparator
        .comparing((TicketPromptExchange item) -> item.request().timestamp().toInstant())
        .thenComparing(item -> item.request().id());
    return board.at(ticket, dir -> {
      final Path folder = dir.resolve(records.document().folder());
      final List<TicketPromptExchange> exchanges = board.rows(folder,
          path -> exchange(ticket, path));
      return exchanges.stream().sorted(order).toList();
    });
  }

  private TicketPromptExchange exchange(TicketId ticket, Path path) throws IOException {
    final TicketPromptExchange.Request request = records.metadata(ticket, path,
        TicketPromptExchange.Request.class);
    return new TicketPromptExchange(request, responses.metadata(ticket, path));
  }
}
