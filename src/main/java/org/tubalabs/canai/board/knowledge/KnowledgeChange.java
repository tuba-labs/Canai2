package org.tubalabs.canai.board.knowledge;

import com.fasterxml.jackson.annotation.JsonAlias;
import com.fasterxml.jackson.annotation.JsonFormat;
import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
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

/** A proposed edit or removal within one kind of knowledge. */
@JsonTypeInfo(use = JsonTypeInfo.Id.NAME, property = "operation")
@JsonSubTypes({
    @JsonSubTypes.Type(value = KnowledgeChange.Create.class, name = "create"),
    @JsonSubTypes.Type(value = KnowledgeChange.Update.class, name = "update"),
    @JsonSubTypes.Type(value = KnowledgeChange.Remove.class, name = "remove")
})
public sealed interface KnowledgeChange {
  sealed interface Write extends KnowledgeChange {
    String summary();

    String content();
  }

  record Remove(UUID entryId, String change, String reason, String evidence)
      implements KnowledgeChange {
    public Remove {
      if (entryId == null || Stream.of(change, reason, evidence)
          .anyMatch(text -> text == null || contentKey(text).isBlank())) {
        throw new KnowledgeConflict("Identify the entry, change, removal reason and evidence.");
      }
    }
  }

  // Earlier saved contracts used arrays. New replies supply one category string.
  @JsonIgnoreProperties({"quote", "source", "justification", "evidence", "repositoryRelevance"})
  record Create(String summary, String content,
                @JsonAlias("category")
                @JsonFormat(with = JsonFormat.Feature.ACCEPT_SINGLE_VALUE_AS_ARRAY)
                List<String> categories) implements Write {
    public Create {
      requireText(summary, content);
      categories = List.copyOf(categories);
      MemoryCategoryName.keys(categories);
    }
  }

  @JsonIgnoreProperties({"quote", "source", "justification", "evidence", "repositoryRelevance"})
  record Update(UUID entryId, String summary, String content, String category,
                List<String> addCategories, List<String> removeCategories)
      implements Write {
    public Update {
      requireText(summary, content);
      if (category != null) {
        MemoryCategoryName.require(category);
        addCategories = List.of();
        removeCategories = List.of();
      } else {
        addCategories = List.copyOf(addCategories);
        removeCategories = List.copyOf(removeCategories);
        MemoryCategoryName.validateChanges(addCategories, removeCategories);
      }
    }

    List<String> assignment(List<String> current) {
      if (category == null) {
        return MemoryCategoryName.apply(current, addCategories, removeCategories);
      }
      if (current.size() == 1 && MemoryCategoryName.key(current.getFirst())
          .equals(MemoryCategoryName.key(category))) {
        return current;
      }
      return List.of(category);
    }
  }

  static void validateBatch(List<KnowledgeChange> products, List<KnowledgeChange> lessons) {
    final Set<UUID> targets = new HashSet<>();
    final Set<String> bodies = new HashSet<>();
    Stream.concat(products.stream(), lessons.stream()).forEach(change -> {
      final UUID target = switch (change) {
        case Update update -> update.entryId();
        case Remove removal -> removal.entryId();
        case Create ignored -> null;
      };
      if (target != null && !targets.add(target)) {
        throw new KnowledgeConflict("Duplicate knowledge target " + target);
      }
      if (change instanceof Write write && !bodies.add(contentKey(write.content()))) {
        throw new KnowledgeConflict("Duplicate knowledge content.");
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
