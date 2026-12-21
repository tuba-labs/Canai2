package org.tubalabs.canai.app.usage;

import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.tubalabs.canai.board.ticket.TicketId;
import org.tubalabs.canai.board.ticket.prompts.TicketPromptRequestDbo;
import org.tubalabs.canai.integration.ai.EngineChoice;

/** Only measurement dimensions cross into local usage history. */
public record Attempt(String board, UUID id, long start, EngineChoice engine, String work,
                      Optional<TicketId> ticket, List<String> categories) {
  public static Attempt ticket(String board, TicketPromptRequestDbo request) {
    return new Attempt(board, request.id(), request.timestamp().toInstant().toEpochMilli(),
        request.requestedEngine(), request.type().name(), Optional.of(request.ticketId()),
        List.of());
  }

  public static Attempt interactive(String board, UUID id, EngineChoice engine, String work,
      List<String> categories) {
    return new Attempt(board, id, System.currentTimeMillis(), engine, work, Optional.empty(),
        categories);
  }
}
