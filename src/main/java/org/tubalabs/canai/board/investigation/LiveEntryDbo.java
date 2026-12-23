package org.tubalabs.canai.board.investigation;

import java.time.Instant;
import java.util.UUID;
import lombok.NonNull;

public record LiveEntryDbo(@NonNull UUID attemptId, @NonNull UUID id, int sequence,
                           @NonNull Instant created, @NonNull Kind kind, Integer percent) {
  public enum Kind {
    USER, REPLY, PROGRESS
  }
}
