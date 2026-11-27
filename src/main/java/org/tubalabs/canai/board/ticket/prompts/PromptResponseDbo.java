package org.tubalabs.canai.board.ticket.prompts;

import java.time.OffsetDateTime;
import lombok.Builder;
import lombok.NonNull;
import org.tubalabs.canai.integration.ai.EngineChoice;

@Builder(toBuilder = true)
public record PromptResponseDbo(
    @NonNull String promptId,
    /**
     * False if the cli call failed somehow. Message then holds the error.
     */
    boolean successfullyCalled,
    @NonNull String message,
    @NonNull OffsetDateTime timestamp,
    @NonNull EngineChoice usedEngine,
    int inputTokens,
    int cachedInputTokens,
    int outputTokens) {
}
