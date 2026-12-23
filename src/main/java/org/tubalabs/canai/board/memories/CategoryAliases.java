package org.tubalabs.canai.board.memories;

import com.fasterxml.jackson.annotation.JsonInclude;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import org.tubalabs.canai.board.knowledge.LessonDbo;

/** Immutable, flattened lookup for one catalog generation. Keys use board normalization. */
@JsonInclude(JsonInclude.Include.NON_EMPTY)
public record CategoryAliases(Map<String, String> targets, Map<String, UUID> ids,
                              Map<String, CategoryDbo> byId, Map<String, UUID> legacy) {
  public static final CategoryAliases NONE = new CategoryAliases(Map.of());

  public CategoryAliases {
    targets = immutable(targets);
    ids = immutable(ids);
    byId = immutable(byId);
    legacy = immutable(legacy);
  }

  public CategoryAliases(Map<String, String> targets) {
    this(targets, Map.of(), Map.of(), Map.of());
  }

  private static <T> Map<String, T> immutable(Map<String, T> values) {
    return values == null ? Map.of() : Map.copyOf(values);
  }

  static CategoryAliases resolve(Map<String, String> edges) {
    final Map<String, String> names = new HashMap<>();
    for (final String key : edges.keySet()) {
      String name = edges.get(key);
      for (int depth = 0; edges.containsKey(MemoryCategoryName.key(name)); depth++) {
        if (depth >= edges.size()) {
          throw new IllegalArgumentException("Circular category aliases.");
        }
        name = edges.get(MemoryCategoryName.key(name));
      }
      names.put(key, name);
      names.put(MemoryCategoryName.key(name), name);
    }
    return new CategoryAliases(names);
  }

  CategoryAliases visible(List<String> categories) {
    final Set<String> active = new HashSet<>(categories);
    if (byId.values().stream().allMatch(item -> active.contains(item.name()))) {
      return this;
    }
    final Map<String, CategoryDbo> owners = new HashMap<>(byId);
    owners.values().removeIf(item -> !active.contains(item.name()));
    final Map<String, UUID> selected = new HashMap<>(ids);
    selected.values().removeIf(id -> !owners.containsKey(id.toString()));
    return new CategoryAliases(targets, selected, owners, legacy);
  }

  public String canonical(String name) {
    final CategoryDbo category = byId.get(name.toLowerCase(Locale.ROOT));
    if (category != null) {
      return category.name();
    }
    final String key = MemoryCategoryName.key(name);
    final UUID id = ids.get(key);
    return id == null ? targets.getOrDefault(key, name) : byId.get(id.toString()).name();
  }

  public Optional<UUID> primary(String reference) {
    final CategoryDbo category = byId.get(reference.toLowerCase(Locale.ROOT));
    return category == null ? Optional.ofNullable(ids.get(MemoryCategoryName.key(reference)))
        : Optional.of(category.id());
  }

  public String reference(String name) {
    return primary(name).map(UUID::toString).orElse(name);
  }

  public List<String> references(List<String> names) {
    return names.stream().map(this::reference).distinct().toList();
  }

  /** Old selections predate UUID storage. Never resolve their names against a reused spelling. */
  public String original(String name) {
    final UUID id = legacy.get(MemoryCategoryName.key(name));
    return id == null ? name : id.toString();
  }

  public void requireCurrent(String name, UUID id) {
    if (primary(name).filter(id::equals).isEmpty() || !name.equals(canonical(name))) {
      throw new MemoryReviewConflict("Category changed. Reopen it before trying again.");
    }
  }

  public List<String> selection(List<String> names) {
    return names.stream().map(this::canonical).distinct().toList();
  }

  MemoryDbo product(MemoryDbo product) {
    final List<String> names = selection(product.category());
    return names.equals(product.category()) ? product : product.toBuilder().category(names).build();
  }

  LessonDbo lesson(LessonDbo lesson) {
    final List<String> names = selection(lesson.categories());
    return names.equals(lesson.categories()) ? lesson
        : lesson.toBuilder().categories(names).build();
  }
}
