package org.tubalabs.canai.board.knowledge.usage;

import static java.nio.charset.StandardCharsets.UTF_8;

import java.io.IOException;
import java.util.List;
import java.util.UUID;
import org.tubalabs.canai.board.knowledge.KnowledgeSnapshot;
import org.tubalabs.canai.board.knowledge.KnowledgeVersion;
import org.tubalabs.canai.board.knowledge.LessonDbo;
import org.tubalabs.canai.board.memories.CategoryAliases;
import org.tubalabs.canai.board.memories.MemoryCategoryName;
import org.tubalabs.canai.board.memories.MemoryDbo;

/** Resolve only against the exchange's frozen catalog, including its then-current alias owners. */
record UsageCategory(EntryVersionDbo text, UUID owner) {
  private static final UUID UNASSIGNED = UUID.nameUUIDFromBytes("usage:unassigned".getBytes(UTF_8));

  static UsageCategory resolve(KnowledgeVersion pin, UUID entry) throws IOException {
    final KnowledgeSnapshot snapshot = pin.snapshot();
    final MemoryDbo product = snapshot.products().get(entry);
    if (product != null) {
      return new UsageCategory(EntryVersionDbo.product(product),
          owner(pin.aliases(), product.category()));
    }
    final LessonDbo lesson = snapshot.lessons().get(entry);
    if (lesson == null) {
      throw new IOException("Missing knowledge entry " + entry + " in " + pin.revision());
    }
    return new UsageCategory(EntryVersionDbo.lesson(lesson),
        owner(pin.aliases(), lesson.categories()));
  }

  private static UUID owner(CategoryAliases aliases, List<String> categories) {
    return categories.stream().filter(name -> !name.isBlank())
        .map(name -> aliases.primary(name).orElseGet(() -> legacy(aliases.canonical(name))))
        .min(UUID::compareTo).orElse(UNASSIGNED);
  }

  private static UUID legacy(String name) {
    final String key = MemoryCategoryName.key(name);
    return UUID.nameUUIDFromBytes(("usage:category:" + key).getBytes(UTF_8));
  }
}
