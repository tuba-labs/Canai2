package org.tubalabs.canai.board.memories;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Path;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.TreeMap;
import java.util.UUID;
import java.util.stream.Stream;
import org.tubalabs.canai.board.CardTint;
import org.tubalabs.canai.board.knowledge.KnowledgeVersion;
import org.tubalabs.canai.board.knowledge.usage.KnowledgeStatistics;
import org.tubalabs.canai.board.ticket.persistence.TicketGitRepoStorage;
import org.tubalabs.canai.board.ticket.persistence.TicketGitRepoStorage.CategoryUsage;

/** Serializes catalog writes. Review writers take the review monitor before this monitor. */
final class RepositoryMemoryService implements MemoryService {
  private final CategoryInstructionFiles instructionFiles;
  private volatile MemoryFiles files;
  private MemorySuggestionFiles suggestions;
  private RepositoryMemorySuggestionService reviews;
  private volatile MemoryCache cache;
  private KnowledgeVersion version;
  private TicketGitRepoStorage tickets;
  private volatile boolean refreshRequired;

  RepositoryMemoryService(MemoryFiles files) throws IOException {
    this.files = files;
    instructionFiles = files.instructions();
    suggestions = new MemorySuggestionFiles(files.root());
    refresh();
  }

  @Override
  public synchronized MemorySuggestionService suggestions(Path board) throws IOException {
    if (!suggestions.at(board) && (reviews != null || files.products())) {
      throw new IllegalArgumentException("The review queue belongs to another board.");
    }
    if (reviews == null) {
      // Legacy callers can keep the review queue outside the product checkout.
      if (!suggestions.at(board)) {
        suggestions = new MemorySuggestionFiles(board);
        refresh();
      }
      reviews = new RepositoryMemorySuggestionService(suggestions, this,
          new LessonService(files.root(), this));
    }
    return reviews;
  }

  static RepositoryMemoryService forCheckout(MemoryService service, Path checkout) {
    if (service instanceof RepositoryMemoryService repository
        && repository.files.root().equals(checkout.toAbsolutePath().normalize())) {
      return repository;
    }
    throw new IllegalArgumentException("The Lesson catalog belongs to another board.");
  }

  MemoryCache cache() {
    return cache;
  }

  void requireWritable() throws IOException {
    if (refreshRequired) {
      throw new IOException("Refresh board knowledge before saving changes.");
    }
  }

  void publish(MemoryCache updated) {
    if (version != null && (!version.snapshot().equals(updated.snapshot())
        || !version.categories().equals(updated.categories())
        || !version.aliases().equals(updated.aliases())
        || !version.origins().equals(updated.origins()))) {
      version = null;
    }
    if (cache != null && !cache.snapshot().equals(updated.snapshot())) {
      KnowledgeStatistics.retainChanges(files.root(), cache.snapshot(), updated.snapshot());
    }
    cache = updated;
  }

  @Override
  public synchronized KnowledgeVersion current() throws IOException {
    if (version == null) {
      version = KnowledgeVersion.capture(files.root(), cache.snapshot(), cache.categories(),
          cache.origins(), cache.aliases());
    }
    return version;
  }

  @Override
  public synchronized void invalidate() {
    refreshRequired = true;
  }

  @Override
  public boolean refreshRequired() {
    return refreshRequired;
  }

  @Override
  public synchronized void refresh() throws IOException {
    reload(List.of());
  }

  @Override
  public synchronized void refreshProducts() throws IOException {
    requireWritable();
    final MemoryFiles staged = files.fresh();
    final Map<Path, MemoryDbo> entries = staged.load();
    if (!entries.equals(cache.memories())) {
      // Check for an interrupted acceptance before exposing externally changed products.
      final ReviewCache saved = suggestions.load(cache.publications());
      saved.pending().stream().flatMap(item -> item.publication().stream())
          .filter(item -> !item.revision().equals(item.result().revision()))
          .map(MemorySuggestionDbo.Publication::result)
          .forEach(item -> entries.remove(staged.path(item.memoryId()), item));
    }
    final CategoryAliases aliases = staged.instructions().merges().load();
    if (!aliases.equals(cache.aliases())) {
      refresh();
      return;
    }
    final MemoryCache updated = cache.toBuilder().memories(entries)
        .savedCategories(staged.loadCategories()).instructions(staged.instructions().load())
        .colors(staged.colors().load()).build();
    files = staged;
    publish(updated);
  }

