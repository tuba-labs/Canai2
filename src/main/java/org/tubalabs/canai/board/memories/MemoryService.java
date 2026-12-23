package org.tubalabs.canai.board.memories;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import org.tubalabs.canai.board.CardTint;
import org.tubalabs.canai.board.knowledge.KnowledgeVersion;
import org.tubalabs.canai.board.ticket.persistence.TicketGitRepoStorage;

/** Product knowledge and compatibility access for existing memory links. */
public interface MemoryService {

  static MemoryService products(Path board) throws IOException {
    return new RepositoryMemoryService(MemoryFiles.products(board));
  }

  default Optional<MemoryDbo> find(UUID id) {
    return getMemories().stream().filter(product -> product.entryId().equals(id)).findFirst();
  }

  default MemoryDbo preview(UUID id, String revision, String body) {
    final MemoryDbo saved = find(id).orElseThrow(
        () -> new MemoryReviewConflict("This entry is unavailable."));
    if (!saved.revision().equals(revision)) {
      throw new MemoryReviewConflict("The saved entry changed. Review the current version.");
    }
    if (body.isBlank()) {
      throw new IllegalArgumentException("Enter the entry text.");
    }
    return MemoryDbo.preview(body);
  }

  default MemoryDbo createProduct(String summary, List<String> categories, String body) {
    final UUID id = UUID.randomUUID();
    final MemoryDbo product = MemoryDbo.draft(id + ".md", categories, summary, body)
        .toBuilder().entryId(id).build();
    saveMemory(product);
    return aliases().product(product);
  }

  default void rename(UUID id, String summary) {
    final MemoryDbo current = find(id).orElseThrow();
    saveReviewed(current.toBuilder().memorySummary(summary).build(), current.revision());
  }

  /** Loads the approved catalog with support for legacy files. */
  static MemoryService open(Path sourceCheckout) throws IOException {
    return new RepositoryMemoryService(new MemoryFiles(sourceCheckout));
  }

  /**
   * Saves an entry and derives its type and any missing summary from its content.
   *
   * @throws UncheckedIOException if the entry could not be written
   */
  void saveMemory(MemoryDbo memoryDbo);

  Optional<MemoryDbo> find(String filename);

  /** Publishes a reviewed value against the saved revision, or an empty revision for a new file. */
  void saveReviewed(MemoryDbo memory, String expectedRevision);

  Set<MemoryDbo> getMemories();

  Optional<String> repositoryPath(String memoryId);

  Set<MemoryDbo> getMemoriesByCategory(List<String> memoryCategory);

  /**
   * Removes the entry with this filename.
   *
   * @throws UncheckedIOException if the entry could not be deleted
   */
  void deleteMemory(MemoryDbo memory);

  List<String> listCategories();

  default CategoryAliases aliases() {
    return CategoryAliases.NONE;
  }

  default Optional<List<String>> displayCategories() {
    return Optional.of(listCategories());
  }

  MemorySuggestionService suggestions(Path board) throws IOException;

  KnowledgeVersion current() throws IOException;

  /** Creates a board category or returns the existing category with a matching name. */
  default String createCategory(String name) throws IOException {
    return createOrFindCategory(name).name();
  }

  CategoryCreation createOrFindCategory(String name) throws IOException;

  /** Returns each selected category once in catalog key order, with empty Markdown by default. */
  List<CategoryInstructionsDbo> categoryInstructions(List<String> selected);

  /** Board card defaults indexed by normalized category key. */
  Map<String, CardTint> categoryColors();

  String renameCategory(UUID id, String expected, String name) throws IOException;

  void saveCategory(String category, String revision, String expectedColor, String markdown,
      String color) throws IOException;

  /** Resume interrupted category merges when the board ticket store is ready. */
  void attachTickets(TicketGitRepoStorage tickets) throws IOException;

  /** Retire the source name without changing the destination's instructions or color. */
  void mergeCategory(String category, String revision, String expectedColor, String destination)
      throws IOException;

  void saveCategoryColor(String category, Optional<CardTint> color, Optional<CardTint> expected)
      throws IOException;

  void saveCategoryInstructions(String category, String markdown, String expectedRevision)
      throws IOException;

  /** Prevent stale writes until the entire checkout has been successfully reloaded. */
  void invalidate();

  boolean refreshRequired();

  /** Reloads the catalog after an external change to the board checkout. */
  void refresh() throws IOException;

  void refreshProducts() throws IOException;

  void refreshCategories() throws IOException;
}
