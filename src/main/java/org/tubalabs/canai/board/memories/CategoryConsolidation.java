package org.tubalabs.canai.board.memories;

import java.io.IOException;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.function.Function;
import java.util.stream.Collectors;
import org.tubalabs.canai.board.categories.CategoryInventory;
import org.tubalabs.canai.board.categories.CategoryProposalDbo;
import org.tubalabs.canai.board.categories.CategoryProposalFiles;
import org.tubalabs.canai.board.categories.CategoryReview;
import org.tubalabs.canai.board.categories.CategoryScan;
import org.tubalabs.canai.board.ticket.persistence.TicketGitRepoStorage;

/** Serializes decisions with catalog writes and board synchronization, never with model calls. */
public final class CategoryConsolidation {
  private final TicketGitRepoStorage tickets;
  private final RepositoryMemoryService catalog;
  private final CategoryProposalFiles proposals;

  public CategoryConsolidation(TicketGitRepoStorage tickets, MemoryService products)
      throws IOException {
    this.tickets = tickets;
    catalog = RepositoryMemoryService.forCheckout(products, tickets.checkout());
    catalog.attachTickets(tickets);
    proposals = new CategoryProposalFiles(tickets.checkout());
  }

  public CategoryScan scan() throws IOException {
    final CategoryInventory inventory;
    synchronized (catalog) {
      catalog.requireWritable();
      inventory = new CategoryInventory(catalog, catalog.cache().lessons().list());
    }
    // Ticket workers can acquire the catalog monitor while holding their ticket lock.
    return inventory.scan(tickets);
  }

  public List<CategoryReview> pending() throws IOException {
    final List<CategoryProposalDbo> open;
    synchronized (catalog) {
      open = proposals.list().stream()
          .filter(item -> !item.rejected() && catalog.listCategories().contains(item.recommended())
              && catalog.listCategories().contains(item.other())).toList();
    }
    return open.isEmpty() ? List.of() : scan().pending(open);
  }

  public int suggest(List<CategoryReview> results) throws IOException {
    if (results.isEmpty()) {
      return 0;
    }
    final List<CategoryProposalDbo> candidates = results.stream().map(CategoryReview::proposal)
        .toList();
    final List<CategoryReview> current = scan().pending(candidates);
    if (current.size() != results.size()) {
      throw changed();
    }
    synchronized (catalog) {
      catalog.requireWritable();
      final Map<String, CategoryProposalDbo> existing = proposals.list().stream()
          .collect(Collectors.toMap(CategoryProposalDbo::evidence, Function.identity()));
      int added = 0;
      for (final CategoryReview review : current) {
        final CategoryProposalDbo item = review.proposal();
        final CategoryProposalDbo saved = existing.get(item.evidence());
        if (saved == null || (!saved.rejected() && !saved.revision().equals(item.revision()))) {
          proposals.save(item);
          existing.put(item.evidence(), item);
          added++;
        }
      }
      return added;
    }
  }

  public void reject(UUID id) throws IOException {
    decide(id, Optional.empty(), "");
  }

  public void approve(UUID id, String survivor, String resolution) throws IOException {
    decide(id, Optional.of(survivor), resolution);
  }

  private void decide(UUID id, Optional<String> survivor, String resolution) throws IOException {
    synchronized (catalog) {
      catalog.requireWritable();
      catalog.refresh();
      final CategoryProposalDbo proposal = proposals.list().stream()
          .filter(item -> !item.rejected() && item.id().equals(id)).findFirst()
          .orElseThrow(CategoryConsolidation::changed);
      final CategoryInventory inventory = new CategoryInventory(catalog,
          catalog.cache().lessons().list());
      tickets.reviewCategories(usage -> {
        final CategoryReview review = inventory.scan(usage).pending(List.of(proposal)).stream()
            .findFirst().orElseThrow(CategoryConsolidation::changed);
        if (survivor.isEmpty()) {
          proposals.save(review.proposal().toBuilder().rejected(true).build());
        } else {
          final CategoryInstructionsDbo keep = review.survivor(survivor.orElseThrow());
          final CategoryInstructionsDbo retire = keep.equals(review.recommended().document())
              ? review.other().document() : review.recommended().document();
          catalog.consolidate(new CategoryMergeDbo(retire, keep, review.result(resolution)),
              usage);
        }
      });
    }
  }

  private static MemoryReviewConflict changed() {
    return new MemoryReviewConflict("Category evidence changed. Run discovery again.");
  }
}
