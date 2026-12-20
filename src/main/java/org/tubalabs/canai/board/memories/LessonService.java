package org.tubalabs.canai.board.memories;

import java.io.IOException;
import java.nio.file.Path;
import java.util.Comparator;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.tubalabs.canai.board.knowledge.KnowledgeOrigin;
import org.tubalabs.canai.board.knowledge.LessonDbo;
import org.tubalabs.canai.integration.git.MergeRefs;

/** Advisory content only. Manual edits retain the provenance of the published Lesson. */
public final class LessonService {
  private final KnowledgeFiles published;
  private final LessonFiles edits;
  private final MemoryService catalog;

  public LessonService(Path checkout, MemoryService catalog) throws IOException {
    this.catalog = catalog;
    published = new KnowledgeFiles(checkout);
    edits = new LessonFiles(checkout);
  }

  /** Explicit reads and revision checks must see newly published revisions immediately. */
  public List<LessonDbo> list() throws IOException {
    synchronized (catalog) {
      catalog.refreshCategories();
      return display();
    }
  }

  public List<LessonDbo> display() throws IOException {
    return catalog.lessons().stream().sorted(Comparator.comparing(LessonDbo::entryId)).toList();
  }

  public Optional<LessonDbo> find(UUID id) throws IOException {
    return list().stream().filter(item -> id.equals(item.entryId())).findFirst();
  }

  public List<LessonDbo> byCategory(String name) throws IOException {
    final String key = MemoryCategoryName.key(name);
    return list().stream().filter(item -> MemoryCategoryName.assigned(item.categories())
        .map(MemoryCategoryName::key).filter(key::equals).isPresent()).toList();
  }

  public LessonDbo create(String summary, String body, List<String> categories,
      Optional<KnowledgeOrigin> origin) throws IOException {
    if (origin.filter(item -> !MergeRefs.validCommit(item.source())).isPresent()) {
      throw new IllegalArgumentException("Invalid Lesson source revision.");
    }
    synchronized (catalog) {
      final LessonDbo entry = new LessonDbo(UUID.randomUUID(), summary, body, names(categories),
          origin.orElse(null), UUID.randomUUID());
      edits.save(entry, Optional.empty(), false);
      catalog.refreshCategories();
      return entry;
    }
  }

  public LessonDbo update(UUID id, String summary, String body, List<String> categories)
      throws IOException {
    synchronized (catalog) {
      final LessonDbo current = find(id).orElseThrow();
      final LessonDbo next = new LessonDbo(id, summary, body, names(categories), current.origin(),
          UUID.randomUUID());
      edits.save(next, base(id), false);
      catalog.refreshCategories();
      return next;
    }
  }

  public void delete(UUID id) throws IOException {
    synchronized (catalog) {
      edits.save(find(id).orElseThrow(), base(id), true);
      catalog.refreshCategories();
    }
  }

  private Optional<UUID> base(UUID id) throws IOException {
    return published.publishedLessons().stream().filter(item -> id.equals(item.entryId()))
        .map(LessonDbo::revision).reduce((first, last) -> last);
  }

  private static List<String> names(List<String> categories) {
    return categories.stream().map(MemoryCategoryName::normalize).toList();
  }
}
