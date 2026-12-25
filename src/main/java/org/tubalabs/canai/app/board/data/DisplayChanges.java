package org.tubalabs.canai.app.board.data;

import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ArrayBlockingQueue;
import java.util.concurrent.TimeUnit;

/** Index only pending invalidations. A publisher never calls a subscriber's renderer. */
public final class DisplayChanges {
  private final Map<String, Set<Subscription>> watchers = new HashMap<>();

  public synchronized void signal(String board) {
    for (final Subscription subscription : watchers.getOrDefault(board, Set.of())) {
      subscription.pending.offer(true);
    }
  }

  public synchronized Subscription subscribe(Set<String> boards) {
    final Subscription subscription = new Subscription(Set.copyOf(boards));
    for (final String board : subscription.boards) {
      watchers.computeIfAbsent(board, ignored -> new HashSet<>()).add(subscription);
    }
    return subscription;
  }

  public final class Subscription implements AutoCloseable {
    private final Set<String> boards;
    private final ArrayBlockingQueue<Boolean> pending = new ArrayBlockingQueue<>(1);

    private Subscription(Set<String> boards) {
      this.boards = boards;
    }

    /** Clear before pinning the next snapshot, never after reading or sending it. */
    public void beginRead() {
      pending.clear();
    }

    public boolean await(long millis) throws InterruptedException {
      return pending.poll(millis, TimeUnit.MILLISECONDS) != null;
    }

    @Override
    public void close() {
      synchronized (DisplayChanges.this) {
        for (final String board : boards) {
          final Set<Subscription> active = watchers.get(board);
          if (active != null && active.remove(this) && active.isEmpty()) {
            watchers.remove(board);
          }
        }
      }
    }
  }
}
