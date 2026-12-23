package org.tubalabs.canai.board.categories;

import lombok.NonNull;
import org.tubalabs.canai.board.CardTint;
import org.tubalabs.canai.board.memories.MemoryCategoryName;

/** An omitted field preserves its value. An empty string removes it. */
public record CategoryChange(@NonNull Action action, String instructions, String color,
                             String other, String survivor, @NonNull String reason) {
  public enum Action {
    EDIT, MERGE, DELETE
  }

  public CategoryChange {
    if (action == Action.MERGE) {
      MemoryCategoryName.require(other);
      MemoryCategoryName.require(survivor);
    } else if (other != null || survivor != null) {
      throw new IllegalArgumentException("Only a merge can select two categories.");
    }
    final boolean edits = instructions != null || color != null;
    if (action == Action.EDIT && !edits || action == Action.DELETE && edits) {
      throw new IllegalArgumentException("Choose compatible category changes.");
    }
    if (color != null) {
      color = CardTint.fromRgb(color).map(CardTint::rgb).orElse("");
    }
    if (instructions != null) {
      instructions = instructions.isBlank() ? "" : instructions.replace("\r\n", "\n");
    }
  }
}
