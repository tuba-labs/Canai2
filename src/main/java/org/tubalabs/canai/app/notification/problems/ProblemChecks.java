package org.tubalabs.canai.app.notification.problems;

import java.io.IOException;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.Executor;
import lombok.AccessLevel;
import lombok.RequiredArgsConstructor;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;
import org.tubalabs.canai.app.board.registration.BoardBaseDbo;
import org.tubalabs.canai.app.notification.problems.BoardProblemCache.Report;
import org.tubalabs.canai.app.restart.RestartAdmission;
import org.tubalabs.canai.app.restart.RestartAdmission.Permit;
import org.tubalabs.canai.board.CacheLifetimesDbo;

/** Manual and timed checks share a single in-flight scan per board. */
@Service
@RequiredArgsConstructor(access = AccessLevel.PACKAGE)
public final class ProblemChecks {
  private final BoardProblemCache cache;
  private final RestartAdmission admission;
  private final Executor executor;
  private final Set<String> running = ConcurrentHashMap.newKeySet();

  @Autowired
  ProblemChecks(BoardProblemCache cache, RestartAdmission admission) {
    this(cache, admission, Thread::startVirtualThread);
  }

  public boolean running(BoardBaseDbo board) {
    return running.contains(board.id());
  }

  void scheduled(BoardBaseDbo board, CacheLifetimesDbo settings) {
    if (!settings.manualProblems() && !running(board) && cache.due(board, settings.problems())) {
      start(board, Optional.of(settings.problems()));
    }
  }

  public boolean request(BoardBaseDbo board) {
    return start(board, Optional.empty());
  }

  /** The manual integrity job already runs on a worker with a background permit. */
  public Optional<Report> checkAfterReload(BoardBaseDbo board, Reload reload) throws IOException {
    if (!running.add(board.id())) {
      return Optional.empty();
    }
    try {
      reload.run();
      cache.refresh(board);
      return Optional.of(cache.report(board));
    } finally {
      running.remove(board.id());
    }
  }

  @FunctionalInterface
  public interface Reload {
    void run() throws IOException;
  }

  private boolean start(BoardBaseDbo board, Optional<Integer> interval) {
    if (!running.add(board.id())) {
      return true;
    }
    final Optional<Permit> permit = admission.background();
    if (permit.isEmpty()) {
      running.remove(board.id());
      return false;
    }
    try {
      executor.execute(() -> {
        try (final Permit ignored = permit.orElseThrow()) {
          if (interval.isEmpty() || cache.due(board, interval.orElseThrow())) {
            cache.refresh(board);
          }
        } finally {
          running.remove(board.id());
        }
      });
      return true;
    } catch (final RuntimeException | Error failure) {
      running.remove(board.id());
      permit.orElseThrow().close();
      throw failure;
    }
  }
}
