package org.tubalabs.canai.app.board.data;

import jakarta.annotation.PostConstruct;
import java.io.IOException;
import java.nio.file.Path;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.tubalabs.canai.app.board.registration.BoardBaseDbo;
import org.tubalabs.canai.app.board.registration.BoardBaseService;
import org.tubalabs.canai.board.memories.LessonService;
import org.tubalabs.canai.board.memories.MemoryService;
import org.tubalabs.canai.board.memories.MemorySuggestionService;

/** Board-scoped Product knowledge catalog and human review queue. */
@Service
@RequiredArgsConstructor
@Slf4j
public class BoardMemoryManager {
  private final BoardBaseService boards;
  private final Map<Path, MemoryService> services = new HashMap<>();
  private final Map<Path, MemorySuggestionService> suggestions = new HashMap<>();

  @PostConstruct
  void loadRegisteredBoards() {
    final List<BoardBaseDbo> registered;
    try {
      registered = boards.list();
    } catch (final IOException e) {
      log.warn("Could not list boards while loading memories", e);
      return;
    }
    for (final BoardBaseDbo board : registered) {
      try {
        forBoard(board);
      } catch (final IOException e) {
        log.warn("Could not load memories for board {}", board.id(), e);
      }
    }
  }

  public synchronized MemoryService forBoard(BoardBaseDbo board) throws IOException {
    return memories(board, boards.boardCheckoutDirectory(board));
  }

  public LessonService lessonsForBoard(BoardBaseDbo board) throws IOException {
    return new LessonService(boards.boardCheckoutDirectory(board), forBoard(board));
  }

  public synchronized MemorySuggestionService suggestionsForBoard(BoardBaseDbo board)
      throws IOException {
    final Path checkout = boards.boardCheckoutDirectory(board);
    final MemorySuggestionService existing = suggestions.get(checkout);
    if (existing != null) {
      return existing;
    }
    final MemorySuggestionService loaded =
        MemorySuggestionService.open(checkout, memories(board, checkout));
    suggestions.put(checkout, loaded);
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
