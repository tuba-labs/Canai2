package org.tubalabs.canai.board.investigation;

import java.time.Instant;
import java.util.Optional;
import java.util.UUID;
import lombok.NonNull;
import org.tubalabs.canai.integration.ai.EngineChoice;

/** One user operation. Retries belong to this same turn. */
public record TurnDbo(@NonNull UUID investigationId, @NonNull UUID id, int sequence,
                      @NonNull Kind kind, @NonNull Instant created,
                      Optional<EngineChoice> initialEngine) {
  public enum Kind {
    CHAT, SINGLE, BREAKDOWN, COMPACT
  }
}
