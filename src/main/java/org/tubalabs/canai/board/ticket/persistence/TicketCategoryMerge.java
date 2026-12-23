package org.tubalabs.canai.board.ticket.persistence;

import java.io.IOException;
import java.util.HashSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import org.tubalabs.canai.board.memories.MemoryCategoryName;
import org.tubalabs.canai.board.ticket.TicketId;
import org.tubalabs.canai.board.ticket.TicketOptimisticLockingException;
import org.tubalabs.canai.board.ticket.boardstate.TicketStatus;
import org.tubalabs.canai.board.ticket.memory.TicketMemoryCategoryDbo;
import org.tubalabs.canai.board.ticket.memory.TicketMemoryIds;
import org.tubalabs.canai.board.ticket.persistence.TicketGitRepoStorage.CategoryUsage;
import org.tubalabs.canai.board.ticket.persistence.files.IoSupplier;
import org.tubalabs.canai.board.ticket.persistence.files.TicketWrite;
import org.tubalabs.canai.board.ticket.persistence.records.ChildRecords;
import org.tubalabs.canai.board.ticket.persistence.records.TicketDocument;

/** Reserve only affected tickets before journaling approval. Replaying skips completed tickets. */
record TicketCategoryMerge(TicketBoard board, TicketDocument<TicketMemoryCategoryDbo> document,
                           Set<String> sources, String destination) {
  boolean apply(List<CategoryUsage> usage, IoSupplier<Boolean> prepare) throws IOException {
    final List<CategoryUsage> affected = usage.stream()
        .filter(item -> item.links().stream().anyMatch(this::retired)).toList();
    final List<TicketId> ids = affected.stream().map(item -> item.ticket().id()).toList();
    return board.tryWriting(ids, () -> {
      for (final TicketId id : ids) {
        board.require(id);
        try {
          board.beforeWrite.accept(id);
        } catch (final TicketOptimisticLockingException busy) {
          return false;
        }
      }
      if (!prepare.get()) {
        return false;
      }
      for (final CategoryUsage item : affected) {
        replace(item);
      }
      return true;
    });
  }

  private boolean retired(TicketMemoryCategoryDbo link) {
    return sources.contains(MemoryCategoryName.key(link.categoryId()));
  }

  private void replace(CategoryUsage item) throws IOException {
    final TicketId id = item.ticket().id();
    final String key = MemoryCategoryName.key(destination);
    final ChildRecords<TicketMemoryCategoryDbo> links = new ChildRecords<>(board, document);
    final Optional<TicketMemoryCategoryDbo> existing = item.links().stream()
        .filter(link -> link.categoryId().equals(destination)).findFirst();
    final TicketMemoryCategoryDbo original = existing.orElseGet(() -> item.links().stream()
        .filter(this::retired).findFirst().orElseThrow());
    final Set<UUID> merged = new HashSet<>(original.mergedLinks());
    try (final TicketWrite write = board.writes().begin(id, board.require(id))) {
      for (final TicketMemoryCategoryDbo link : item.links()) {
        if (retired(link) || (MemoryCategoryName.key(link.categoryId()).equals(key)
            && !link.categoryId().equals(destination))) {
          links.stageRemoval(write, link.id());
          if (item.ticket().status() == TicketStatus.RUNNING) {
            // Match a late reply to this ticket's moved link even for an empty category.
            merged.add(link.id());
            merged.addAll(link.mergedLinks());
          }
        }
      }
      links.stage(write, original.toBuilder().id(TicketMemoryIds.category(id, destination))
          .categoryId(destination).mergedLinks(merged).build(), existing);
      write.update();
    }
  }
}
