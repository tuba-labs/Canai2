package org.tubalabs.canai.board.ticket.persistence;

import java.io.IOException;
import java.util.HashSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.function.Predicate;
import org.tubalabs.canai.board.memories.CategoryAliases;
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

/** Reserve affected tickets during approval. Only the initial migration rewrites links. */
record TicketCategoryMerge(TicketBoard board, TicketDocument<TicketMemoryCategoryDbo> document,
                           Set<String> sources, CategoryAliases aliases) {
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
      return prepare.get();
    });
  }

  private boolean retired(TicketMemoryCategoryDbo link) {
    return sources.contains(MemoryCategoryName.key(aliases.canonical(link.categoryId())));
  }

  void migrate(List<CategoryUsage> usage) throws IOException {
    for (final CategoryUsage item : usage) {
      final Set<String> names = new HashSet<>();
      for (final TicketMemoryCategoryDbo link : item.links()) {
        if (!aliases.byId().containsKey(link.categoryId())) {
          aliases.primary(link.categoryId()).map(UUID::toString).ifPresent(names::add);
        }
      }
      if (!names.isEmpty() && !board.tryWriting(List.of(item.ticket().id()), () -> {
        for (final String destination : names) {
          replace(item, destination);
        }
        return true;
      })) {
        throw new IOException("A ticket is busy. Retry category migration.");
      }
    }
  }

  private void replace(CategoryUsage item, String destination) throws IOException {
    final TicketId id = item.ticket().id();
    final Predicate<TicketMemoryCategoryDbo> legacy = link ->
        !aliases.byId().containsKey(link.categoryId())
            && aliases.reference(link.categoryId()).equals(destination);
    final ChildRecords<TicketMemoryCategoryDbo> links = new ChildRecords<>(board, document);
    final Optional<TicketMemoryCategoryDbo> existing = item.links().stream()
        .filter(link -> link.categoryId().equals(destination)).findFirst();
    final TicketMemoryCategoryDbo original = existing.orElseGet(() -> item.links().stream()
        .filter(legacy).findFirst().orElseThrow());
    final Set<UUID> merged = new HashSet<>(original.mergedLinks());
    try (final TicketWrite write = board.writes().begin(id, board.require(id))) {
      for (final TicketMemoryCategoryDbo link : item.links()) {
        if (legacy.test(link)) {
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
