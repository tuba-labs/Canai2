package org.tubalabs.canai.board.memories;

import lombok.NonNull;
import org.tubalabs.canai.board.CardColor;

record CategoryColorDbo(@NonNull String category, @NonNull CardColor color) {
  CategoryColorDbo {
    MemoryCategoryName.require(category);
  }
}
