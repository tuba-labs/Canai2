package org.tubalabs.canai.board.memories;

import java.io.IOException;
import java.util.Optional;
import java.util.UUID;
import org.tubalabs.canai.board.knowledge.audit.AuditEntry;
import org.tubalabs.canai.board.ticket.persistence.TicketGitRepoStorage;

/** Direct deletion and reviewed removals protect the same ticket links and proposals. */
public final class EntryRemoval {
  private final TicketGitRepoStorage tickets;
  private final RepositoryMemoryService products;

  public EntryRemoval(TicketGitRepoStorage tickets, MemoryService products) {
    this.tickets = tickets;
    this.products = RepositoryMemoryService.forCheckout(products, tickets.checkout());
  }

  public void deleteProduct(UUID id, String revision) throws IOException {
    if (!tickets.withStableMemoryLinks(() -> deleteReviewed(id, revision))) {
      throw new MemoryReviewConflict("Tickets are being edited. Try again.");
    }
  }

  private boolean deleteReviewed(UUID id, String revision) throws IOException {
    synchronized (products) {
      products.requireWritable();
      products.refresh();
      final MemoryDbo entry = products.find(id).filter(item -> item.revision().equals(revision))
          .orElseThrow(() -> new MemoryReviewConflict(
              "This entry changed or was deleted. Reload Entries to review the latest version."));
      requireRemovable(id, Optional.of(entry.memoryId()), Optional.empty());
      products.deleteMemory(entry);
      return true;
    }
  }

  void requireRemovable(AuditEntry original, Optional<UUID> ownReview) {
    final Optional<String> filename = original.product()
        ? Optional.of(products.find(original.id()).orElseThrow().memoryId()) : Optional.empty();
    requireRemovable(original.id(), filename, ownReview);
  }

  private void requireRemovable(UUID id, Optional<String> filename, Optional<UUID> ownReview) {
    if (products.cache().reviews().pending().stream()
        .filter(review -> !ownReview.equals(Optional.of(review.id())))
        .anyMatch(review -> review.entryId().equals(id)
            || filename.filter(review.proposal().filename()::equals).isPresent())) {
      throw new MemoryReviewConflict("Review pending proposals for this entry first.");
    }
    if (filename.isPresent() && tickets.referencesMemory(id, filename.orElseThrow())) {
      throw new MemoryReviewConflict("This product is still linked to a ticket.");
    }
  }
}
