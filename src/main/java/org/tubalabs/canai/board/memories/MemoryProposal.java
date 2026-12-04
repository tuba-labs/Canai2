package org.tubalabs.canai.board.memories;

import com.fasterxml.jackson.annotation.JsonSubTypes;
import com.fasterxml.jackson.annotation.JsonTypeInfo;
import java.util.List;
import java.util.Set;
import java.util.stream.Collectors;
import lombok.NonNull;
import org.tubalabs.canai.tools.PortableFilename;

/** A proposed body and any explicit changes to its category assignments. */
@JsonTypeInfo(use = JsonTypeInfo.Id.NAME, property = "operation")
@JsonSubTypes({
    @JsonSubTypes.Type(value = MemoryProposal.Create.class, name = "create"),
    @JsonSubTypes.Type(value = MemoryProposal.Update.class, name = "update")
})
public sealed interface MemoryProposal {
  String filename();

  String content();

  default void validateCategories() {
    switch (this) {
      case Create create -> categoryKeys(create.categories());
      case Update update -> {
        final Set<String> added = categoryKeys(update.addCategories());
        final Set<String> removed = categoryKeys(update.removeCategories());
        if (added.stream().anyMatch(removed::contains)) {
          throw new IllegalArgumentException("A category cannot be both added and removed.");
        }
      }
    }
  }

  record Create(@NonNull String filename, List<String> categories, @NonNull String content)
      implements MemoryProposal {
    public Create {
      requireFilename(filename);
      categories = List.copyOf(categories);
    }
  }

  record Update(@NonNull String filename, List<String> addCategories, List<String> removeCategories,
                @NonNull String content) implements MemoryProposal {
    public Update {
      requireFilename(filename);
      addCategories = List.copyOf(addCategories);
      removeCategories = List.copyOf(removeCategories);
    }
  }

  private static void requireFilename(String filename) {
    if (!PortableFilename.valid(filename)) {
      throw new IllegalArgumentException("Invalid proposed memory filename.");
    }
  }

  private static Set<String> categoryKeys(List<String> names) {
    final Set<String> keys = names.stream().map(MemoryCategoryName::require)
        .map(MemoryCategoryName::key).collect(Collectors.toUnmodifiableSet());
    if (keys.size() != names.size()) {
      throw new IllegalArgumentException("Duplicate category names.");
    }
    return keys;
  }
}
