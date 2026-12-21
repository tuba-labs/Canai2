package org.tubalabs.canai.board.investigation;

import java.time.Instant;
import java.util.Optional;
import java.util.UUID;
import lombok.NonNull;
import org.tubalabs.canai.integration.ai.EngineChoice;

/** One user operation. Retries belong to this same turn. */
public record TurnDbo(@NonNull UUID investigationId, @NonNull UUID id, int sequence,
                      @NonNull Kind kind, @NonNull Instant created,
                      Optional<EngineChoice> initialEngine, Optional<InterviewStep> interview) {
  public TurnDbo(UUID investigationId, UUID id, int sequence, Kind kind, Instant created,
      Optional<EngineChoice> initialEngine) {
    this(investigationId, id, sequence, kind, created, initialEngine, Optional.empty());
  }

  public TurnDbo {
    interview = interview == null ? Optional.empty() : interview;
  }

  public enum Kind {
    CHAT, SINGLE, BREAKDOWN, COMPACT, PLAN, EXECUTE, REJECT;

    public boolean yolo() {
      return this == PLAN || this == EXECUTE || this == REJECT;
    }

    boolean answer() {
      return this == CHAT || this == PLAN || this == EXECUTE;
    }
  }
}
