package org.tubalabs.canai.board.ticket.prompts;

import java.util.Optional;
import java.util.UUID;
import org.tubalabs.canai.board.ticket.TicketId;

public interface TicketPromptResponseService {
  /**
   * Appends the one response to an existing request.
   */
  void record(TicketPromptResponseDbo response);

  Optional<TicketPromptResponseDbo> find(TicketId ticket, UUID exchange);
}
