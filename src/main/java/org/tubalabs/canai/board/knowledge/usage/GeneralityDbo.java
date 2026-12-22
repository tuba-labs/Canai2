package org.tubalabs.canai.board.knowledge.usage;

import java.util.UUID;

record GeneralityDbo(UUID entry, UUID version, UUID review, int rating) {
  GeneralityDbo {
    if (rating < 1 || rating > 5) {
      throw new IllegalArgumentException("Generality must be between 1 and 5.");
    }
  }
}
