package org.tubalabs.canai.board.investigation;

import java.time.Instant;
import java.util.UUID;
import lombok.NonNull;

/** One user input. Retries belong to this same turn. */
public record TurnDbo(@NonNull UUID investigationId, @NonNull UUID id, int sequence,
                      @NonNull Kind kind, @NonNull Instant created) {
  public enum Kind {
    CHAT, SINGLE, BREAKDOWN
  }
}
