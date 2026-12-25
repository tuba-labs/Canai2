package org.tubalabs.canai.board.ticket.prompts;

import com.fasterxml.jackson.annotation.JsonInclude;
import java.time.OffsetDateTime;
import java.util.Optional;
import java.util.UUID;
import lombok.NonNull;
import org.tubalabs.canai.board.ticket.TicketChild;
import org.tubalabs.canai.board.ticket.TicketFields;
import org.tubalabs.canai.board.ticket.TicketId;
import org.tubalabs.canai.integration.ai.EngineChoice;
import org.tubalabs.canai.integration.ai.RunTiming;
import org.tubalabs.canai.integration.ai.TokenUsage;
import org.tubalabs.canai.integration.ai.prompts.PromptType;

/**
 * History metadata. Message bodies are read through the request and response repositories.
 */
public record TicketPromptExchange(Request request, Optional<Response> response) {

  public record Request(@NonNull TicketId ticketId, @NonNull UUID id, @NonNull PromptType type,
                        @NonNull EngineChoice requestedEngine, @NonNull OffsetDateTime timestamp,
                        @NonNull Optional<String> contextRevision,
                        Optional<UUID> correctionOf) implements TicketChild {
    public Request(TicketId ticketId, UUID id, PromptType type, EngineChoice requestedEngine,
        OffsetDateTime timestamp, Optional<String> contextRevision) {
      this(ticketId, id, type, requestedEngine, timestamp, contextRevision, Optional.empty());
    }

    public Request {
      correctionOf = correctionOf == null ? Optional.empty() : correctionOf;
      TicketFields.engine(requestedEngine);
      contextRevision.ifPresent(TicketPromptRequestDbo::requireRevision);
    }
  }

  public record Response(@NonNull TicketId ticketId, @NonNull UUID id, boolean successfullyCalled,
                         @NonNull OffsetDateTime timestamp,
                         @NonNull Optional<EngineChoice> usedEngine,
                         @NonNull Optional<TokenUsage> tokenUse,
                         @NonNull Optional<String> sessionId,
                         @NonNull Optional<RunTiming> timing,
                         @NonNull Optional<PromptPricing> pricing,
                         @JsonInclude(JsonInclude.Include.NON_DEFAULT) Boolean paused)
      implements TicketChild {
    public Response(TicketId ticketId, UUID id, boolean successfullyCalled,
        OffsetDateTime timestamp, Optional<EngineChoice> usedEngine, Optional<TokenUsage> tokenUse,
        Optional<String> sessionId, Optional<RunTiming> timing, Optional<PromptPricing> pricing) {
      this(ticketId, id, successfullyCalled, timestamp, usedEngine, tokenUse, sessionId, timing,
          pricing, false);
    }

    public Response {
      paused = Boolean.TRUE.equals(paused);
      usedEngine.ifPresent(TicketFields::engine);
      tokenUse.ifPresent(TicketPromptResponseDbo::requireUsage);
      sessionId.ifPresent(value -> TicketFields.line(value, "session ID", 256));
    }
  }
}
