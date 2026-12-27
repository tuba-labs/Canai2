package org.tubalabs.canai.board.memories;

import java.nio.file.Path;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.TreeMap;
import java.util.UUID;
import java.util.function.Function;
import java.util.stream.Collectors;
import java.util.stream.Stream;
import lombok.Builder;
import lombok.Getter;
import lombok.experimental.Accessors;
import org.tubalabs.canai.board.CardTint;
import org.tubalabs.canai.board.knowledge.KnowledgeOrigin;
import org.tubalabs.canai.board.knowledge.KnowledgeSnapshot;
import org.tubalabs.canai.board.memories.MemorySuggestionDbo.Outcome;

/** One immutable view for all knowledge readers, including lock-free ticket display reads. */
@Getter
@Accessors(fluent = true)
final class MemoryCache {
  private final CategoryAliases aliases;
  private final Map<Path, MemoryDbo> memories;
  private final List<String> savedCategories;
  private final Map<String, CategoryInstructionsDbo> instructions;
  private final Map<String, CardTint> colors;
  private final LessonCache lessons;
  private final ReviewCache reviews;
  private final List<KnowledgePublicationDbo> publications;
  private final Set<MemoryDbo> all;
  private final Map<String, MemoryDbo> byId;
  private final List<String> categories;
  private final KnowledgeSnapshot snapshot;
  private final Map<UUID, KnowledgeOrigin> origins;

  @Builder(toBuilder = true)
  MemoryCache(Map<Path, MemoryDbo> memories, List<String> savedCategories,
      Map<String, CategoryInstructionsDbo> instructions, Map<String, CardTint> colors,
      LessonCache lessons, ReviewCache reviews,
      List<KnowledgePublicationDbo> publications, CategoryAliases aliases) {
    this.aliases = aliases;
    this.memories = aliases.equals(CategoryAliases.NONE) ? Map.copyOf(memories)
        : memories.entrySet().stream().collect(Collectors.toUnmodifiableMap(Map.Entry::getKey,
            entry -> aliases.product(entry.getValue())));
    this.savedCategories = aliases.selection(savedCategories);
    this.instructions = Map.copyOf(instructions);
    this.colors = Map.copyOf(colors);
    this.lessons = lessons.resolve(aliases);
    this.reviews = reviews;
    this.publications = List.copyOf(publications);
    all = Set.copyOf(this.memories.values());
    byId = all.stream().collect(Collectors.toUnmodifiableMap(
        item -> item.entryId().toString(), Function.identity()));
    categories = categoryNames();
    snapshot = KnowledgeSnapshot.of(all, this.lessons.list())
        .withReviewedSummaries(reviews.all(), aliases::product);
    origins = acceptedOrigins();
  }

  Optional<MemoryDbo> find(Path file) {
    return Optional.ofNullable(memories.get(file));
  }

  Optional<MemoryDbo> entry(String id) {
    return Optional.ofNullable(byId.get(id));
  }

  MemoryCache with(Path file, Optional<MemoryDbo> value) {
    final Map<Path, MemoryDbo> updated = new HashMap<>(memories);
    value.ifPresentOrElse(memory -> updated.put(file, memory), () -> updated.remove(file));
    return toBuilder().memories(updated).build();
  }

  Set<MemoryDbo> byCategory(List<String> categories) {
    final Set<String> selected = categories.stream().map(aliases::canonical)
        .map(MemoryCategoryName::key)
        .collect(Collectors.toSet());
    return memories.values().stream()
        .filter(memory -> MemoryCategoryName.assigned(memory.category())
            .map(MemoryCategoryName::key).filter(selected::contains).isPresent())
        .collect(Collectors.toUnmodifiableSet());
  }

  private List<String> categoryNames() {
    final Map<String, String> names = new TreeMap<>();
    final Stream<String> configured = instructions.values().stream()
        .map(CategoryInstructionsDbo::category);
    final Stream<String> products = all.stream().flatMap(entry -> entry.category().stream())
        .distinct().sorted();
    final Stream<String> advice = lessons.visible().values().stream()
        .flatMap(lesson -> lesson.categories().stream());
    final Stream<String> survivors = aliases.byId().entrySet().stream()
        .filter(entry -> !entry.getKey().equals(entry.getValue().id().toString()))
        .map(entry -> entry.getValue().name());
    Stream.of(savedCategories.stream(), configured, products, advice, survivors,
        aliases.targets().values().stream()).flatMap(stream -> stream).map(aliases::canonical)
        .forEach(name -> names.putIfAbsent(MemoryCategoryName.key(name), name));
    return names.values().stream().sorted().toList();
  }

  private Map<UUID, KnowledgeOrigin> acceptedOrigins() {
    final Map<UUID, KnowledgeOrigin> result = new HashMap<>();
    for (final MemorySuggestionDbo item : reviews.history()) {
      if (!item.asLesson() && item.decision().orElseThrow().outcome() == Outcome.ACCEPTED
          && byId.containsKey(item.entryId().toString())) {
        item.origin().ifPresent(origin -> result.put(item.entryId(), origin));
      }
    }
    return Map.copyOf(result);
  }
}
