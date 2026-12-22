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
import org.tubalabs.canai.app.restart.RestartAdmission;
import org.tubalabs.canai.app.restart.RestartAdmission.Permit;
import org.tubalabs.canai.board.memories.MemoryService;
import org.tubalabs.canai.board.memories.MemorySuggestionService;
import org.tubalabs.canai.board.ticket.persistence.TicketGitRepoStorage;
import org.tubalabs.canai.integration.git.BoardHistory;
import org.tubalabs.canai.problems.Problem;
import org.tubalabs.canai.problems.ProblemLevel;

@Service
@RequiredArgsConstructor
@ConditionalOnProperty(name = "canai.engine.enabled", matchIfMissing = true)
@Slf4j
class BoardSynchronization {
  private final BoardBaseService boards;
  private final BoardTicketManager tickets;
  private final BoardMemoryManager knowledge;
  private final BoardHistory history;
  private final RestartAdmission admission;
  private final Set<String> running = ConcurrentHashMap.newKeySet();
  private final Map<String, Problem> failures = new ConcurrentHashMap<>();
  private final Set<String> checked = ConcurrentHashMap.newKeySet();

  @Scheduled(fixedDelay = 30000, initialDelay = 10000)
  void poll() throws IOException {
    final Optional<Permit> scan = admission.background();
    if (scan.isEmpty()) {
      return;
    }
    try (final Permit permit = scan.orElseThrow()) {
      for (final BoardBaseDbo board : boards.list()) {
        admission.background().ifPresent(task -> start(board, task));
      }
    }
  }

  private void start(BoardBaseDbo board, Permit task) {
    if (!running.add(board.id())) {
      task.close();
      return;
    }
    try {
      Thread.startVirtualThread(() -> {
        try (task) {
          synchronize(board);
        }
      });
    } catch (final RuntimeException | Error failure) {
      running.remove(board.id());
      task.close();
      throw failure;
    }
  }

  void synchronize(BoardBaseDbo board) {
    try {
      final TicketGitRepoStorage store = tickets.forBoard(board);
      final MemoryService products = knowledge.forBoard(board);
      final MemorySuggestionService reviews = knowledge.suggestionsForBoard(board);
      final Path data = store.checkout();
      // A prior advance may have moved HEAD even though loading the new catalog failed.
      if (products.refreshRequired() && !refresh(store, products, reviews, Optional.empty())) {
        return;
      }
      final AtomicReference<String> local = new AtomicReference<>();
      synchronized (reviews) {
        synchronized (products) {
          // A category removal may have failed while we waited for the catalog.
          if (products.refreshRequired()) {
            return;
          }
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
      final Optional<Advance> advance = next.map(head -> new Advance(local.get(), head));
      if (advance.isPresent() && !refresh(store, products, reviews, advance)) {
        return;
      }
      failures.remove(board.id());
      checked.add(board.id());
    } catch (final IOException | RuntimeException e) {
      warn(board, "Board synchronization paused. " + e.getMessage());
      log.warn("Could not synchronize board {}", board.id(), e);
    } finally {
      running.remove(board.id());
    }
  }

  private boolean refresh(TicketGitRepoStorage store, MemoryService products,
      MemorySuggestionService reviews, Optional<Advance> advance) throws IOException {
    synchronized (store.dependencies()) {
      synchronized (reviews) {
        synchronized (products) {
          return store.checkpoint(() -> {
            if (advance.isPresent()) {
              final Advance refs = advance.orElseThrow();
              products.invalidate();
              history.advance(store.checkout(), refs.local(), refs.incoming());
            }
            store.refresh();
            reviews.refresh(store);
            return true;
          });
        }
      }
    }
  }

  private record Advance(String local, String incoming) {
  }

  private void warn(BoardBaseDbo board, String reason) {
    failures.put(board.id(), new Problem("board-history", reason, ProblemLevel.WARN));
    checked.add(board.id());
  }

  boolean checked(BoardBaseDbo board) {
    return checked.contains(board.id());
  }

  Optional<Problem> problem(BoardBaseDbo board) {
    return Optional.ofNullable(failures.get(board.id()));
  }
}
