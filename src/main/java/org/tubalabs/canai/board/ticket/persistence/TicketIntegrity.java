package org.tubalabs.canai.board.ticket.persistence;

import java.util.ArrayList;
import java.util.List;
import java.util.NoSuchElementException;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;
import java.util.stream.Stream;
import lombok.RequiredArgsConstructor;
import org.tubalabs.canai.board.memories.MemoryCategoryName;
import org.tubalabs.canai.board.memories.MemoryService;
import org.tubalabs.canai.board.ticket.TicketId;
import org.tubalabs.canai.board.ticket.memory.ConnectedMemoryDbo;
import org.tubalabs.canai.board.ticket.memory.TicketMemoryCategoryDbo;
import org.tubalabs.canai.board.ticket.testablegoal.TicketTestableGoalDbo;
import org.tubalabs.canai.problems.Problem;
import org.tubalabs.canai.problems.ProblemLevel;

@RequiredArgsConstructor
final class TicketIntegrity {
  private final TicketGitRepoStorage store;
  private final TicketBoard board;

  List<Problem> inspect() {
    board.indexed(() -> {
      for (final TicketId id : board.locations.allIds()) {
        try {
          final List<TicketId> links = store.dependencies().list(id);
          try {
            store.dependencies().validate(id, links, store.batches().pendingBatch(id));
          } catch (final IllegalArgumentException invalid) {
            store.dependencies().reportInvalid(id, invalid);
          }
          board.at(id, dir -> {
            store.tickets().find(id);
            store.lastActivity(id);
            store.design().getDesignDocument(id);
            store.attachments().list(id);
            store.comments().list(id);
            store.prompts().history(id);
            store.knowledgeContexts().list(id);
            store.categories().list(id);
            store.memories().list(id);
            final List<UUID> goals = store.goals().list(id, true).stream()
                .map(TicketTestableGoalDbo::id).toList();
            store.testResponses().history(id, goals);
            store.input().transcript(id);
            store.maintenanceEvents().list(id);
            store.refreshes().history(id);
            store.reviews().history(id);
            return null;
          });
        } catch (final TicketDataException | NoSuchElementException e) {
          // Continue across deleted tickets and storage problems already recorded by the read.
        }
      }
      return null;
    });
    return board.problems.problems();
  }

  List<Problem> unresolved(MemoryService catalog) {
    final Set<String> memoryIds = catalog.getMemories().stream()
        .flatMap(item -> Stream.of(item.memoryId(), item.entryId().toString()))
        .collect(Collectors.toSet());
    final Set<String> categoryIds = catalog.listCategories().stream()
        .map(MemoryCategoryName::key).collect(Collectors.toSet());
    final List<Problem> result = new ArrayList<>();
    for (final TicketId id : board.indexed(board.locations::allIds)) {
      try {
        for (final ConnectedMemoryDbo link : store.memories().list(id)) {
          if (!memoryIds.contains(link.memoryId())) {
            result.add(missing(id, "memory", link.id(), link.memoryId()));
          }
        }
        for (final TicketMemoryCategoryDbo link : store.categories().list(id)) {
          final String name = catalog.aliases().canonical(link.categoryId());
          if (!categoryIds.contains(MemoryCategoryName.key(name))) {
            result.add(missing(id, "category", link.id(), link.categoryId()));
          }
        }
      } catch (final TicketDataException | NoSuchElementException e) {
        // Continue across deleted tickets and storage problems already recorded by the read.
      }
    }
    return List.copyOf(result);
  }

  private static Problem missing(TicketId ticket, String kind, UUID link, String target) {
    final String label = kind.equals("memory") ? "Product knowledge entry" : "knowledge category";
    return new Problem(ticket + "/" + kind + "/" + link,
        "Ticket " + ticket + " references a missing " + label + " named " + target,
        ProblemLevel.WARN);
  }
}
