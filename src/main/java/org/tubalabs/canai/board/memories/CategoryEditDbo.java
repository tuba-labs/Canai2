package org.tubalabs.canai.board.memories;

import lombok.NonNull;
import org.tubalabs.canai.board.CardTint;

record CategoryEditDbo(@NonNull CategoryInstructionsDbo before, @NonNull String markdown,
                       @NonNull String previousColor, @NonNull String color) {
  CategoryEditDbo {
    MemoryCategoryName.require(before.category());
    CardTint.fromRgb(previousColor);
    CardTint.fromRgb(color);
    markdown = markdown.isBlank() ? "" : markdown;
  }
}
