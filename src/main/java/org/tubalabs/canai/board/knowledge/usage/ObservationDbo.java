package org.tubalabs.canai.board.knowledge.usage;

import java.time.OffsetDateTime;
import java.util.Optional;
import java.util.UUID;
import lombok.NonNull;
import org.tubalabs.canai.board.ticket.TicketId;
import org.tubalabs.canai.integration.ai.EngineChoice;
import org.tubalabs.canai.integration.ai.prompts.PromptType;

public record ObservationDbo(@NonNull UUID entry, @NonNull UUID version, @NonNull TicketId ticket,
                             @NonNull UUID exchange, @NonNull PromptType workflow,
                             @NonNull EngineChoice engine, @NonNull OffsetDateTime at,
                             @NonNull Optional<OffsetDateTime> completed, @NonNull Result result) {
  record Id(UUID entry, UUID version, UUID exchange) {
  }

  Id id() {
    return new Id(entry, version, exchange);
  }

  boolean sameRequest(ObservationDbo other) {
    return id().equals(other.id()) && ticket.equals(other.ticket()) && workflow == other.workflow()
        && at.equals(other.at());
  }

  public enum Result {
    USED, OMITTED, UNKNOWN, DISCOVERED
  }
}