  @Override
  public synchronized void refreshCategories() throws IOException {
    requireWritable();
    final KnowledgeFiles knowledge = suggestions.knowledge();
    if (!knowledge.publications(true).equals(cache.publications())) {
      refresh();
      return;
    }
    publish(cache.toBuilder().lessons(knowledge.lessons(cache.publications())).build());
  }

  synchronized void refreshReviews() throws IOException {
    requireWritable();
    if (!suggestions.knowledge().publications(true).equals(cache.publications())) {
      refresh();
      return;
    }
    final ReviewCache saved = suggestions.load(cache.publications());
    if (!saved.history().equals(cache.reviews().history())) {
      // A review decision may have committed a product in the same operation.
      refresh();
      return;
    }
    publish(cache.toBuilder().reviews(saved).build());
  }

  void reload(List<KnowledgePublicationDbo> recovered) throws IOException {
    refreshRequired = true;
    final MemoryFiles staged = files.fresh();
    final MemoryCache loaded = new CatalogLoader(staged, suggestions).load(recovered);
    files = staged;
    publish(loaded);
    final Optional<CategoryMergeDbo> pending = instructionFiles.merges().pending();
    if (pending.isEmpty()) {
      refreshRequired = false;
    } else if (tickets != null) {
      tickets.reviewCategories(usage -> finishMerge(pending.orElseThrow(), usage, true));
    }
  }

  @Override
  public synchronized void attachTickets(TicketGitRepoStorage store) throws IOException {
    forCheckout(this, store.checkout());
    tickets = store;
    if (refreshRequired && instructionFiles.merges().pending().isPresent()) {
      refresh();
    }
  }

  @Override
  public Optional<MemoryDbo> find(String memoryId) {
    return find(cache, memoryId);
  }

  @Override
  public Optional<MemoryDbo> find(UUID id) {
    return cache.entry(id.toString());
  }

  Optional<MemoryDbo> find(MemoryCache published, String memoryId) {
    return published.find(files.path(memoryId)).or(() -> published.entry(memoryId));
  }

  @Override
  public synchronized void saveMemory(MemoryDbo input) {
    final Path file = files.path(input.memoryId());
    final String filename = cache.find(file).map(MemoryDbo::memoryId).orElse(input.memoryId());
    final MemoryDbo prepared = aliases().product(MemoryFile.prepare(input, filename));
    final MemoryDbo memory = cache.find(file).map(existing -> prepared.toBuilder()
        .entryId(existing.entryId()).build()).orElse(prepared);
    try {
      requireWritable();
      final MemoryCache updated = cache.with(file, Optional.of(memory));
      files.save(file.resolveSibling(memory.memoryId()), memory);
      publish(updated);
    } catch (final IOException e) {
      throw new UncheckedIOException("Could not save entry " + filename, e);
    }
  }

  @Override
  public synchronized void saveReviewed(MemoryDbo input, String expectedRevision) {
    publish(writeReviewed(input, expectedRevision));
  }

  /** Approval publishes this candidate together with its decision after both writes succeed. */
  MemoryCache writeReviewed(MemoryDbo input, String expectedRevision) {
    final Path file = files.path(input.memoryId());
    try {
      requireWritable();
      final Optional<MemoryDbo> saved = files.find(file).map(aliases()::product);
      final String filename = saved.map(MemoryDbo::memoryId).orElse(input.memoryId());
      final MemoryDbo result = aliases().product(MemoryFile.prepare(input, filename));
      final MemoryCache updated = cache.with(file, Optional.of(result));
      if (saved.filter(result::equals).isEmpty()) {
        if (!saved.map(MemoryDbo::revision).orElse("").equals(expectedRevision)) {
          publish(cache.with(file, saved));
          throw new MemoryReviewConflict("The saved entry changed. Review the current version.");
        }
        files.save(file.resolveSibling(filename), result);
      }
      return updated;
    } catch (final IOException e) {
      throw new UncheckedIOException("Could not save entry " + input.memoryId(), e);
    }
  }

