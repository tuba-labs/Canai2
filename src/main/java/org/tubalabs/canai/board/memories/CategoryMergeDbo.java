package org.tubalabs.canai.board.memories;

import lombok.NonNull;

/** Durable approval. Retained until both instruction changes and the alias are published. */
record CategoryMergeDbo(@NonNull CategoryInstructionsDbo retired,
                        @NonNull CategoryInstructionsDbo survivor, @NonNull String resolved) {
  CategoryMergeDbo {
    if (MemoryCategoryName.key(MemoryCategoryName.require(retired.category()))
        .equals(MemoryCategoryName.key(MemoryCategoryName.require(survivor.category())))) {
      throw new IllegalArgumentException("Choose two different categories.");
    }
  }
}
