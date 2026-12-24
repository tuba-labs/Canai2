package org.tubalabs.canai.board.memories;

import com.fasterxml.jackson.databind.ObjectMapper;
import java.io.IOException;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import org.tubalabs.canai.board.CardTint;
import org.tubalabs.canai.board.knowledge.LessonDbo;

/** One category as reviewed, including entries filed under earlier merged names. */
public record CategoryContents(UUID id, String name, List<MemoryDbo> products,
                               List<LessonDbo> lessons, List<String> aliases,
                               String instructions, CardTint color) {
  private static final ObjectMapper JSON = new ObjectMapper();

  static CategoryContents from(MemoryCache cache, String name) {
    final String key = MemoryCategoryName.key(name);
    final List<String> aliases = keys(cache.aliases(), name).stream()
        .filter(alias -> !alias.equals(key)).sorted().toList();
    final List<MemoryDbo> products = cache.all().stream()
        .filter(item -> includes(item.category(), key))
        .map(item -> cache.snapshot().products().getOrDefault(item.entryId(), item))
        .sorted(Comparator.comparing(MemoryDbo::memorySummary, String.CASE_INSENSITIVE_ORDER)
            .thenComparing(MemoryDbo::entryId)).toList();
    final List<LessonDbo> lessons = cache.lessons().list().stream()
        .filter(item -> includes(item.categories(), key)).toList();
    final CategoryInstructionsDbo document = cache.instructions().getOrDefault(key,
        new CategoryInstructionsDbo(name, ""));
    return new CategoryContents(cache.aliases().primary(name).orElse(null), name,
        products, lessons, aliases, document.markdown(),
        cache.colors().get(key));
  }

  static Set<String> keys(CategoryAliases aliases, String name) {
    final String key = MemoryCategoryName.key(name);
    final Set<String> keys = new HashSet<>();
    keys.add(key);
    aliases.targets().forEach((alias, target) -> {
      if (MemoryCategoryName.key(target).equals(key)) {
        keys.add(alias);
      }
    });
    return keys;
  }

  String instructionRevision() {
    return new CategoryInstructionsDbo(name, instructions).revision();
  }

  private static boolean includes(List<String> names, String key) {
    return names.stream().map(MemoryCategoryName::key).anyMatch(key::equals);
  }

  public boolean ambiguous() {
    return products.stream().map(MemoryDbo::category)
        .anyMatch(names -> MemoryCategoryName.assigned(names).isEmpty())
        || lessons.stream().map(LessonDbo::categories)
            .anyMatch(names -> MemoryCategoryName.assigned(names).isEmpty());
  }

  public boolean empty() {
    return products.isEmpty() && lessons.isEmpty();
  }

  public String revision() throws IOException {
    return UUID.nameUUIDFromBytes(JSON.writeValueAsBytes(this)).toString();
  }
}
