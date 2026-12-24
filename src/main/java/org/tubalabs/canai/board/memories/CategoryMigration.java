package org.tubalabs.canai.board.memories;

import java.io.IOException;
import java.nio.file.Path;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.stream.Stream;
import org.tubalabs.canai.board.CardTint;
import org.tubalabs.canai.board.knowledge.LessonDbo;

/** Persist identities before converting references. Each replacement can be retried in place. */
record CategoryMigration(MemoryFiles files, CategoryRegistry registry) {
  MemoryCache load(Map<Path, MemoryDbo> entries, LessonCache lessons, ReviewCache reviews,
      List<KnowledgePublicationDbo> publications) throws IOException {
    final CategoryInstructionFiles texts = files.instructions();
    final CategoryAliases edges = texts.merges().load();
    final CategoryAliases existing = registry.load(edges);
    final List<String> saved = files.loadCategories();
    final Map<String, CategoryInstructionsDbo> instructions = texts.load();
    final Map<String, CardTint> colors = files.colors().load();
    final MemoryCache initial = new MemoryCache(entries, saved, instructions, colors, lessons,
        reviews, publications, existing);
    if (!files.products()) {
      return initial;
    }

    boolean added = false;
    for (final String name : initial.categories()) {
      if (existing.primary(name).isEmpty()) {
        registry.create(name);
        added = true;
      }
    }
    final CategoryAliases index = added ? registry.load(edges) : existing;
    final List<String> references = index.references(saved);
    final boolean legacy = index.legacy().isEmpty() && (added || !references.equals(saved)
        || hasNames(index, instructions, entries, lessons));
    if (legacy) {
      registry.remember(index);
    }
    if (!references.equals(saved)) {
      files.saveCategories(references);
    }
    for (final String key : index.targets().keySet()) {
      texts.merges().bind(key, index.reference(key));
    }
    migrateEntries(entries, lessons, index);
    final CategoryAliases resolved = legacy ? registry.load(edges) : index;
    return new MemoryCache(entries, references, instructions(texts, instructions, resolved),
        colors(colors, resolved), lessons, reviews, publications, resolved);
  }

  private static boolean hasNames(CategoryAliases index,
      Map<String, CategoryInstructionsDbo> instructions, Map<Path, MemoryDbo> entries,
      LessonCache lessons) {
    final Stream<String> settings = instructions.values().stream()
        .map(CategoryInstructionsDbo::category);
    final Stream<String> products = entries.values().stream()
        .flatMap(item -> item.category().stream());
    final Stream<String> advice = lessons.list().stream()
        .flatMap(item -> item.categories().stream());
    return Stream.of(settings, products, advice).flatMap(stream -> stream)
        .anyMatch(value -> !index.byId().containsKey(value));
  }

  private void migrateEntries(Map<Path, MemoryDbo> entries, LessonCache lessons,
      CategoryAliases index) throws IOException {
    for (final Map.Entry<Path, MemoryDbo> entry : entries.entrySet()) {
      final MemoryDbo product = entry.getValue();
      final List<String> ids = bind(product.category(), index);
      if (!ids.equals(product.category())) {
        files.save(entry.getKey(), product.toBuilder().category(ids).build());
      }
    }
    final LessonFiles edits = new LessonFiles(files.root());
    for (final LessonDbo lesson : lessons.list()) {
      final List<String> ids = bind(lesson.categories(), index);
      if (!ids.equals(lesson.categories())) {
        edits.save(lesson.toBuilder().categories(ids).build(), lessons.base(lesson.entryId()),
            false);
      }
    }
  }

  private static List<String> bind(List<String> names, CategoryAliases index) {
    return names.stream().map(name -> index.byId().containsKey(name)
        ? name : index.reference(name)).distinct().toList();
  }

  private static Map<String, CategoryInstructionsDbo> instructions(CategoryInstructionFiles texts,
      Map<String, CategoryInstructionsDbo> saved, CategoryAliases index) throws IOException {
    final Map<String, CategoryInstructionsDbo> result = new HashMap<>();
    for (final CategoryInstructionsDbo entry : saved.values()) {
      final String id = index.reference(entry.category());
      final String name = index.canonical(id);
      final String key = MemoryCategoryName.key(name);
      final CategoryInstructionsDbo document = new CategoryInstructionsDbo(name, entry.markdown());
      final CategoryInstructionsDbo previous = result.put(key, document);
      if (previous != null && !previous.equals(document)) {
        throw new IOException("Conflicting instructions for " + name);
      }
    }
    for (final CategoryInstructionsDbo entry : saved.values()) {
      final String id = index.reference(entry.category());
      if (!entry.category().equals(id)) {
        texts.save(new CategoryInstructionsDbo(id, entry.markdown()));
        texts.clear(MemoryCategoryName.key(entry.category()));
      }
    }
    return result;
  }

  private Map<String, CardTint> colors(Map<String, CardTint> saved, CategoryAliases index)
      throws IOException {
    final Map<String, CardTint> result = new HashMap<>();
    for (final Map.Entry<String, CardTint> entry : saved.entrySet()) {
      final String key = MemoryCategoryName.key(index.canonical(entry.getKey()));
      final CardTint previous = result.put(key, entry.getValue());
      if (previous != null && !previous.equals(entry.getValue())) {
        throw new IOException("Conflicting colors for " + key);
      }
    }
    for (final Map.Entry<String, CardTint> entry : saved.entrySet()) {
      final String key = entry.getKey();
      final String id = index.reference(key);
      if (!key.equals(MemoryCategoryName.key(id))) {
        files.colors().save(new CategoryColorDbo(id, entry.getValue()));
        files.colors().clear(key);
      }
    }
    return result;
  }
}
