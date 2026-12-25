package org.tubalabs.canai.app.board.data;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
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
import org.tubalabs.canai.app.board.activity.BoardActivity;
import org.tubalabs.canai.app.board.registration.BoardBaseDbo;
import org.tubalabs.canai.app.board.registration.BoardBaseService;
import org.tubalabs.canai.app.restart.RestartAdmission;
import org.tubalabs.canai.app.restart.RestartAdmission.Permit;
import org.tubalabs.canai.app.settings.BoardConfiguration;
import org.tubalabs.canai.app.settings.BoardConfigurations;
import org.tubalabs.canai.board.knowledge.usage.KnowledgeStatistics;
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
  private final BoardActivity activity;
  private final Map<String, Object> locks = new ConcurrentHashMap<>();
  private final BoardBaseService boards;
  private final BoardTicketManager tickets;
  private final BoardMemoryManager knowledge;
  private final BoardHistory history;
  private final RestartAdmission admission;
  private final BoardConfigurations configurations;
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
      synchronize(board, false);
    } catch (final IOException failure) {
      log.warn("Could not synchronize board {}", board.id(), failure);
    } finally {
      running.remove(board.id());
    }
  }

  void reconnect(BoardBaseDbo board) throws IOException {
    synchronize(board, true);
  }

  private void synchronize(BoardBaseDbo board, boolean reconnect) throws IOException {
    synchronized (locks.computeIfAbsent(board.id(), ignored -> new Object())) {
      try {
        if (!update(board, reconnect) && reconnect) {
          throw new IOException("The board is busy. Retry the refresh.");
        }
      } catch (final IOException | RuntimeException failure) {
        warn(board, "Board synchronization paused. " + failure.getMessage());
        throw new IOException("Cannot refresh board history.", failure);
      }
    }
  }

  private boolean update(BoardBaseDbo board, boolean reconnect) throws IOException {
    final BoardConfiguration configuration = configurations.forBoard(board);
    final TicketGitRepoStorage store = tickets.forBoard(board);
    final MemoryService products = knowledge.forBoard(board);
    final MemorySuggestionService reviews = knowledge.suggestionsForBoard(board);
    final Path data = store.checkout();
    // A prior advance may have moved HEAD even though loading the new catalog failed.
    if (products.refreshRequired()
        && !refresh(store, products, reviews, configuration, Optional.empty())) {
      return false;
    }
    final AtomicReference<String> local = new AtomicReference<>();
    synchronized (reviews) {
      synchronized (products) {
        // A category removal may have failed while we waited for the catalog.
        if (products.refreshRequired()) {
          return false;
        }
        if (!store.checkpoint(() -> {
          synchronized (configuration) {
            configuration.requireCurrent();
            local.set(KnowledgeStatistics.checkpoint(data,
                () -> history.checkpoint(data, board.gitPath())));
          }
          return true;
        })) {
          return false;
        }
      }
    }
    if (!reconnect && activity.paused(board.id())) {
      return true;
    }
    final Path consent = data.resolveSibling("share-board-history.txt");
    if (!Files.isRegularFile(consent, LinkOption.NOFOLLOW_LINKS)
        || !board.gitPath().equals(Files.readString(consent).strip())) {
      warn(board, "Board history stays local. Repository readers can see tickets, uploads, "
          + "settings, custom prompts and earlier revisions. To share, review Board settings "
          + "and save the exact repository URL in " + consent);
      return !reconnect || refresh(store, products, reviews, configuration, Optional.empty());
    }
    if (configuration.disclosureRequired()) {
      warn(board, "Publication paused. Repository readers can see board settings, custom "
          + "prompts and earlier revisions. Review sharing in Board settings before publishing.");
      return !reconnect || refresh(store, products, reviews, configuration, Optional.empty());
    }
    final Optional<String> next = history.synchronize(data, boards.publicationRemote(board),
        local.get());
    final Optional<Advance> advance = next.map(head -> new Advance(local.get(), head));
    if ((reconnect || advance.isPresent())
        && !refresh(store, products, reviews, configuration, advance)) {
      return false;
    }
    configuration.requireCurrent();
    failures.remove(board.id());
    checked.add(board.id());
    return true;
  }

  private boolean refresh(TicketGitRepoStorage store, MemoryService products,
      MemorySuggestionService reviews, BoardConfiguration configuration, Optional<Advance> advance)
      throws IOException {
    synchronized (store.dependencies()) {
      synchronized (reviews) {
        synchronized (products) {
          return store.checkpoint(() -> {
            if (advance.isPresent()) {
              final Advance refs = advance.orElseThrow();
              synchronized (configuration) {
                configuration.requireCurrent();
                products.invalidate();
                KnowledgeStatistics.checkpoint(store.checkout(), () -> {
                  history.advance(store.checkout(), refs.local(), refs.incoming());
                  return null;
                });
              }
            }
            store.refresh();
            reviews.refresh(store);
            BoardTicketManager.migrateUsage(store);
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
