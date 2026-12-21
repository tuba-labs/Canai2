package org.tubalabs.canai.board.knowledge;

import java.util.Optional;
import java.util.UUID;
import org.tubalabs.canai.board.memories.MemoryCategoryName;

/** A consolidation retires a duplicate in favour of a specified, intact survivor. */
public record DreamFinding(Action action, Kind kind, Optional<UUID> target, Optional<UUID> keep,
                           String summary, String category, String content, String citation,
                           String evidence, String reason) {
  public enum Action {
    CREATE, UPDATE, REMOVE, CONSOLIDATE, REGRESSION
  }

  public enum Kind {
    PRODUCT, LESSON
  }

  public DreamFinding {
    if (target.isEmpty() != (action == Action.CREATE)
        || keep.isPresent() != (action == Action.CONSOLIDATE)
        || keep.isPresent() && keep.equals(target)
        || action == Action.REGRESSION && kind != Kind.PRODUCT
        || summary.isBlank() || summary.lines().count() != 1
        || citation.isBlank() || evidence.isBlank() || reason.isBlank()) {
      throw new IllegalArgumentException("Invalid dream finding.");
    }
    if (action == Action.CREATE || action == Action.UPDATE) {
      MemoryCategoryName.require(category);
      if (content.isBlank()) {
        throw new IllegalArgumentException("Missing replacement text.");
      }
      content = content.replace("\r\n", "\n").replace('\r', '\n');
    } else if (!category.isEmpty() || !content.isEmpty()) {
      throw new IllegalArgumentException("Unexpected replacement text.");
    }
  }

  public boolean removal() {
    return action == Action.REMOVE || action == Action.CONSOLIDATE;
  }

  public boolean eligible() {
    return kind == Kind.LESSON || !removal() && action != Action.REGRESSION
        && citation.matches("CA-[0-9]{6}-[A-Z2-9]{6}");
  }
}
