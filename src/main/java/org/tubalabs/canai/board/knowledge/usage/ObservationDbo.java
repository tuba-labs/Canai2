package org.tubalabs.canai.board.knowledge.usage;

import java.time.OffsetDateTime;
import java.util.Optional;
import java.util.UUID;
import org.tubalabs.canai.board.ticket.TicketId;
import org.tubalabs.canai.integration.ai.EngineChoice;
import org.tubalabs.canai.integration.ai.prompts.PromptType;

public record ObservationDbo(UUID entry, UUID version, TicketId ticket, UUID exchange,
                             PromptType workflow, EngineChoice engine, OffsetDateTime at,
                             Optional<OffsetDateTime> completed, Result result) {
  public enum Result {
    USED, OMITTED, UNKNOWN, DISCOVERED
  }
}
