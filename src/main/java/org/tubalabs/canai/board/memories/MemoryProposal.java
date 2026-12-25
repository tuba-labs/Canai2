package org.tubalabs.canai.board.memories;

import com.fasterxml.jackson.annotation.JsonSubTypes;
import com.fasterxml.jackson.annotation.JsonTypeInfo;
import java.util.List;
import lombok.NonNull;
import org.tubalabs.canai.tools.PortableFilename;

/** A proposed body and any explicit changes to its category assignments. */
@JsonTypeInfo(use = JsonTypeInfo.Id.NAME, property = "operation")
@JsonSubTypes({
    @JsonSubTypes.Type(value = MemoryProposal.Create.class, name = "create"),
    @JsonSubTypes.Type(value = MemoryProposal.Update.class, name = "update"),
    @JsonSubTypes.Type(value = EntryProposal.class, name = "review")
})
public sealed interface MemoryProposal
    permits MemoryProposal.Create, MemoryProposal.Update, EntryProposal {
  String filename();

  String content();

  default void validateAssignment(MemoryService approved) {
    validateCategories();
    switch (this) {
      case EntryProposal ignored -> throw new IllegalArgumentException("Use individual review.");
      case Create create -> MemoryCategoryName.single(create.categories());
      case Update update -> {
        final List<String> current = approved.find(filename()).map(MemoryDbo::category)
            .orElse(List.of());
        MemoryCategoryName.single(MemoryCategoryName.apply(current, update.addCategories(),
            update.removeCategories()));
      }
    }
  }

  default void validateCategories() {
    switch (this) {
      case EntryProposal ignored -> throw new IllegalArgumentException("Use individual review.");
      case Create create -> MemoryCategoryName.keys(create.categories());
      case Update update -> MemoryCategoryName.validateChanges(
          update.addCategories(), update.removeCategories());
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
      throw new IllegalArgumentException("Invalid proposed entry key.");
    }
  }
}