  @Override
  public Set<MemoryDbo> getMemories() {
    return cache.all();
  }

  @Override
  public synchronized Optional<String> repositoryPath(String memoryId) {
    return cache.find(files.path(memoryId)).flatMap(item -> files.relativePath(item.memoryId()));
  }

  @Override
  public Set<MemoryDbo> getMemoriesByCategory(List<String> memoryCategory) {
    return cache.byCategory(memoryCategory);
  }

  @Override
  public synchronized void deleteMemory(MemoryDbo memory) {
    final Path file = files.path(memory.memoryId());
    try {
      requireWritable();
      files.delete(file);
    } catch (final IOException e) {
      throw new UncheckedIOException("Could not delete entry " + memory.memoryId(), e);
    }
    publish(cache.with(file, Optional.empty()));
  }

  @Override
  public CategoryAliases aliases() {
    return cache.aliases();
  }

  synchronized void consolidate(CategoryMergeDbo approval, List<CategoryUsage> usage)
      throws IOException {
    requireWritable();
    final String key = MemoryCategoryName.key(approval.retired().category());
    final CardTint color = cache.colors().get(key);
    final CategoryMergeDbo plan = approval.toBuilder().version(current().revision())
        .retiredColor(color == null ? "" : color.rgb()).build();
    finishMerge(plan, usage, false);
  }

  private void finishMerge(CategoryMergeDbo plan, List<CategoryUsage> usage, boolean recovery)
      throws IOException {
    final CategoryTransfer transfer = new CategoryTransfer(files, cache, plan);
    transfer.apply(tickets, usage, () -> {
      if (!recovery) {
        instructionFiles.merges().prepare(plan);
      }
      invalidate();
      return true;
    });
    refresh();
    LessonService.invalidateOthers(this, files.root());
  }

  synchronized void removeCategory(CategoryContents reviewed, Optional<String> destination)
      throws IOException {
    requireWritable();
    final CategoryRemovalDbo plan = new CategoryRemovalDbo(reviewed.name(), destination,
        current().revision(), reviewed.instructionRevision(),
        Optional.ofNullable(reviewed.color()));
    files.removals().prepare(plan);
    refresh();
    LessonService.invalidateOthers(this, files.root());
  }

  @Override
  public List<String> listCategories() {
    return cache.categories();
  }

  @Override
  public List<CategoryInstructionsDbo> categoryInstructions(List<String> selected) {
    final MemoryCache current = cache;
    final Map<String, CategoryInstructionsDbo> instructions = current.instructions();
    final Map<String, CategoryInstructionsDbo> result = new TreeMap<>();
    for (final String name : current.aliases().selection(selected)) {
      final String key = MemoryCategoryName.key(name);
      result.putIfAbsent(key, instructions.getOrDefault(key,
          new CategoryInstructionsDbo(name, "")));
    }
    return List.copyOf(result.values());
  }

  @Override
  public Map<String, CardTint> categoryColors() {
    return cache.colors();
  }

  @Override
  public synchronized void saveCategory(String category, String revision, String expectedColor,
      String markdown, String color) throws IOException {
    final CategoryInstructionsDbo current = reviewedCategory(category, revision, expectedColor);
    final CategoryEditDbo edit = new CategoryEditDbo(current, markdown, expectedColor,
        CardTint.fromRgb(color).map(CardTint::rgb).orElse(""));
    invalidate();
    instructionFiles.edits().prepare(edit);
    refresh();
  }

