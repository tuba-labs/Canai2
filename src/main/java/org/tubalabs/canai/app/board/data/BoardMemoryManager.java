package org.tubalabs.canai.app.board.data;

import java.io.IOException;
import java.nio.file.Path;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.event.EventListener;
import org.springframework.stereotype.Service;
import org.tubalabs.canai.app.board.registration.BoardBaseDbo;
import org.tubalabs.canai.app.board.registration.BoardBaseService;
import org.tubalabs.canai.app.restart.OwnershipAcquired;
import org.tubalabs.canai.app.settings.BoardSettingsManager;
import org.tubalabs.canai.board.CardTint;
import org.tubalabs.canai.board.knowledge.KnowledgeVersion;
import org.tubalabs.canai.board.knowledge.attachments.KnowledgeAttachments;
import org.tubalabs.canai.board.memories.CategoryAliases;
import org.tubalabs.canai.board.memories.InvestigationKnowledge;
import org.tubalabs.canai.board.memories.LessonService;
import org.tubalabs.canai.board.memories.MemoryService;
import org.tubalabs.canai.board.memories.MemorySuggestionService;

/** Board-scoped Product knowledge catalog and human review queue. */
@Service
@RequiredArgsConstructor(onConstructor_ = @Autowired)
@Slf4j
public class BoardMemoryManager {
  private final BoardBaseService boards;
  private final Optional<BoardSettingsManager> settings;

  public BoardMemoryManager(BoardBaseService boards) {
    this(boards, Optional.empty());
  }

  public boolean disabled(BoardBaseDbo board) throws IOException {
    return settings.isPresent() && settings.get().knowledgeDisabled(board);
  }

  public void requireEnabled(BoardBaseDbo board) throws IOException {
    if (disabled(board)) {
      throw new IllegalArgumentException("Knowledge is disabled in Board settings.");
    }
  }

  private final Map<Path, Catalog> services = new HashMap<>();
  private final Map<BoardBaseDbo, Catalog> opened = new ConcurrentHashMap<>();

  @EventListener
  synchronized void loadRegisteredBoards(OwnershipAcquired event) {
    opened.clear();
    services.clear();
    if (!event.standalone()) {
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
      } catch (final IOException | RuntimeException e) {
        log.warn("Could not load Product knowledge for board {}", board.id(), e);
      }
    }
  }

  public MemoryService forBoard(BoardBaseDbo board) throws IOException {
    return catalog(board).products();
  }

  Map<BoardBaseDbo, MemoryService> catalogs() {
    final Map<BoardBaseDbo, MemoryService> result = new HashMap<>();
    opened.forEach((board, catalog) -> result.put(board, catalog.products()));
    return Map.copyOf(result);
  }

  Map<BoardBaseDbo, MemorySuggestionService> reviewQueues() {
    final Map<BoardBaseDbo, MemorySuggestionService> result = new HashMap<>();
    opened.forEach((board, catalog) -> result.put(board, catalog.reviews()));
    return Map.copyOf(result);
  }

  public CategoryAliases aliases(BoardBaseDbo board) {
    return Optional.ofNullable(opened.get(board)).map(Catalog::products)
        .map(MemoryService::aliases).orElse(CategoryAliases.NONE);
  }

  public Map<String, CardTint> categoryColors(BoardBaseDbo board) {
    return Optional.ofNullable(opened.get(board)).map(Catalog::products)
        .map(MemoryService::categoryColors).orElseGet(Map::of);
  }

  public Optional<List<String>> displayCategories(BoardBaseDbo board) {
    return Optional.ofNullable(opened.get(board)).map(Catalog::products)
        .flatMap(MemoryService::displayCategories);
  }

  public KnowledgeVersion current(BoardBaseDbo board) throws IOException {
    return forBoard(board).current();
  }

  public KnowledgeVersion revision(BoardBaseDbo board, String revision) throws IOException {
    return KnowledgeVersion.read(boards.boardCheckoutDirectory(board), revision);
  }

  public KnowledgeAttachments attachments(BoardBaseDbo board) throws IOException {
    final Catalog cached = opened.get(board);
    return cached == null ? new KnowledgeAttachments(boards.boardCheckoutDirectory(board))
        : cached.attachments();
  }

  public InvestigationKnowledge investigation(BoardBaseDbo board) throws IOException {
    requireEnabled(board);
    final Catalog catalog = catalog(board);
    return new InvestigationKnowledge(catalog.products(), catalog.lessons(), catalog.reviews());
  }

  public LessonService lessonsForBoard(BoardBaseDbo board) throws IOException {
    return catalog(board).lessons();
  }

  public MemorySuggestionService suggestionsForBoard(BoardBaseDbo board) throws IOException {
    return catalog(board).reviews();
  }

  private Catalog catalog(BoardBaseDbo board) throws IOException {
    final Catalog cached = opened.get(board);
    return cached == null ? open(board) : cached;
  }

  private synchronized Catalog open(BoardBaseDbo board) throws IOException {
    final Path checkout = boards.boardCheckoutDirectory(board);
    Catalog catalog = services.get(checkout);
    if (catalog == null) {
      new BoardDataImport(boards.sourceCheckoutDirectory(board), checkout).knowledge();
      final MemoryService products = MemoryService.products(checkout);
      catalog = new Catalog(products, new LessonService(checkout, products),
          MemorySuggestionService.open(checkout, products), new KnowledgeAttachments(checkout));
      services.put(checkout, catalog);
    }
    opened.put(board, catalog);
    return catalog;
  }

  private record Catalog(MemoryService products, LessonService lessons,
                         MemorySuggestionService reviews, KnowledgeAttachments attachments) {
  }
}
