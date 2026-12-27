package org.tubalabs.canai.board.memories;

import java.io.IOException;
import java.nio.file.Path;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.WeakHashMap;
import java.util.concurrent.atomic.AtomicBoolean;
import org.tubalabs.canai.board.knowledge.KnowledgeOrigin;
import org.tubalabs.canai.board.knowledge.LessonDbo;
import org.tubalabs.canai.integration.git.MergeRefs;

/** Advisory content only. Manual edits retain the provenance of the published Lesson. */
public final class LessonService {
  // Independent handles may edit the same checkout. Keep display reads pinned until refresh.
  private static final Map<LessonService, Path> OPEN = Collections.synchronizedMap(
      new WeakHashMap<>());
  private final AtomicBoolean stale = new AtomicBoolean();
  private final Path root;
  private final LessonFiles edits;
  private final RepositoryMemoryService catalog;

  public LessonService(Path checkout, MemoryService catalog) throws IOException {
    this.catalog = RepositoryMemoryService.forCheckout(catalog, checkout);
    edits = new LessonFiles(checkout);
    root = checkout.toAbsolutePath().normalize();
    OPEN.put(this, root);
  }

  /** Pin the filter options and rows to the same publication. */
  public View view() {
    final MemoryCache current = catalog.cache();
    return new View(current.categories(), current.lessons().list(), current.aliases());
  }

  public record View(List<String> categories, List<LessonDbo> lessons, CategoryAliases aliases) {
  }

  public List<LessonDbo> list() throws IOException {
    return display();
  }

  public List<LessonDbo> display() {
    return catalog.cache().lessons().list();
  }

  public Optional<LessonDbo> find(UUID id) throws IOException {
    synchronized (catalog) {
      if (stale.getAndSet(false)) {
        try {
          catalog.refreshCategories();
        } catch (final IOException | RuntimeException e) {
          stale.set(true);
          throw e;
        }
      }
      return Optional.ofNullable(catalog.cache().lessons().visible().get(id));
    }
  }

  public List<LessonDbo> byCategory(String name) throws IOException {
    final String key = MemoryCategoryName.key(catalog.aliases().canonical(name));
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
      save(entry, false);
      return entry;
    }
  }

  public LessonDbo update(UUID id, String summary, String body, List<String> categories)
      throws IOException {
    synchronized (catalog) {
      final LessonDbo current = find(id).orElseThrow();
      final LessonDbo next = new LessonDbo(id, summary, body, names(categories), current.origin(),
          UUID.randomUUID());
      save(next, false);
      return next;
    }
  }

  LessonDbo rename(LessonDbo current, String summary) throws IOException {
    final LessonDbo changed = current.toBuilder().summary(summary).revision(UUID.randomUUID())
        .build();
    save(changed, false);
    return changed;
  }

  public void delete(UUID id) throws IOException {
    synchronized (catalog) {
      save(find(id).orElseThrow(), true);
    }
  }

  void createReviewed(LessonDbo entry) throws IOException {
    save(entry.toBuilder().categories(names(entry.categories())).build(), false);
  }

  void saveReviewed(UUID entryId, UUID revision, String summary, String content,
      String category) throws IOException {
    final LessonDbo current = catalog.cache().lessons().visible().get(entryId);
    save(new LessonDbo(entryId, summary, content, names(List.of(category)),
        current == null ? null : current.origin(), revision), false);
  }

  private void save(LessonDbo entry, boolean deleted) throws IOException {
    catalog.requireWritable();
    final CategoryAliases index = deleted ? catalog.aliases()
        : catalog.allocate(entry.categories());
    final LessonDbo stored = deleted ? entry
        : entry.toBuilder().categories(index.references(entry.categories())).build();
    final MemoryCache current = catalog.cache();
    final LessonCache lessons = current.lessons();
    edits.save(stored, lessons.base(entry.entryId()), deleted);
    catalog.publish(current.toBuilder().aliases(index).lessons(lessons.edited(entry, deleted))
        .build());
    invalidateOthers(catalog, root);
  }

  static void invalidateOthers(RepositoryMemoryService catalog, Path root) {
    OPEN.forEach((service, path) -> {
      if (catalog != service.catalog && root.equals(path)) {
        service.stale.set(true);
      }
    });
  }

  private List<String> names(List<String> categories) {
    final List<String> names = categories.stream().map(MemoryCategoryName::normalize).toList();
    return List.of(catalog.aliases().canonical(MemoryCategoryName.single(names)));
  }
}
