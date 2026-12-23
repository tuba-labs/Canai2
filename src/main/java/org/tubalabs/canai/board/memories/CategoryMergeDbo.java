package org.tubalabs.canai.board.memories;

import lombok.Builder;
import lombok.NonNull;

/** The version pins the approved entries and aliases. Legacy journals lack this field. */
@Builder(toBuilder = true)
record CategoryMergeDbo(@NonNull CategoryInstructionsDbo retired,
                        @NonNull CategoryInstructionsDbo survivor, @NonNull String resolved,
                        CategoryEditDbo edit, String retiredColor, String version) {
  CategoryMergeDbo(CategoryInstructionsDbo retired, CategoryInstructionsDbo survivor,
      String resolved, CategoryEditDbo edit) {
    this(retired, survivor, resolved, edit, null, null);
  }

  CategoryMergeDbo(CategoryInstructionsDbo retired, CategoryInstructionsDbo survivor,
      String resolved) {
    this(retired, survivor, resolved, null);
  }

  CategoryMergeDbo {
    if (version == null && retiredColor != null
        && (edit != null || !resolved.equals(survivor.markdown()))) {
      throw new IllegalArgumentException("A direct merge must preserve the destination.");
    }
    if (edit != null && (!edit.before().equals(survivor) || !edit.markdown().equals(resolved))) {
      throw new IllegalArgumentException("Invalid category merge result.");
    }
    if (MemoryCategoryName.key(MemoryCategoryName.require(retired.category()))
        .equals(MemoryCategoryName.key(MemoryCategoryName.require(survivor.category())))) {
      throw new IllegalArgumentException("Choose two different categories.");
    }
  }
}
