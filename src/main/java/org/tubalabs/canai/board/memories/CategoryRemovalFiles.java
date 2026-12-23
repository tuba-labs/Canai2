package org.tubalabs.canai.board.memories;

import com.fasterxml.jackson.dataformat.yaml.YAMLMapper;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import org.tubalabs.canai.board.knowledge.KnowledgeVersion;
import org.tubalabs.canai.board.knowledge.LessonDbo;
import org.tubalabs.canai.tools.RepositoryFiles;
import org.tubalabs.canai.tools.RepositoryYaml;

/** Resume interrupted writes only for the reviewed entries that still need changing. */
record CategoryRemovalFiles(RepositoryFiles files, Path journal, MemoryFiles products) {
  private static final YAMLMapper YAML = RepositoryYaml.builder().build();

  void prepare(CategoryRemovalDbo plan) throws IOException {
    if (files.regular(journal)) {
      throw new IOException("Refresh the board to finish the previous category removal.");
    }
    files.writeText(journal, YAML.writeValueAsString(plan));
  }

  boolean recover(MemoryCache cache) throws IOException {
    if (!files.regular(journal)) {
      return false;
    }
    final CategoryRemovalDbo plan = YAML.readValue(files.text(journal), CategoryRemovalDbo.class);
    final CategoryContents remaining = CategoryContents.from(cache, plan.category());
    apply(cache, remaining, plan.destination(), validate(cache, remaining, plan));
    Files.delete(journal);
    return true;
  }

  Set<String> validate(MemoryCache cache, CategoryContents remaining, CategoryRemovalDbo plan)
      throws IOException {
    final KnowledgeVersion approved = KnowledgeVersion.read(products.root(), plan.version());
    final Set<String> keys = CategoryContents.keys(approved.aliases(), plan.category());
    if (approved.aliases().primary(plan.category())
        .filter(id -> remaining.id() != null && !id.equals(remaining.id())).isPresent()
        || !approved.categories().contains(plan.category())
        || !keys.containsAll(remaining.aliases())
        || keys.stream().map(cache.aliases()::canonical).map(MemoryCategoryName::key)
            .anyMatch(target -> !keys.contains(target))
        || plan.destination().map(cache.aliases()::canonical).map(MemoryCategoryName::key)
            .filter(keys::contains).isPresent()
        || !unchanged(plan, remaining, approved)) {
      throw new IOException("Conflicting edits during category removal. Inspect the journal.");
    }
    return keys;
  }

  private static boolean unchanged(CategoryRemovalDbo plan, CategoryContents remaining,
      KnowledgeVersion approved) {
    return !remaining.ambiguous()
        && (remaining.color() == null || plan.color().equals(Optional.of(remaining.color())))
        && (remaining.instructions().isEmpty()
            || remaining.instructionRevision().equals(plan.instructionRevision()))
        && remaining.products().stream().allMatch(item ->
            item.equals(approved.snapshot().products().get(item.entryId())))
        && remaining.lessons().stream().allMatch(item ->
            item.equals(approved.snapshot().lessons().get(item.entryId())));
  }

  void apply(MemoryCache cache, CategoryContents remaining, Optional<String> destination,
      Set<String> keys) throws IOException {
    final List<String> names = destination.map(MemoryCategoryName::require)
        .map(cache.aliases()::reference).stream().toList();
    final LessonFiles lessons = new LessonFiles(products.root());
    for (final LessonDbo lesson : remaining.lessons()) {
      final LessonDbo result = destination.isEmpty() ? lesson : lesson.toBuilder()
          .categories(names).revision(UUID.randomUUID()).build();
      lessons.save(result, cache.lessons().base(lesson.entryId()), destination.isEmpty());
    }
    for (final MemoryDbo product : remaining.products()) {
      final Path file = products.path(product.memoryId());
      if (destination.isPresent()) {
        products.save(file, product.toBuilder().category(names).build());
      } else {
        products.delete(file);
      }
    }
    clear(cache, remaining, keys, null);
  }

  void clear(MemoryCache cache, CategoryContents remaining, Set<String> keys, UUID survivor)
      throws IOException {
    final List<String> retained = cache.savedCategories().stream()
        .filter(name -> !keys.contains(MemoryCategoryName.key(name))).toList();
    if (!retained.equals(cache.savedCategories())) {
      products.saveCategories(cache.aliases().references(retained));
    }
    final CategoryInstructionFiles instructions = products.instructions();
    final CategoryColorFiles colors = products.colors();
    for (final String key : keys) {
      instructions.clear(key);
      colors.clear(key);
      instructions.merges().clear(key);
    }
    if (remaining.id() != null) {
      final String key = MemoryCategoryName.key(remaining.id().toString());
      instructions.clear(key);
      colors.clear(key);
      products.registry().retire(cache.aliases(), remaining.id(), survivor);
    }
  }
}