  @Override
  public synchronized void mergeCategory(String category, String revision, String expectedColor,
      String destination) throws IOException {
    final CategoryInstructionsDbo retired = reviewedCategory(category, revision, expectedColor);
    if (!listCategories().contains(destination)) {
      throw new MemoryReviewConflict("Choose an existing category. Reload the category list.");
    }
    final CategoryInstructionsDbo survivor = categoryInstructions(List.of(destination)).getFirst();
    if (tickets == null) {
      throw new IOException("Open the board ticket store before merging categories.");
    }
    final CategoryMergeDbo plan = new CategoryMergeDbo(retired, survivor, survivor.markdown());
    tickets.reviewCategories(usage -> consolidate(plan, usage));
  }

  private CategoryInstructionsDbo reviewedCategory(String category, String revision,
      String expectedColor) throws IOException {
    requireWritable();
    refresh();
    final String key = MemoryCategoryName.key(category);
    final CategoryInstructionsDbo current = cache.instructions().getOrDefault(key,
        new CategoryInstructionsDbo(category, ""));
    final String rgb = Optional.ofNullable(cache.colors().get(key)).map(CardTint::rgb).orElse("");
    if (!listCategories().contains(category) || !revision.equals(current.revision())
        || !expectedColor.equals(rgb)) {
      throw new MemoryReviewConflict(
          "Category changed. Compare your draft with the saved values before trying again.");
    }
    return current;
  }

  @Override
  public synchronized void saveCategoryColor(String category, Optional<CardTint> color,
      Optional<CardTint> expected) throws IOException {
    requireWritable();
    final String key = MemoryCategoryName.key(category);
    if (!listCategories().contains(category)
        || !expected.equals(Optional.ofNullable(cache.colors().get(key)))) {
      throw new MemoryReviewConflict("Category or color changed. Reload before saving.");
    }
    final Map<String, CardTint> colors = new HashMap<>(cache.colors());
    if (color.isPresent()) {
      files.colors().save(new CategoryColorDbo(category, color.get()));
      colors.put(key, color.get());
    } else {
      files.colors().clear(key);
      colors.remove(key);
    }
    publish(cache.toBuilder().colors(colors).build());
  }

  @Override
  public synchronized void saveCategoryInstructions(String category, String markdown,
      String expectedRevision) throws IOException {
    requireWritable();
    if (!listCategories().contains(category)) {
      throw new MemoryReviewConflict("Category unavailable. Reopen the category list.");
    }
    final Map<String, CategoryInstructionsDbo> instructions = new HashMap<>(cache.instructions());
    final String key = MemoryCategoryName.key(category);
    final CategoryInstructionsDbo current = instructions.getOrDefault(key,
        new CategoryInstructionsDbo(category, ""));
    if (!current.revision().equals(expectedRevision)) {
      throw new MemoryReviewConflict("Category instructions changed. Reload before saving.");
    }
    if (markdown.isBlank()) {
      instructionFiles.clear(key);
      instructions.remove(key);
    } else {
      final CategoryInstructionsDbo entry = new CategoryInstructionsDbo(
          MemoryCategoryName.require(category), markdown);
      instructionFiles.save(entry);
      instructions.put(key, entry);
    }
    publish(cache.toBuilder().instructions(instructions).build());
  }

  @Override
  public synchronized CategoryCreation createOrFindCategory(String input) throws IOException {
    requireWritable();
    final String name = aliases().canonical(MemoryCategoryName.normalize(input));
    final String key = MemoryCategoryName.key(name);
    final Optional<String> existing = listCategories().stream()
        .filter(category -> MemoryCategoryName.key(category).equals(key)).findFirst();
    if (existing.isPresent()) {
      return new CategoryCreation(existing.get(), false);
    }
    final List<String> added = Stream.concat(cache.savedCategories().stream(), Stream.of(name))
        .sorted().toList();
    files.saveCategories(added);
    publish(cache.toBuilder().savedCategories(added).build());
    return new CategoryCreation(name, true);
  }
}
