package org.tubalabs.canai.app.board.activity;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

@Component
@RequiredArgsConstructor
public final class BoardActivity {
  private static final Duration EMPTY = Duration.ofMinutes(10);
  private static final Duration IDLE = Duration.ofMinutes(30);
  private final Clock clock;
  private final Map<String, Window> windows = new HashMap<>();

  public BoardActivity() {
    this(Clock.systemUTC());
  }

  private Window window(String board) {
    return windows.computeIfAbsent(board, key -> new Window(clock.instant()));
  }

  public synchronized boolean paused(String board) {
    return window(board).expired(clock.instant());
  }

  public synchronized void written(String board) {
    final Window window = window(board);
    final Instant now = clock.instant();
    if (!window.expired(now)) {
      window.lastWrite = now;
    }
  }

  public synchronized void pause(String board) {
    window(board).paused = true;
  }

  public synchronized void opened(String board) {
    final Window window = window(board);
    window.lastWrite = clock.instant();
    window.disconnected = window.lastWrite;
    window.paused = false;
  }

  public synchronized Subscription subscribe(String board) {
    final Window window = window(board);
    // A transport retry at the deadline cannot erase the preceding gap.
    window.expired(clock.instant());
    window.subscribers++;
    return new Subscription(window);
  }

  public final class Subscription implements AutoCloseable {
    private Window owner;

    private Subscription(Window owner) {
      this.owner = owner;
    }

    @Override
    public void close() {
      synchronized (BoardActivity.this) {
        if (owner != null && --owner.subscribers == 0) {
          owner.disconnected = clock.instant();
        }
        owner = null;
      }
    }
  }

  synchronized List<BoardActivityDbo> snapshot() {
    final Instant now = clock.instant();
    return windows.entrySet().stream().map(entry -> {
      final Window window = entry.getValue();
      return new BoardActivityDbo(entry.getKey(), window.lastWrite,
          window.subscribers == 0 ? window.disconnected : now, window.expired(now));
    }).toList();
  }

  synchronized void restore(List<BoardActivityDbo> saved) {
    windows.clear();
    for (final BoardActivityDbo item : saved) {
      final Window window = new Window(item.lastWrite());
      window.disconnected = item.disconnected();
      window.paused = item.paused();
      windows.put(item.board(), window);
    }
  }

  private static final class Window {
    private Instant lastWrite;
    private Instant disconnected;
    private int subscribers;
    private boolean paused;

    Window(Instant now) {
      lastWrite = now;
      disconnected = now;
    }

    boolean expired(Instant now) {
      if (!now.isBefore(lastWrite.plus(IDLE))
          || subscribers == 0 && !now.isBefore(disconnected.plus(EMPTY))) {
        paused = true;
      }
      return paused;
    }
  }
}
