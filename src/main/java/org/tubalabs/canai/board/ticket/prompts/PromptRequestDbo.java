package org.tubalabs.canai.board.ticket.prompts;

import java.time.OffsetDateTime;
import lombok.Builder;
import lombok.NonNull;
import org.tubalabs.canai.integration.ai.EngineChoice;
import org.tubalabs.canai.integration.ai.prompts.PromptType;

@Builder(toBuilder = true)
public record PromptRequestDbo(
    @NonNull String ticketId,
    @NonNull PromptType type,
    @NonNull String promptId,
    @NonNull String message,
    @NonNull EngineChoice requestedEngine,
    @NonNull OffsetDateTime timestamp) {
}
