package org.tubalabs.canai.board.knowledge;

import com.fasterxml.jackson.annotation.JsonSubTypes;
import com.fasterxml.jackson.annotation.JsonTypeInfo;
import java.text.Normalizer;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Stream;
import org.tubalabs.canai.board.memories.MemoryCategoryName;

/** A complete proposed entry. Only updates carry an identity from the catalog. */
@JsonTypeInfo(use = JsonTypeInfo.Id.NAME, property = "operation")
@JsonSubTypes({
    @JsonSubTypes.Type(value = KnowledgeChange.Create.class, name = "create"),
    @JsonSubTypes.Type(value = KnowledgeChange.Update.class, name = "update")
})
public sealed interface KnowledgeChange {
  String summary();

  String content();

  record Create(String summary, String content, List<String> categories)
      implements KnowledgeChange {
    public Create {
      requireText(summary, content);
      categories = List.copyOf(categories);
      MemoryCategoryName.keys(categories);
    }
  }

  record Update(UUID entryId, String summary, String content, List<String> addCategories,
                List<String> removeCategories) implements KnowledgeChange {
    public Update {
      requireText(summary, content);
      addCategories = List.copyOf(addCategories);
      removeCategories = List.copyOf(removeCategories);
      MemoryCategoryName.validateChanges(addCategories, removeCategories);
    }
  }

  static void validateBatch(List<KnowledgeChange> products, List<KnowledgeChange> lessons) {
    final Set<UUID> targets = new HashSet<>();
    final Set<String> bodies = new HashSet<>();
    Stream.concat(products.stream(), lessons.stream()).forEach(change -> {
      if (change instanceof Update update && !targets.add(update.entryId())) {
        throw new IllegalArgumentException("Duplicate knowledge update target.");
      }
      if (!bodies.add(contentKey(change.content()))) {
        throw new IllegalArgumentException("Duplicate knowledge content.");
      }
    });
  }

  static String contentKey(String content) {
    return Normalizer.normalize(content, Normalizer.Form.NFKC).replaceAll("(?U)\\s+", " ")
        .strip().toLowerCase(Locale.ROOT);
  }

  private static void requireText(String summary, String content) {
    if (contentKey(summary).isEmpty() || contentKey(content).isEmpty()) {
      throw new IllegalArgumentException("Knowledge summary and content must be nonblank.");
    }
  }
}
