package org.tubalabs.canai.board.knowledge;

import java.util.Optional;
import java.util.UUID;
import lombok.Builder;
import org.tubalabs.canai.board.memories.MemoryCategoryName;

/** A consolidation retires a duplicate in favour of a specified, intact survivor. */
@Builder(toBuilder = true)
public record DreamFinding(Action action, Kind kind, Optional<UUID> target, Optional<UUID> keep,
                           String summary, String category, String content, String citation,
                           String evidence, String reason) {
  public enum Action {
    CREATE, UPDATE, REMOVE, CONSOLIDATE, REGRESSION, MERGE
  }

  public enum Kind {
    PRODUCT("Product knowledge"), LESSON("Lessons"), CATEGORY("Categories"),
    INSTRUCTIONS("Category instructions");

    private final String label;

    Kind(String label) {
      this.label = label;
    }

    public String label() {
      return label;
    }
  }

  public DreamFinding {
    final boolean merge = action == Action.MERGE;
    if (merge && kind != Kind.CATEGORY
        || !merge && (kind == Kind.CATEGORY || kind == Kind.INSTRUCTIONS) && action != Action.CREATE
        || target.isEmpty() != (action == Action.CREATE || merge)
        || keep.isPresent() != (action == Action.CONSOLIDATE)
        || keep.isPresent() && keep.equals(target)
        || action == Action.REGRESSION && kind != Kind.PRODUCT
        || summary.isBlank() || summary.lines().count() != 1
        || citation.isBlank() || evidence.isBlank() || reason.isBlank()) {
      throw new IllegalArgumentException("Invalid dream finding.");
    }
    if (merge || action == Action.CREATE || action == Action.UPDATE) {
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
    return kind == Kind.LESSON || kind == Kind.PRODUCT && !removal() && action != Action.REGRESSION
        && citation.matches("CA-[0-9]{6}-[A-Z2-9]{6}");
  }
}
