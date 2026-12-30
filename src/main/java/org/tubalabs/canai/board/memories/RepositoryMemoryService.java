package org.tubalabs.canai.board.memories;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Path;
import java.util.HashMap;
import java.util.HashSet;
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
        || !version.aliases().equals(updated.aliases().visible(updated.categories()))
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
          cache.origins(), cache.aliases().visible(cache.categories()));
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
    final MemoryCache products = new CatalogLoader(staged, suggestions)
        .read(LessonCache.load(List.of(), List.of()), cache.publications(),
            suggestions.load(cache.publications()));
    if (changedIdentities(products.aliases())) {
      refresh();
      return;
    }
    files = staged;
    publish(products.toBuilder().lessons(cache.lessons()).reviews(cache.reviews()).build());
  }

  private boolean changedIdentities(CategoryAliases index) {
    return !index.targets().equals(aliases().targets())
        || !index.byId().entrySet().containsAll(aliases().byId().entrySet());
  }

  @Override
  public synchronized void refreshCategories() throws IOException {
    requireWritable();
    final KnowledgeFiles knowledge = suggestions.knowledge();
    final CategoryAliases index = files.registry().load(instructionFiles.merges().load());
    if (changedIdentities(index) || !knowledge.publications(true).equals(cache.publications())) {
      refresh();
      return;
    }
    final LessonCache lessons = knowledge.lessons(cache.publications());
    if (files.products() && lessons.list().stream().flatMap(lesson -> lesson.categories().stream())
        .anyMatch(name -> !index.byId().containsKey(name))) {
      refresh();
      return;
    }
    publish(cache.toBuilder().aliases(index).lessons(lessons).build());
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
    if (tickets != store && files.products() && !aliases().ids().isEmpty()) {
      files.registry().migrateTickets(store);
    }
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

  /** Check both files for decisions which bypass the revision check in writeReviewed. */
  void requireCurrentReview(MemorySuggestionDbo item) throws IOException {
    final String key = item.proposal().filename();
    final Optional<MemoryDbo> cached = find(key);
    final Path file = files.path(cached.map(MemoryDbo::memoryId).orElse(key));
    if (!suggestions.current(item)
        || !item.asLesson() && !cached.equals(files.find(file).map(aliases()::product))) {
      refresh();
      throw new MemoryReviewConflict("This proposal or its target changed. Refresh the review.");
    }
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
      final CategoryAliases index = allocate(memory.category());
      final MemoryDbo stored = memory.toBuilder().category(index.references(memory.category()))
          .build();
      final MemoryCache updated = cache.toBuilder().aliases(index).build()
          .with(file, Optional.of(memory));
      files.save(file.resolveSibling(memory.memoryId()), stored);
      publish(updated);
    } catch (final IOException e) {
      throw new UncheckedIOException("Could not save entry " + filename, e);
    }
  }

  @Override
  public synchronized void rename(UUID id, String summary) {
    // Preserve the exact stored category references, including legacy assignments.
    final MemoryDbo current = find(id).orElseThrow();
    final Path file = files.path(current.memoryId());
    try {
      requireWritable();
      final Optional<MemoryDbo> saved = files.find(file);
      final Optional<MemoryDbo> visible = saved.map(aliases()::product);
      if (visible.filter(current::equals).isEmpty()) {
        publish(cache.with(file, visible));
        throw new MemoryReviewConflict("The saved entry changed. Review it again.");
      }
      if (!current.memorySummary().equals(summary)) {
        files.save(file, saved.orElseThrow().toBuilder().memorySummary(summary).build());
        publish(cache.with(file, Optional.of(current.toBuilder().memorySummary(summary).build())));
      }
    } catch (final IOException e) {
      throw new UncheckedIOException("Could not save the summary.", e);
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
      if (saved.filter(result::equals).isEmpty()) {
        if (!saved.map(MemoryDbo::revision).orElse("").equals(expectedRevision)) {
          publish(cache.with(file, saved));
          throw new MemoryReviewConflict("The saved entry changed. Review the current version.");
        }
        final CategoryAliases index = allocate(result.category());
        files.save(file.resolveSibling(filename),
            result.toBuilder().category(index.references(result.category())).build());
        return cache.toBuilder().aliases(index).build().with(file, Optional.of(result));
      }
      return cache.with(file, Optional.of(result));
    } catch (final IOException e) {
      throw new UncheckedIOException("Could not save entry " + input.memoryId(), e);
    }
  }

  /** Stage newly inferred identities without exposing uncommitted knowledge. */
  CategoryAliases allocate(List<String> categories) throws IOException {
    if (!files.products() || categories.stream().allMatch(name -> aliases().primary(name)
        .isPresent())) {
      return aliases();
    }
    final CategoryRegistry registry = files.registry();
    final CategoryAliases edges = instructionFiles.merges().load();
    final CategoryAliases existing = registry.load(edges);
    if (changedIdentities(existing)) {
      throw new MemoryReviewConflict("Categories changed. Refresh before saving.");
    }
    final Set<String> seen = new HashSet<>();
    for (final String name : categories) {
      if (existing.primary(name).isEmpty() && seen.add(MemoryCategoryName.key(name))) {
        registry.create(name);
      }
    }
    return registry.load(edges);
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

  /** Readers see the removal, history and pending replacements in one catalog generation. */
  void finishReview(MemorySuggestionDbo closed, ReviewCache reviews) throws IOException {
    final MemorySuggestionDbo.Decision decision = closed.decision().orElseThrow();
    final MemoryCache updated = cache.toBuilder().reviews(reviews).build();
    if (!decision.deleted()) {
      suggestions.save(closed);
      publish(updated);
      return;
    }
    final Path file = files.path(decision.previous().orElseThrow().memoryId());
    final MemoryCache removed = updated.with(file, Optional.empty());
    refreshRequired = true;
    try {
      suggestions.prepareDeletion(closed);
      files.delete(file);
      suggestions.finishDeletion(closed);
      publish(removed);
      refreshRequired = false;
    } finally {
      if (refreshRequired) {
        refresh();
      }
    }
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
    final CategoryInstructionsDbo target = new CategoryInstructionsDbo(
        aliases().reference(category), current.markdown());
    final CategoryEditDbo edit = new CategoryEditDbo(target, markdown, expectedColor,
        CardTint.fromRgb(color).map(CardTint::rgb).orElse(""));
    invalidate();
    instructionFiles.edits().prepare(edit);
    refresh();
  }

  @Override
  public synchronized void mergeCategory(String category, String revision, String expectedColor,
      String destination) throws IOException {
    final String target = aliases().reference(destination);
    final CategoryInstructionsDbo retired = reviewedCategory(category, revision, expectedColor);
    if (!listCategories().contains(destination)
        || !target.equals(aliases().reference(destination))) {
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
    refreshCategory(category);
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

  private void refreshCategory(String category) throws IOException {
    requireWritable();
    final String reference = aliases().reference(category);
    refresh();
    if (!reference.equals(aliases().reference(category))) {
      throw new MemoryReviewConflict("Category changed. Reopen the category editor.");
    }
  }

  @Override
  public synchronized void saveCategoryColor(String category, Optional<CardTint> color,
      Optional<CardTint> expected) throws IOException {
    refreshCategory(category);
    final String key = MemoryCategoryName.key(category);
    if (!listCategories().contains(category)
        || !expected.equals(Optional.ofNullable(cache.colors().get(key)))) {
      throw new MemoryReviewConflict("Category or color changed. Reload before saving.");
    }
    final Map<String, CardTint> colors = new HashMap<>(cache.colors());
    if (color.isPresent()) {
      files.colors().save(new CategoryColorDbo(aliases().reference(category), color.get()));
      colors.put(key, color.get());
    } else {
      files.colors().clear(MemoryCategoryName.key(aliases().reference(category)));
      colors.remove(key);
    }
    publish(cache.toBuilder().colors(colors).build());
  }

  @Override
  public synchronized void saveCategoryInstructions(String category, String markdown,
      String expectedRevision) throws IOException {
    refreshCategory(category);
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
      instructionFiles.clear(MemoryCategoryName.key(aliases().reference(category)));
      instructions.remove(key);
    } else {
      final CategoryInstructionsDbo entry = new CategoryInstructionsDbo(
          MemoryCategoryName.require(category), markdown);
      instructionFiles.save(new CategoryInstructionsDbo(aliases().reference(category), markdown));
      instructions.put(key, entry);
    }
    publish(cache.toBuilder().instructions(instructions).build());
  }

  @Override
  public synchronized String renameCategory(UUID id, String expected, String input)
      throws IOException {
    requireWritable();
    final String name = MemoryCategoryName.normalize(input);
    refresh();
    aliases().requireCurrent(expected, id);
    if (!listCategories().contains(expected)) {
      throw new MemoryReviewConflict("Category unavailable. Reload the list.");
    }
    if (!MemoryCategoryName.key(expected).equals(MemoryCategoryName.key(name))
        && aliases().primary(name).isPresent()) {
      throw new MemoryReviewConflict(
          "That name is already a category or an alias. Choose a different name.");
    }
    final CategoryDbo category = aliases().byId().get(id.toString());
    invalidate();
    files.registry().save(category.toBuilder().name(name).build());
    refresh();
    LessonService.invalidateOthers(this, files.root());
    return name;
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
    final CategoryAliases index = allocate(added);
    files.saveCategories(index.references(added));
    publish(cache.toBuilder().aliases(index).savedCategories(added).build());
    return new CategoryCreation(name, true);
  }
}
