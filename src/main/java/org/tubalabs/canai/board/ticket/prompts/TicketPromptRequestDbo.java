package org.tubalabs.canai.board.ticket.prompts;

import java.time.OffsetDateTime;
import java.util.Optional;
import java.util.UUID;
import lombok.Builder;
import lombok.NonNull;
import org.tubalabs.canai.board.ticket.TicketChild;
import org.tubalabs.canai.board.ticket.TicketFields;
import org.tubalabs.canai.board.ticket.TicketId;
import org.tubalabs.canai.integration.ai.EngineChoice;
import org.tubalabs.canai.integration.ai.prompts.PromptType;

@Builder(toBuilder = true)
public record TicketPromptRequestDbo(
    @NonNull TicketId ticketId,
    @NonNull UUID id,
    @NonNull PromptType type,
    @NonNull String message,
    @NonNull EngineChoice requestedEngine,
    @NonNull OffsetDateTime timestamp,
    @NonNull Optional<String> contextRevision) implements TicketChild {

  public TicketPromptRequestDbo {
    TicketFields.engine(requestedEngine);
    contextRevision.ifPresent(TicketPromptRequestDbo::requireRevision);
  }

  static void requireRevision(String revision) {
    if (!revision.matches("[0-9a-f]{40}|[0-9a-f]{64}")) {
      throw new IllegalArgumentException("Expected a full Git object ID for the prompt context.");
    }
  }
}
