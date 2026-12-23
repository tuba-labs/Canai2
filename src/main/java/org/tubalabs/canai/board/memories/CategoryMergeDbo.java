package org.tubalabs.canai.board.memories;

import lombok.NonNull;

/** Durable approval. Retained until both instruction changes and the alias are published. */
record CategoryMergeDbo(@NonNull CategoryInstructionsDbo retired,
                        @NonNull CategoryInstructionsDbo survivor, @NonNull String resolved,
                        CategoryEditDbo edit) {
  CategoryMergeDbo(CategoryInstructionsDbo retired, CategoryInstructionsDbo survivor,
      String resolved) {
    this(retired, survivor, resolved, null);
  }

  CategoryMergeDbo {
    if (edit != null && (!edit.before().equals(survivor) || !edit.markdown().equals(resolved))) {
      throw new IllegalArgumentException("Invalid category merge result.");
    }
    if (MemoryCategoryName.key(MemoryCategoryName.require(retired.category()))
        .equals(MemoryCategoryName.key(MemoryCategoryName.require(survivor.category())))) {
      throw new IllegalArgumentException("Choose two different categories.");
    }
  }
}
