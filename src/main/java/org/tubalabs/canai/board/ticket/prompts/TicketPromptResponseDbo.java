package org.tubalabs.canai.board.ticket.prompts;

import com.fasterxml.jackson.annotation.JsonInclude;
import java.time.OffsetDateTime;
import java.util.Optional;
import java.util.UUID;
import lombok.Builder;
import lombok.NonNull;
import org.tubalabs.canai.board.ticket.TicketChild;
import org.tubalabs.canai.board.ticket.TicketFields;
import org.tubalabs.canai.board.ticket.TicketId;
import org.tubalabs.canai.integration.ai.EngineChoice;
import org.tubalabs.canai.integration.ai.RunTiming;
import org.tubalabs.canai.integration.ai.TokenUsage;

@Builder(toBuilder = true)
public record TicketPromptResponseDbo(
    @NonNull TicketId ticketId,
    @NonNull UUID id,
    boolean successfullyCalled,
    @NonNull String message,
    @NonNull OffsetDateTime timestamp,
    @NonNull Optional<EngineChoice> usedEngine,
    @NonNull Optional<TokenUsage> tokenUse,
    @NonNull Optional<String> sessionId,
    @NonNull Optional<RunTiming> timing,
    @NonNull Optional<PromptPricing> pricing,
    @JsonInclude(JsonInclude.Include.NON_DEFAULT) Boolean paused) implements TicketChild {

  public TicketPromptResponseDbo(TicketId ticketId, UUID id, boolean successfullyCalled,
      String message, OffsetDateTime timestamp, Optional<EngineChoice> usedEngine,
      Optional<TokenUsage> tokenUse, Optional<String> sessionId, Optional<RunTiming> timing,
      Optional<PromptPricing> pricing) {
    this(ticketId, id, successfullyCalled, message, timestamp, usedEngine, tokenUse, sessionId,
        timing, pricing, false);
  }

  public TicketPromptResponseDbo(TicketId ticketId, UUID id, boolean successfullyCalled,
      String message, OffsetDateTime timestamp, Optional<EngineChoice> usedEngine,
      Optional<TokenUsage> tokenUse, Optional<String> sessionId, Optional<RunTiming> timing) {
    this(ticketId, id, successfullyCalled, message, timestamp, usedEngine, tokenUse, sessionId,
        timing, Optional.empty());
  }

  public TicketPromptResponseDbo(TicketId ticketId, UUID id, boolean successfullyCalled,
      String message, OffsetDateTime timestamp, Optional<EngineChoice> usedEngine,
      Optional<TokenUsage> tokenUse, Optional<String> sessionId) {
    this(ticketId, id, successfullyCalled, message, timestamp, usedEngine, tokenUse, sessionId,
        Optional.empty());
  }

  public TicketPromptResponseDbo {
    paused = Boolean.TRUE.equals(paused);
    if (paused && successfullyCalled) {
      throw new IllegalArgumentException("A completed reply cannot be paused.");
    }
    usedEngine.ifPresent(TicketFields::engine);
    tokenUse.ifPresent(TicketPromptResponseDbo::requireUsage);
    sessionId.ifPresent(value -> TicketFields.line(value, "session ID", 256));
  }

  static void requireUsage(TokenUsage usage) {
    if (usage.inputTokens() < 0 || usage.outputTokens() < 0
        || usage.cachedInputTokens().orElse(0) < 0) {
      throw new IllegalArgumentException("Negative token consumption.");
    }
  }
}
