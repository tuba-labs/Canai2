package org.tubalabs.canai.board.memories;

import java.io.IOException;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import org.tubalabs.canai.board.knowledge.LessonDbo;
import org.tubalabs.canai.board.knowledge.audit.AuditDecision;
import org.tubalabs.canai.board.knowledge.audit.AuditEntry;
import org.tubalabs.canai.board.knowledge.audit.AuditFinding.Action;
import org.tubalabs.canai.board.ticket.persistence.TicketGitRepoStorage;

/** Publish the survivor first. A failed merge can leave a duplicate, never a lost source. */
public final class AuditCatalog {
  private final RepositoryMemoryService products;
  private final LessonService lessons;
  private final TicketGitRepoStorage tickets;

  public AuditCatalog(MemoryService catalog, LessonService lessons, TicketGitRepoStorage tickets) {
    products = RepositoryMemoryService.forCheckout(catalog, tickets.checkout());
    this.lessons = lessons;
    this.tickets = tickets;
  }

  public void apply(AuditEntry original, AuditDecision change) throws IOException {
    if (!original.product() || !change.removesOriginal()) {
      applyToCatalog(original, change);
    } else if (!tickets.withStableMemoryLinks(() -> applyToCatalog(original, change))) {
      throw new MemoryReviewConflict("Tickets are being edited. Try again.");
    }
  }

  private boolean applyToCatalog(AuditEntry original, AuditDecision change) throws IOException {
    synchronized (products) {
      products.requireWritable();
      applyLocked(original, change);
      return true;
    }
  }

  private void applyLocked(AuditEntry original, AuditDecision change) throws IOException {
    products.refresh();
    final Map<UUID, AuditEntry> entries = AuditEntry.entries(products.cache().snapshot());
    if (!original.equals(entries.get(original.id()))) {
      throw new MemoryReviewConflict("This entry changed. Generate a fresh report.");
    }
    if (change.action() == Action.KEEP) {
      return;
    }
    final AuditEntry destination = change.target().map(entries::get).orElse(original);
    if (change.action() == Action.MERGE && (original.equals(destination)
        || !destination.revision().equals(change.targetRevision()))) {
      throw new MemoryReviewConflict("Choose a different, current merge destination.");
    }
    if (change.removesOriginal()) {
      requireRemovable(original, Optional.empty());
    }
    publish(original, destination, change);
  }

  void requireRemovable(AuditEntry original, Optional<UUID> ownReview) {
    final Optional<MemoryDbo> product = original.product()
        ? products.find(original.id()) : Optional.empty();
    if (products.cache().reviews().pending().stream()
        .filter(review -> !ownReview.equals(Optional.of(review.id())))
        .anyMatch(review -> review.entryId().equals(original.id())
            || product.map(MemoryDbo::memoryId).filter(review.proposal().filename()::equals)
                .isPresent())) {
      throw new MemoryReviewConflict("Review pending proposals for this entry first.");
    }
    if (original.product() && tickets.referencesMemory(original.id(),
        product.orElseThrow().memoryId())) {
      throw new MemoryReviewConflict("This product is still linked to a ticket.");
    }
  }

  private void publish(AuditEntry original, AuditEntry destination, AuditDecision change)
      throws IOException {
    if (change.action() != Action.DELETE
        && (!destination.body().equals(change.body())
            || !destination.summary().equals(change.summary()))) {
      if (destination.product()) {
        final MemoryDbo current = products.find(destination.id()).orElseThrow();
        products.saveReviewed(current.toBuilder().memorySummary(change.summary())
            .memory(change.body()).build(), current.revision());
      } else {
        final LessonDbo current = lessons.find(destination.id()).orElseThrow();
        lessons.update(current.entryId(), change.summary(), change.body(), current.categories());
      }
    }
    if (change.removesOriginal()) {
      if (original.product()) {
        products.deleteMemory(products.find(original.id()).orElseThrow());
      } else {
        lessons.delete(original.id());
      }
    }
  }
}
