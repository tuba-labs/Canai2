package org.tubalabs.canai.app.board.data;

import java.io.IOException;
import java.time.Duration;
import lombok.RequiredArgsConstructor;
import org.tubalabs.canai.board.memories.MemoryService;
import org.tubalabs.canai.board.memories.MemorySuggestionService;
import org.tubalabs.canai.board.ticket.persistence.TicketGitRepoStorage;

/** One synchronization pass, with a shared wait budget for deliberate opens. */
@RequiredArgsConstructor
final class BoardCheckpoints {
  private final TicketGitRepoStorage store;
  private final MemoryService products;
  private final MemorySuggestionService reviews;
  private final boolean reconnect;
  private long remainingNanos = Duration.ofSeconds(2).toNanos();

  boolean history(Change checkpoint) throws IOException {
    do {
      synchronized (reviews) {
        synchronized (products) {
          // A category removal may have failed while we waited for the catalog.
          if (products.refreshRequired()) {
            return false;
          }
          if (store.checkpoint(() -> {
            checkpoint.run();
            return true;
          })) {
            return true;
          }
        }
      }
    } while (retry());
    return false;
  }

  boolean refresh() throws IOException {
    return refresh(() -> {});
  }

  boolean refresh(Change advance) throws IOException {
    do {
      synchronized (store.dependencies()) {
        synchronized (reviews) {
          synchronized (products) {
            if (store.checkpoint(() -> {
              advance.run();
              store.refresh();
              reviews.refresh(store);
              BoardTicketManager.migrateUsage(store);
              return true;
            })) {
              return true;
            }
          }
        }
      }
    } while (retry());
    return false;
  }

  // Ticket owners can need any of the monitors above. Drop them all before waiting,
  // then reacquire in order because another reader may have entered in the meantime.
  private boolean retry() throws IOException {
    if (!reconnect || remainingNanos <= 0) {
      return false;
    }
    final long start = System.nanoTime();
    final boolean available = store.awaitIndex(Duration.ofNanos(remainingNanos));
    remainingNanos -= System.nanoTime() - start;
    return available;
  }

  interface Change {
    void run() throws IOException;
  }
}
