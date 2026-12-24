package org.tubalabs.canai.board.investigation;

import java.util.UUID;
import lombok.NonNull;
import org.tubalabs.canai.board.memories.MemoryCategoryName;

record InvestigationCategoryDbo(@NonNull UUID turnId, @NonNull UUID id, String category,
                                UUID categoryId) {
  InvestigationCategoryDbo {
    MemoryCategoryName.require(category);
  }
}
