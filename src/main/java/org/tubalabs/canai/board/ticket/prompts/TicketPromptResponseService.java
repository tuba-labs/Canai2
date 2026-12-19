package org.tubalabs.canai.board.ticket.prompts;

import java.util.Optional;
import java.util.UUID;
import org.tubalabs.canai.board.ticket.TicketId;

public interface TicketPromptResponseService {
  /**
   * Appends the one response to an existing request.
   */
  default void record(TicketPromptResponseDbo response) {
    record(response, Optional.empty());
  }

  void record(TicketPromptResponseDbo response,
      Optional<TicketDiagnosticDbo> diagnostic);

  Optional<TicketPromptResponseDbo> find(TicketId ticket, UUID exchange);
}
