package org.tubalabs.canai.board.memories;

import lombok.NonNull;
import org.tubalabs.canai.board.CardTint;

record CategoryColorDbo(@NonNull String category, @NonNull CardTint color) {
  CategoryColorDbo {
    MemoryCategoryName.require(category);
  }
}
