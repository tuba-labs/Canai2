package org.tubalabs.canai.board.ticket.persistence.memory;

import java.io.IOException;
import java.time.OffsetDateTime;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.NoSuchElementException;
import java.util.Optional;
import java.util.Set;
import org.tubalabs.canai.board.ticket.TicketId;
import org.tubalabs.canai.board.ticket.memory.TicketMemoryCategoryDbo;
import org.tubalabs.canai.board.ticket.memory.TicketMemoryCategoryService;
import org.tubalabs.canai.board.ticket.memory.TicketMemoryIds;
import org.tubalabs.canai.board.ticket.persistence.TicketDataException;
import org.tubalabs.canai.board.ticket.persistence.files.TicketWrite;
import org.tubalabs.canai.board.ticket.persistence.records.TicketDocument;
import org.tubalabs.canai.board.ticket.persistence.records.TicketRecordStore;

public final class FileMemoryCategories implements TicketMemoryCategoryService {
  private final TicketRecordStore board;
  private final MemoryLinks<TicketMemoryCategoryDbo> links;

  public FileMemoryCategories(TicketRecordStore board,
      TicketDocument<TicketMemoryCategoryDbo> document) {
    this.board = board;
    links = new MemoryLinks<>(board, document,
        TicketMemoryCategoryDbo::categoryId, TicketMemoryIds::category);
  }

  @Override
  public TicketMemoryCategoryDbo add(TicketId ticket, String categoryId, String userId) {
    return links.add(association(ticket, categoryId, userId, board.now()));
  }

  public void stageInitial(TicketWrite write, TicketId ticket, List<String> categories,
      String userId, OffsetDateTime created) throws IOException {
    for (final String category : categories.stream().distinct().toList()) {
      links.stage(write, association(ticket, category, userId, created));
    }
  }

  public void stageEdits(TicketWrite write, TicketId ticket, List<String> categories,
      List<TicketMemoryCategoryDbo> previous, String userId, OffsetDateTime now) throws IOException {
    final Set<String> submitted = Set.copyOf(categories);
    final Set<String> known = new HashSet<>();
    for (final TicketMemoryCategoryDbo existing : previous) {
      known.add(existing.categoryId());
      if (!submitted.contains(existing.categoryId())) {
        links.stageRemoval(write, existing.id());
      }
    }
    stageInitial(write, ticket, categories.stream().filter(name -> !known.contains(name)).toList(),
        userId, now);
  }

  private static TicketMemoryCategoryDbo association(TicketId ticket, String categoryId,
      String userId, OffsetDateTime created) {
    return new TicketMemoryCategoryDbo(ticket, TicketMemoryIds.category(ticket, categoryId),
        categoryId, userId, created);
  }

  @Override
  public Optional<TicketMemoryCategoryDbo> find(TicketId ticket, String categoryId) {
    return links.find(ticket, categoryId);
  }

  @Override
  public List<TicketMemoryCategoryDbo> list(TicketId ticket) {
    return links.list(ticket);
  }

  @Override
  public Map<TicketId, List<TicketMemoryCategoryDbo>> listForTickets(List<TicketId> tickets) {
    final Map<TicketId, List<TicketMemoryCategoryDbo>> result = new HashMap<>();
    for (final TicketId ticket : tickets) {
      try {
        result.put(ticket, list(ticket));
      } catch (final TicketDataException | NoSuchElementException e) {
        // A ticket can disappear during a board scan. Unreadable records are reported in Problems.
      }
    }
    return Map.copyOf(result);
  }

  @Override
  public void remove(TicketId ticket, String categoryId) {
    links.remove(ticket, categoryId);
  }
}
