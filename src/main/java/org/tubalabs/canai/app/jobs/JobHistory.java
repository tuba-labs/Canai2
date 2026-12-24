package org.tubalabs.canai.app.jobs;

import java.time.Instant;
import java.util.ArrayDeque;
import java.util.Deque;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import org.springframework.context.event.EventListener;
import org.springframework.stereotype.Component;
import org.tubalabs.canai.app.board.registration.BoardBaseDbo;
import org.tubalabs.canai.app.restart.OwnershipAcquired;

@Component
public final class JobHistory {
  private final Map<Key, History> histories = new ConcurrentHashMap<>();

  @EventListener(OwnershipAcquired.class)
  void clear() {
    histories.clear();
  }

  public History forJob(BoardBaseDbo board, BoardJob job) {
    return histories.computeIfAbsent(new Key(board.id(), job), ignored -> new History());
  }

  private record Key(String board, BoardJob job) {
  }

  public record Run(Instant at, String status, String message) {
  }

  public static final class History {
    private final Deque<Run> runs = new ArrayDeque<>();
    private Instant start;
    private Instant finished = Instant.MIN;

    public synchronized boolean due(Instant now, int interval) {
      return !running() && (interval == 0 || !finished.plusSeconds(interval).isAfter(now));
    }

    public synchronized boolean start(Instant now, int interval) {
      if (!due(now, interval)) {
        return false;
      }
      start = now;
      return true;
    }

    public synchronized boolean running() {
      return start != null;
    }

    /** A restart interrupted this check. Leave its last completed run and due time intact. */
    synchronized void defer() {
      start = null;
    }

    synchronized void interrupted(Instant at) {
      // Restoring this run must not postpone the next check on each handover.
      start = at;
      finish(at, "Interrupted", "Application restart interrupted discovery. "
          + "The next scheduled check will retry automatically.");
    }

    public synchronized List<Run> list() {
      return List.copyOf(runs);
    }

    public synchronized void finish(Instant now, String status, String message) {
      runs.addFirst(new Run(start, status, message));
      if (runs.size() > 20) {
        runs.removeLast();
      }
      finished = now;
      start = null;
    }
  }
}
