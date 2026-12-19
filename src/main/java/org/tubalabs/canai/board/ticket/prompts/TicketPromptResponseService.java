package org.tubalabs.canai.board.ticket.prompts;

import java.util.Optional;
import java.util.UUID;
import org.tubalabs.canai.board.ticket.TicketId;
import org.tubalabs.canai.integration.ai.EngineChoice;
import org.tubalabs.canai.integration.ai.TokenUsage;

public interface TicketPromptResponseService {
  /** Capture the rate when a rewrite finishes, even before its ticket is registered. */
  TicketPromptResponseDbo priced(EngineChoice requested, TicketPromptResponseDbo response);

  interface Pricing {
    Optional<PromptPricing> estimate(EngineChoice requested, Optional<EngineChoice> used,
        TokenUsage usage);
  }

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
