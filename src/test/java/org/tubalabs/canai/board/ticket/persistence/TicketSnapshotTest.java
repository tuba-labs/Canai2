package org.tubalabs.canai.board.ticket.persistence;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.awaitility.Awaitility.await;

import java.time.Duration;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.locks.AbstractQueuedSynchronizer;
import java.util.concurrent.locks.LockSupport;
import org.junit.jupiter.api.Test;
import org.tubalabs.canai.board.ticket.TicketDbo;
import org.tubalabs.canai.board.ticket.TicketId;
import org.tubalabs.canai.board.ticket.boardstate.TicketStatus;

class TicketSnapshotTest extends TicketRepositoryFixture {
  @Test
  void readersShareOneTicketAndExcludeWritersUntilTheSnapshotEnds() throws Exception {
    final TicketDbo draft = create();
    final TicketId id = draft.id();
    final CountDownLatch started = new CountDownLatch(1);
    final CountDownLatch finish = new CountDownLatch(1);
    try (final ExecutorService workers = Executors.newVirtualThreadPerTaskExecutor()) {
      final Future<String> first = workers.submit(() -> store.readSnapshot(id, () -> {
        started.countDown();
        try {
          assertThat(finish.await(5, TimeUnit.SECONDS)).isTrue();
        } catch (final InterruptedException e) {
          throw new AssertionError(e);
        }
        return store.metadata(id).title();
      }));
      final Future<TicketDbo> writer;
      try {
        assertThat(started.await(2, TimeUnit.SECONDS)).isTrue();
        final Future<String> second = workers.submit(() ->
            store.readSnapshot(id, () -> store.tickets().find(id).orElseThrow().title()));
        assertThat(second.get(2, TimeUnit.SECONDS)).isEqualTo(draft.title());
        final CompletableFuture<Thread> writing = new CompletableFuture<>();
        writer = workers.submit(() -> {
          final TicketDbo revised = draft.toBuilder().title("Revised").build();
          writing.complete(Thread.currentThread());
          return store.tickets().saveTicket(revised);
        });
        final Thread saving = writing.get(2, TimeUnit.SECONDS);
        await().pollDelay(Duration.ZERO).pollInterval(Duration.ofMillis(10))
            .atMost(Duration.ofSeconds(2)).until(() -> writer.isDone()
                || LockSupport.getBlocker(saving) instanceof AbstractQueuedSynchronizer lock
                && lock.isQueued(saving));
        assertThat(writer.isDone()).isFalse();
      } finally {
        finish.countDown();
      }
      assertThat(first.get(2, TimeUnit.SECONDS)).isEqualTo(draft.title());
      final TicketDbo saved = writer.get(2, TimeUnit.SECONDS);
      assertThat(saved.title()).isEqualTo("Revised");
      assertThat(store.tickets().find(id)).contains(saved);
    }
    assertThatThrownBy(() -> store.readSnapshot(id, () ->
        store.goals().add(id, 0, "Test", "Cannot write")))
        .isInstanceOf(IllegalStateException.class);
  }

  @Test
  void invalidatesOnlyTheChangedTicketIncludingChildEditsAndRefresh() {
    final TicketDbo one = create();
    final TicketDbo two = create();
    final Map<TicketId, UUID> before = store.activeRevisions();
    store.goals().add(one.id(), 0, "Tester", "Example");
    assertThat(store.metadata(one.id()).version()).isEqualTo(one.version());
    final Map<TicketId, UUID> after = store.activeRevisions();
    assertThat(after.get(one.id())).isNotEqualTo(before.get(one.id()));
    assertThat(after.get(two.id())).isEqualTo(before.get(two.id()));
    assertThat(store.activeRevisions()).isEqualTo(after);
    store.refresh();
    assertThat(store.activeRevisions().get(one.id())).isNotEqualTo(after.get(one.id()));
    final TicketDbo done = store.tickets().saveTicket(one.toBuilder()
        .status(TicketStatus.DONE).build());
    assertThat(store.activeRevisions()).doesNotContainKey(one.id());
    store.tickets().saveTicket(done.toBuilder().status(TicketStatus.TODO).build());
    assertThat(store.activeRevisions()).containsKey(one.id());
  }
}
