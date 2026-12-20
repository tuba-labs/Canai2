package org.tubalabs.canai.app.board.data;

import java.io.IOException;
import java.nio.file.Path;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.context.event.EventListener;
import org.springframework.stereotype.Service;
import org.tubalabs.canai.app.board.registration.BoardBaseDbo;
import org.tubalabs.canai.app.board.registration.BoardBaseService;
import org.tubalabs.canai.app.restart.OwnershipAcquired;
import org.tubalabs.canai.board.knowledge.KnowledgeOrigin;
import org.tubalabs.canai.board.knowledge.KnowledgeVersion;
import org.tubalabs.canai.board.memories.LessonService;
import org.tubalabs.canai.board.memories.MemoryService;
import org.tubalabs.canai.board.memories.MemorySuggestionDbo;
import org.tubalabs.canai.board.memories.MemorySuggestionDbo.Outcome;
import org.tubalabs.canai.board.memories.MemorySuggestionService;

/** Board-scoped Product knowledge catalog and human review queue. */
@Service
@RequiredArgsConstructor
@Slf4j
public class BoardMemoryManager {
  private final BoardBaseService boards;
  private final Map<Path, MemoryService> services = new HashMap<>();
  private final Map<Path, MemorySuggestionService> suggestions = new HashMap<>();
  private final Map<BoardBaseDbo, MemorySuggestionService> opened = new ConcurrentHashMap<>();
  private final Map<BoardBaseDbo, MemoryService> catalogs = new ConcurrentHashMap<>();

  @EventListener
  synchronized void loadRegisteredBoards(OwnershipAcquired event) {
    if (!event.standalone()) {
      services.clear();
      suggestions.clear();
      opened.clear();
      catalogs.clear();
      return;
    }
    final List<BoardBaseDbo> registered;
    try {
      registered = boards.list();
    } catch (final IOException e) {
      log.warn("Could not list boards while loading Product knowledge", e);
      return;
    }
    for (final BoardBaseDbo board : registered) {
      try {
        forBoard(board);
      } catch (final IOException e) {
        log.warn("Could not load Product knowledge for board {}", board.id(), e);
      }
    }
  }

  public synchronized MemoryService forBoard(BoardBaseDbo board) throws IOException {
    final MemoryService service = memories(board, boards.boardCheckoutDirectory(board));
    catalogs.put(board, service);
    return service;
  }

  Map<BoardBaseDbo, MemoryService> catalogs() {
    return Map.copyOf(catalogs);
  }

  Map<BoardBaseDbo, MemorySuggestionService> reviewQueues() {
    return Map.copyOf(opened);
  }

  public Optional<List<String>> displayCategories(BoardBaseDbo board) {
    return Optional.ofNullable(catalogs.get(board)).flatMap(MemoryService::displayCategories);
  }

  public KnowledgeVersion current(BoardBaseDbo board) throws IOException {
    final Path data = boards.boardCheckoutDirectory(board);
    final MemoryService products = forBoard(board);
    final MemorySuggestionService reviews = suggestionsForBoard(board);
    synchronized (reviews) {
      synchronized (products) {
        final Map<UUID, KnowledgeOrigin> origins = new HashMap<>();
        for (final MemorySuggestionDbo suggestion : reviews.history()) {
          if (suggestion.decision().filter(item -> item.outcome() == Outcome.ACCEPTED).isPresent()
              && products.find(suggestion.entryId()).isPresent()) {
            suggestion.origin().ifPresent(origin -> origins.put(suggestion.entryId(), origin));
          }
        }
        return KnowledgeVersion.capture(data, reviews.snapshot(), products.listCategories(), origins);
      }
    }
  }

  public KnowledgeVersion revision(BoardBaseDbo board, String revision) throws IOException {
    return KnowledgeVersion.read(boards.boardCheckoutDirectory(board), revision);
  }

  public LessonService lessonsForBoard(BoardBaseDbo board) throws IOException {
    return new LessonService(boards.boardCheckoutDirectory(board), forBoard(board));
  }

  public MemorySuggestionService suggestionsForBoard(BoardBaseDbo board) throws IOException {
    final MemorySuggestionService cached = opened.get(board);
    return cached == null ? openSuggestions(board) : cached;
  }

  private synchronized MemorySuggestionService openSuggestions(BoardBaseDbo board)
      throws IOException {
    final Path checkout = boards.boardCheckoutDirectory(board);
    final MemoryService catalog = memories(board, checkout);
    catalogs.put(board, catalog);
    final MemorySuggestionService existing = suggestions.get(checkout);
    if (existing != null) {
      opened.put(board, existing);
      return existing;
    }
    final MemorySuggestionService loaded =
        MemorySuggestionService.open(checkout, catalog);
    suggestions.put(checkout, loaded);
    opened.put(board, loaded);
    return loaded;
  }

  private MemoryService memories(BoardBaseDbo board, Path checkout) throws IOException {
    final MemoryService existing = services.get(checkout);
    if (existing != null) {
      return existing;
    }
    new BoardDataImport(boards.sourceCheckoutDirectory(board), checkout).knowledge();
    final MemoryService loaded = MemoryService.products(checkout);
    services.put(checkout, loaded);
    return loaded;
  }
}
