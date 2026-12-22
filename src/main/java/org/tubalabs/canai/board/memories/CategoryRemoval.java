package org.tubalabs.canai.board.memories;

import java.io.IOException;
import java.util.List;
import java.util.Optional;
import org.tubalabs.canai.board.ticket.persistence.TicketGitRepoStorage;

/** Keep board synchronization and competing catalog edits outside the reviewed operation. */
public final class CategoryRemoval {
  private final TicketGitRepoStorage tickets;
  private final RepositoryMemoryService catalog;

  public CategoryRemoval(TicketGitRepoStorage tickets, MemoryService products) {
    this.tickets = tickets;
    catalog = RepositoryMemoryService.forCheckout(products, tickets.checkout());
  }

  public CategoryContents review(String name) {
    final MemoryCache cache = catalog.cache();
    if (!cache.categories().contains(name)) {
      throw new MemoryReviewConflict("Category unavailable. Reopen the category list.");
    }
    return CategoryContents.from(cache, name);
  }

  public Optional<String> remove(String name, String revision, Optional<String> destination)
      throws IOException {
    synchronized (catalog) {
      catalog.requireWritable();
      if (!tickets.checkpoint(() -> {
        catalog.refresh();
        final CategoryContents reviewed = review(name);
        if (!reviewed.revision().equals(revision)) {
          throw new MemoryReviewConflict("The category changed. Review its contents again.");
        }
        if (reviewed.ambiguous()) {
          throw new MemoryReviewConflict("Assign each entry to one category before deleting.");
        }
        final Optional<String> target = destination.map(input -> target(reviewed, input));
        catalog.removeCategory(reviewed, target);
        return true;
      })) {
        throw new MemoryReviewConflict("The board is busy. Try again.");
      }
      return destination.map(this::resolve);
    }
  }

  private String target(CategoryContents reviewed, String input) {
    final String target = resolve(input);
    if (target.equals(reviewed.name())) {
      throw new IllegalArgumentException("Choose a different category.");
    }
    if (reviewed.empty()) {
      throw new IllegalArgumentException("This category has no entries to move.");
    }
    return target;
  }

  private String resolve(String input) {
    final String name = catalog.aliases().canonical(MemoryCategoryName.normalize(input));
    final String key = MemoryCategoryName.key(name);
    final List<String> categories = catalog.listCategories();
    return categories.stream().filter(item -> MemoryCategoryName.key(item).equals(key))
        .findFirst().orElse(name);
  }
}
