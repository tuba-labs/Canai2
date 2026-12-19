package org.tubalabs.canai.app.board.data;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicReference;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import org.tubalabs.canai.app.board.registration.BoardBaseDbo;
import org.tubalabs.canai.app.board.registration.BoardBaseService;
import org.tubalabs.canai.board.memories.MemoryService;
import org.tubalabs.canai.board.memories.MemorySuggestionService;
import org.tubalabs.canai.board.ticket.persistence.TicketGitRepoStorage;
import org.tubalabs.canai.integration.git.BoardHistory;
import org.tubalabs.canai.problems.Problem;
import org.tubalabs.canai.problems.ProblemLevel;
import org.tubalabs.canai.problems.ProblemProvider;

@Service
@RequiredArgsConstructor
@ConditionalOnProperty(name = "canai.engine.enabled", matchIfMissing = true)
@Slf4j
class BoardSynchronization implements ProblemProvider {
  private final BoardBaseService boards;
  private final BoardTicketManager tickets;
  private final BoardMemoryManager knowledge;
  private final BoardHistory history;
  private final Set<String> running = ConcurrentHashMap.newKeySet();
  private final Map<String, Problem> failures = new ConcurrentHashMap<>();

  @Scheduled(fixedDelay = 30000, initialDelay = 10000)
  void poll() throws IOException {
    for (final BoardBaseDbo board : boards.list()) {
      if (running.add(board.id())) {
        Thread.startVirtualThread(() -> synchronize(board));
      }
    }
  }

  void synchronize(BoardBaseDbo board) {
    try {
      final TicketGitRepoStorage store = tickets.forBoard(board);
      final MemoryService products = knowledge.forBoard(board);
      final MemorySuggestionService reviews = knowledge.suggestionsForBoard(board);
      final Path data = store.checkout();
      final AtomicReference<String> local = new AtomicReference<>();
      synchronized (reviews) {
        synchronized (products) {
          if (!store.checkpoint(() -> {
            local.set(history.checkpoint(data, board.gitPath()));
            return true;
          })) {
            return;
          }
        }
      }
      final Path consent = data.resolveSibling("share-board-history.txt");
      if (!Files.isRegularFile(consent, LinkOption.NOFOLLOW_LINKS)
          || !board.gitPath().equals(Files.readString(consent).strip())) {
        warn(board, "Board history stays local. To share tickets, uploads and prompt history "
            + "with repository readers, save the exact repository URL in " + consent);
        return;
      }
      final Optional<String> next = history.synchronize(data, boards.publicationRemote(board),
          local.get());
      if (next.isPresent()) {
        synchronized (reviews) {
          synchronized (products) {
            if (!store.checkpoint(() -> {
              history.advance(data, local.get(), next.orElseThrow());
              store.refresh();
              products.refresh();
              reviews.recover(store);
              return true;
            })) {
              return;
            }
          }
        }
      }
      failures.remove(board.id());
    } catch (final IOException | RuntimeException e) {
      warn(board, "Board synchronization paused. " + e.getMessage());
      log.warn("Could not synchronize board {}", board.id(), e);
    } finally {
      running.remove(board.id());
    }
  }

  private void warn(BoardBaseDbo board, String reason) {
    failures.put(board.id(), new Problem(board.id() + "/board-history",
        board.name() + " – " + reason, ProblemLevel.WARN));
  }

  @Override
  public List<Problem> problems() {
    return List.copyOf(failures.values());
  }
}
