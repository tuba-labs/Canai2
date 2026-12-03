package org.tubalabs.canai.board.memories;

import java.util.List;
import lombok.NonNull;

record MemoryCategoriesDbo(@NonNull List<String> categories) {
  MemoryCategoriesDbo {
    categories = categories.stream().map(MemoryCategoryName::require).toList();
  }
}
