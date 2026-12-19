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

/** Opens one memory service per source checkout. */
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
    final Path checkout = boards.checkoutDirectory(board);
    return memories(checkout);
  }

  public LessonService lessonsForBoard(BoardBaseDbo board) throws IOException {
    return new LessonService(boards.checkoutDirectory(board), forBoard(board));
  }

  public synchronized MemorySuggestionService suggestionsForBoard(BoardBaseDbo board)
      throws IOException {
    final Path checkout = boards.checkoutDirectory(board);
    final MemorySuggestionService existing = suggestions.get(checkout);
    if (existing != null) {
      return existing;
    }
    final MemorySuggestionService loaded =
        MemorySuggestionService.open(checkout.getParent(), memories(checkout));
    suggestions.put(checkout, loaded);
    return loaded;
  }

  private MemoryService memories(Path checkout) throws IOException {
    final MemoryService existing = services.get(checkout);
    if (existing != null) {
      return existing;
    }
    final MemoryService loaded = MemoryService.open(checkout);
    services.put(checkout, loaded);
    return loaded;
  }
}
