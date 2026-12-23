package org.tubalabs.canai.board.memories;

import java.util.Collections;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import lombok.Getter;
import lombok.experimental.Accessors;
import org.tubalabs.canai.board.knowledge.LessonDbo;

/** Manual edits and deletions keep the revision of the underlying published Lesson. */
@Getter
@Accessors(fluent = true)
final class LessonCache {
  private final Map<UUID, UUID> bases;
  private final Map<UUID, LessonDbo> visible;
  private final List<LessonDbo> list;

  static LessonCache load(List<LessonDbo> published, List<LessonDbo> current) {
    final Map<UUID, UUID> revisions = new LinkedHashMap<>();
    published.forEach(lesson -> revisions.put(lesson.entryId(), lesson.revision()));
    final Map<UUID, LessonDbo> entries = new LinkedHashMap<>();
    current.forEach(lesson -> entries.put(lesson.entryId(), lesson));
    return new LessonCache(revisions, entries);
  }

  LessonCache resolve(CategoryAliases aliases) {
    if (aliases.equals(CategoryAliases.NONE)) {
      return this;
    }
    final Map<UUID, LessonDbo> entries = new LinkedHashMap<>();
    visible.forEach((id, lesson) -> entries.put(id, aliases.lesson(lesson)));
    return new LessonCache(bases, entries);
  }

  LessonCache published(List<LessonDbo> additions) {
    final Map<UUID, UUID> revisions = new LinkedHashMap<>(bases);
    final Map<UUID, LessonDbo> entries = new LinkedHashMap<>(visible);
    final List<LessonDbo> ordered = additions.stream()
        .sorted(Comparator.comparing(item -> item.entryId().toString())).toList();
    for (final LessonDbo lesson : ordered) {
      revisions.put(lesson.entryId(), lesson.revision());
      entries.put(lesson.entryId(), lesson);
    }
    return new LessonCache(revisions, entries);
  }

  Optional<UUID> base(UUID id) {
    return Optional.ofNullable(bases.get(id));
  }

  LessonCache edited(LessonDbo lesson, boolean deleted) {
    final Map<UUID, LessonDbo> entries = new LinkedHashMap<>(visible);
    if (deleted) {
      entries.remove(lesson.entryId());
    } else {
      entries.put(lesson.entryId(), lesson);
    }
    return new LessonCache(bases, entries);
  }

  private LessonCache(Map<UUID, UUID> bases, Map<UUID, LessonDbo> entries) {
    this.bases = Collections.unmodifiableMap(bases);
    // Match disk precedence for differently spelled category aliases.
    final Map<UUID, LessonDbo> ordered = new LinkedHashMap<>();
    bases.keySet().stream().filter(entries::containsKey)
        .forEach(id -> ordered.put(id, entries.get(id)));
    entries.values().stream().filter(item -> !bases.containsKey(item.entryId()))
        .sorted(Comparator.comparing(item -> item.entryId().toString()))
        .forEach(item -> ordered.put(item.entryId(), item));
    visible = Collections.unmodifiableMap(ordered);
    list = entries.values().stream().sorted(Comparator.comparing(LessonDbo::entryId)).toList();
  }
}
