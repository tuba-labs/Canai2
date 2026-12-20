package org.tubalabs.canai.board.ticket.prompts;

import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.tubalabs.canai.board.ticket.TicketId;
import org.tubalabs.canai.integration.ai.EngineChoice;
import org.tubalabs.canai.integration.ai.TokenUsage;
import org.tubalabs.canai.integration.ai.activity.ActivityInterval;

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

  default void record(TicketPromptResponseDbo response, Optional<TicketDiagnosticDbo> diagnostic) {
    record(response, diagnostic, List.of());
  }

  void record(TicketPromptResponseDbo response, Optional<TicketDiagnosticDbo> diagnostic,
      List<ActivityInterval> intervals);

  Optional<TicketPromptResponseDbo> find(TicketId ticket, UUID exchange);
}
