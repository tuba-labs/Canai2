package org.tubalabs.canai.board.ticket.persistence.memory;

import java.io.IOException;
import java.time.OffsetDateTime;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.NoSuchElementException;
import java.util.Optional;
import java.util.Set;
import java.util.function.Supplier;
import org.tubalabs.canai.board.memories.CategoryAliases;
import org.tubalabs.canai.board.memories.MemoryService;
import org.tubalabs.canai.board.ticket.TicketId;
import org.tubalabs.canai.board.ticket.TicketOptimisticLockingException;
import org.tubalabs.canai.board.ticket.memory.TicketMemoryCategoryDbo;
import org.tubalabs.canai.board.ticket.memory.TicketMemoryCategoryService;
import org.tubalabs.canai.board.ticket.memory.TicketMemoryIds;
import org.tubalabs.canai.board.ticket.persistence.TicketDataException;
import org.tubalabs.canai.board.ticket.persistence.files.TicketWrite;
import org.tubalabs.canai.board.ticket.persistence.records.TicketDocument;
import org.tubalabs.canai.board.ticket.persistence.records.TicketRecordStore;

public final class FileMemoryCategories implements TicketMemoryCategoryService {
  private final TicketRecordStore board;
  private Supplier<List<String>> available = List::of;
  private Supplier<CategoryAliases> resolver = () -> CategoryAliases.NONE;
  private final MemoryLinks<TicketMemoryCategoryDbo> links;

  public FileMemoryCategories(TicketRecordStore board,
      TicketDocument<TicketMemoryCategoryDbo> document) {
    this.board = board;
    links = new MemoryLinks<>(board, document,
        TicketMemoryCategoryDbo::categoryId, TicketMemoryIds::category);
  }

  public void resolveWith(MemoryService catalog) {
    available = catalog::listCategories;
    resolver = catalog::aliases;
  }

  public void pin(CategoryAliases aliases) {
    resolver = () -> aliases;
  }

  @Override
  public CategoryAliases aliases() {
    return resolver.get();
  }

  private String canonical(String name) {
    return aliases().canonical(name);
  }

  @Override
  public TicketMemoryCategoryDbo add(TicketId ticket, String categoryId, String userId) {
    return board.at(ticket, dir -> {
      final String name = canonical(categoryId);
      if (find(ticket, name).isPresent()) {
        throw new IllegalStateException("Ticket already has this knowledge link.");
      }
      return links.add(association(ticket, aliases().reference(name), userId, board.now()));
    });
  }

  public void stageInitial(TicketWrite write, TicketId ticket, List<String> categories,
      String userId, OffsetDateTime created) throws IOException {
    final CategoryAliases index = aliases();
    final List<String> selected = index.selection(categories);
    if (selected.isEmpty()) {
      return;
    }
    final List<String> known = selected.stream().filter(available.get()::contains).toList();
    write.beforePublish(() -> {
      if (!available.get().containsAll(known)
          || !aliases().references(known).equals(index.references(known))) {
        throw new TicketOptimisticLockingException("Categories changed. Review the selection.");
      }
    });
    for (final String category : selected) {
      links.stage(write, association(ticket, index.reference(category), userId, created));
    }
  }

  public void stageEdits(TicketWrite write, TicketId ticket, List<String> categories,
      List<TicketMemoryCategoryDbo> previous, String userId, OffsetDateTime now) throws IOException {
    final List<String> selected = aliases().selection(categories);
    final Set<String> submitted = Set.copyOf(selected);
    final Set<String> known = new HashSet<>();
    for (final TicketMemoryCategoryDbo existing : previous) {
      final String name = canonical(existing.categoryId());
      known.add(name);
      if (!submitted.contains(name)) {
        links.stageRemoval(write, existing.id());
      }
    }
    stageInitial(write, ticket, selected.stream().filter(name -> !known.contains(name)).toList(),
        userId, now);
  }

  private static TicketMemoryCategoryDbo association(TicketId ticket, String categoryId,
      String userId, OffsetDateTime created) {
    return new TicketMemoryCategoryDbo(ticket, TicketMemoryIds.category(ticket, categoryId),
        categoryId, userId, created);
  }

  @Override
  public Optional<TicketMemoryCategoryDbo> find(TicketId ticket, String categoryId) {
    final String name = canonical(categoryId);
    return aliases().primary(name).isPresent() || aliases().targets().containsValue(name)
        ? list(ticket).stream().filter(link -> link.categoryId().equals(name)).findFirst()
        : links.find(ticket, name);
  }

  @Override
  public List<TicketMemoryCategoryDbo> list(TicketId ticket) {
    final List<TicketMemoryCategoryDbo> saved = originals(ticket);
    final CategoryAliases aliases = aliases();
    if (aliases.equals(CategoryAliases.NONE)) {
      return saved;
    }
    final Map<String, TicketMemoryCategoryDbo> selected = new LinkedHashMap<>();
    for (final TicketMemoryCategoryDbo link : saved) {
      final String name = aliases.canonical(link.categoryId());
      selected.putIfAbsent(name, name.equals(link.categoryId()) ? link
          : association(ticket, name, link.userId(), link.timestamp()));
    }
    return List.copyOf(selected.values());
  }

  public List<TicketMemoryCategoryDbo> originals(TicketId ticket) {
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
    board.at(ticket, dir -> {
      final String name = canonical(categoryId);
      if (aliases().primary(name).isEmpty() && !aliases().targets().containsValue(name)) {
        links.remove(ticket, name);
        return null;
      }
      final List<TicketMemoryCategoryDbo> matches = originals(ticket).stream()
          .filter(link -> canonical(link.categoryId()).equals(name)).toList();
      if (!matches.isEmpty()) {
        try (final TicketWrite write = board.writes().begin(ticket, dir)) {
          matches.forEach(link -> links.stageRemoval(write, link.id()));
          write.update();
        }
      }
      return null;
    });
  }
}
