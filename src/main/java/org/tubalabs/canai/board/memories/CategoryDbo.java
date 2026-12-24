package org.tubalabs.canai.board.memories;

import java.util.UUID;
import lombok.Builder;
import lombok.NonNull;

/** A live category owns its own ID. A retired ID stores only its direct owner. */
@Builder(toBuilder = true)
public record CategoryDbo(@NonNull UUID id, @NonNull UUID primary, String name) {
  public CategoryDbo {
    if (id.equals(primary)) {
      MemoryCategoryName.require(name);
    } else if (name != null) {
      throw new IllegalArgumentException("An alternate ID cannot have a category name.");
    }
  }
}
