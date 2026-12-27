package org.tubalabs.canai.board.investigation;

import java.util.Optional;
import java.util.UUID;
import lombok.NonNull;

/** Receipt stored with the exact answer attempt reviewed by the user. */
public record KnowledgeDecisionDbo(@NonNull UUID exchange, @NonNull Action action,
                                   @NonNull Optional<UUID> target, @NonNull String expected) {
  public enum Action {
    APPROVE, OVERWRITE, PROPOSE, REJECT, LESSON
  }

  public KnowledgeDecisionDbo {
    if ((action == Action.OVERWRITE) != target.isPresent()
        || target.isPresent() == expected.isBlank()) {
      throw new IllegalArgumentException("Choose an existing entry only when overwriting.");
    }
  }
}
