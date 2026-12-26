package org.tubalabs.canai.app.restart;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.awaitility.Awaitility.await;

import java.time.Duration;
import java.util.Optional;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.tubalabs.canai.app.restart.RestartAdmission.Operation;
import org.tubalabs.canai.app.restart.RestartAdmission.Permit;
import org.tubalabs.canai.app.restart.RestartAdmission.Phase;

@Timeout(10)
class RestartAdmissionTest {
  private final RestartAdmission admission = new RestartAdmission();

  @Test
  void upgradeReservesAllWorkerStartsAndWaitsWithoutDetaching() throws Exception {
    final Permit worker = admission.worker().orElseThrow();
    final Permit chat = admission.interactive(Operation.INVESTIGATION);
    chat.allowHandover();
    final Permit upgrade = admission.reserveUpgrade().orElseThrow();
    assertThat(admission.reserveUpgrade()).isEmpty();
    assertThat(admission.worker()).isEmpty();
    assertThat(admission.recovery()).isEmpty();
    assertThat(admission.background()).isEmpty();
    try (final ExecutorService threads = Executors.newVirtualThreadPerTaskExecutor()) {
      final Future<?> drain = blocked(threads, () -> admission.prepare(false));
      assertThat(admission.status().phase()).isEqualTo(Phase.TICKETS);
      assertThat(admission.detaching()).isFalse();
      assertThat(admission.detachingCalls()).isFalse();
      worker.close();
      assertThat(drain.isDone()).isFalse();
      chat.close();
      drain.get(2, TimeUnit.SECONDS);
    }
    admission.configure(new WorkSettingsDbo(true, false, "Maintenance"));
    admission.open();
    upgrade.close();
    assertThat(admission.worker()).isEmpty();
    assertThat(admission.status().reason()).isEqualTo("Maintenance");
  }

  @Test
  void onlyRetainedTurnsCanPassPreparationAndTheyStayConnectedUntilWritesFinish()
      throws Exception {
    final Permit retained = admission.interactive(Operation.INVESTIGATION);
    final Permit local = admission.interactive(Operation.INVESTIGATION);
    retained.allowHandover();
    try (final ExecutorService tasks = Executors.newVirtualThreadPerTaskExecutor()) {
      final Future<?> preparing = blocked(tasks, admission::prepare);
      assertThat(admission.status().operations()).containsEntry(Operation.INVESTIGATION, 2);
      assertThat(admission.detachingCalls()).isFalse();
      local.close();
      preparing.get(2, TimeUnit.SECONDS);
      assertThat(admission.status().operations()).containsEntry(Operation.INVESTIGATION, 1);
      assertThat(admission.status().aiPaused()).isFalse();
      assertThat(admission.detachingCalls()).isFalse();
      final Permit write = admission.write().orElseThrow();
      final Permit delivery = admission.reconciliation().orElseThrow();
      admission.request();
      final Future<?> sealing = blocked(tasks, admission::seal);
      assertThat(admission.detachingCalls()).isFalse();
      write.close();
      assertThat(admission.detachingCalls()).isFalse();
      delivery.close();
      assertThat(admission.detachingCalls()).isTrue();
      assertThat(sealing.isDone()).isFalse();
      retained.close();
      sealing.get(2, TimeUnit.SECONDS);
      assertThat(admission.read()).isEmpty();
    }
  }

  @Test
  void managedHandoverClosesNewOperationsEvenIfAnInteractiveRequestIsStillRunning()
      throws Exception {
    final Permit worker = admission.worker().orElseThrow();
    admission.beginPreparation();
    assertThat(admission.status().phase()).isEqualTo(Phase.TICKETS);
    assertThat(admission.status().handover()).isTrue();
    assertThat(admission.status().aiPaused()).isFalse();
    admission.interactive(Operation.INVESTIGATION).close();
    assertThat(admission.worker()).isEmpty();
    assertThat(admission.background()).isEmpty();
    worker.close();
    final Permit delivery = admission.reconciliation().orElseThrow();
    admission.awaitPrepared();
    assertThat(admission.worker()).isEmpty();
    assertThat(admission.status().aiPaused()).isFalse();
    final Permit interactive = admission.interactive(Operation.ADVICE);
    admission.request();
    assertThat(admission.reconciliation()).isEmpty();
    assertThat(admission.write()).isEmpty();
    assertThatThrownBy(() -> admission.interactive(Operation.ADVICE))
        .isInstanceOf(RestartPendingException.class);
    interactive.close();
    delivery.close();
    admission.seal();
    admission.open();
    assertThat(admission.status().handover()).isFalse();
    admission.worker().orElseThrow().close();
    admission.reconciliation().orElseThrow().close();
  }

  @Test
  void preparesWithWritesOpenThenWaitsForTheFinalRequestAndLazyReads() throws Exception {
    final Permit worker = admission.worker().orElseThrow();
    final Permit synchronization = admission.background().orElseThrow();
    final Permit first = admission.write().orElseThrow();
    try (final ExecutorService executor = Executors.newVirtualThreadPerTaskExecutor()) {
      final Future<?> preparing = blocked(executor, admission::prepare);
      assertThat(admission.status().phase()).isEqualTo(Phase.TICKETS);
      assertThat(admission.worker()).isEmpty();
      assertThat(admission.background()).isEmpty();
      final Permit ai = admission.interactive(Operation.REWRITE);
      worker.close();
      assertThat(admission.status().phase()).isEqualTo(Phase.AI);
      assertThat(admission.status().aiPaused()).isTrue();
      assertThatThrownBy(() -> admission.interactive(Operation.REWRITE))
          .isInstanceOf(RestartPendingException.class);
      final Permit later = admission.write().orElseThrow();
      first.close();
      ai.close();
      assertThat(preparing.isDone()).isFalse();
      assertThat(admission.status().phase()).isEqualTo(Phase.NORMAL);
      assertThat(admission.status().aiPaused()).isTrue();
      assertThatThrownBy(() -> admission.interactive(Operation.INVESTIGATION))
          .isInstanceOf(RestartPendingException.class);
      synchronization.close();
      preparing.get(2, TimeUnit.SECONDS);
      assertThat(admission.status().aiPaused()).isFalse();
      final Permit read = admission.read().orElseThrow();
      admission.request();
      assertThat(admission.write()).isEmpty();
      final Future<?> parked = blocked(executor, admission::seal);
      try {
        admission.read().orElseThrow().close();
        assertThat(parked.isDone()).isFalse();
        later.close();
        await().pollDelay(Duration.ZERO).pollInterval(Duration.ofMillis(10)).until(() -> {
          final Optional<Permit> probe = admission.read();
          probe.ifPresent(Permit::close);
          return probe.isEmpty();
        });
        assertThat(parked.isDone()).isFalse();
      } finally {
        later.close();
        read.close();
      }
      parked.get(2, TimeUnit.SECONDS);
      assertThat(admission.read()).isEmpty();
      admission.open();
      try (final Permit resumed = admission.write().orElseThrow()) {
        assertThat(admission.status().phase()).isEqualTo(Phase.NORMAL);
      }
    }
  }

  @ParameterizedTest
  @EnumSource(Operation.class)
  void everyInteractiveOperationDrainsBeforeHandover(Operation operation) throws Exception {
    final Permit active = admission.interactive(operation);
    try (final ExecutorService threads = Executors.newVirtualThreadPerTaskExecutor()) {
      final Future<?> preparing;
      try {
        preparing = blocked(threads, admission::prepare);
        assertThat(admission.detaching()).isTrue();
        assertThat(preparing.isDone()).isFalse();
        assertThatThrownBy(() -> admission.interactive(operation))
            .isInstanceOf(RestartPendingException.class);
      } finally {
        active.close();
      }
      preparing.get(2, TimeUnit.SECONDS);
    }
  }

  @Test
  void skipsEmptyPhasesAndNeverReopens() throws InterruptedException {
    admission.request();
    admission.request();
    admission.awaitIdle();
    assertThat(admission.status().phase()).isEqualTo(Phase.RESTARTING);
    assertThat(admission.worker()).isEmpty();
    assertThat(admission.write()).isEmpty();
    assertThatThrownBy(() -> admission.interactive(Operation.REWRITE))
        .isInstanceOf(RestartPendingException.class);
  }

  @Test
  void onlyTheLastPermitClosesEachGate() throws Exception {
    final Permit worker = admission.worker().orElseThrow();
    final Permit other = admission.worker().orElseThrow();
    admission.request();
    worker.close();
    worker.close();
    assertThat(admission.status().workers()).isOne();
    assertThat(admission.status().aiPaused()).isFalse();
    assertThat(admission.worker()).isEmpty();
    final Permit chat = admission.interactive(Operation.INVESTIGATION);
    final Permit rewrite = admission.interactive(Operation.REWRITE);
    other.close();
    admission.request();
    assertThat(admission.status().phase()).isEqualTo(Phase.AI);
    chat.close();
    assertThat(admission.status().operations()).containsOnlyKeys(Operation.REWRITE);
    final Permit write = admission.write().orElseThrow();
    rewrite.close();
    assertThat(admission.write()).isEmpty();
    try (final ExecutorService threads = Executors.newVirtualThreadPerTaskExecutor()) {
      final Future<?> ready;
      try {
        ready = blocked(threads, admission::awaitIdle);
        assertThat(ready.isDone()).isFalse();
      } finally {
        write.close();
      }
      ready.get(2, TimeUnit.SECONDS);
    }
  }

  private static Future<?> blocked(ExecutorService executor, Drain drain) throws Exception {
    final CompletableFuture<Thread> started = new CompletableFuture<>();
    final Future<?> result = executor.submit(() -> {
      started.complete(Thread.currentThread());
      drain.run();
      return null;
    });
    try {
      final Thread worker = started.get(2, TimeUnit.SECONDS);
      await().pollDelay(Duration.ZERO).pollInterval(Duration.ofMillis(10))
          .atMost(Duration.ofSeconds(2))
          .until(() -> worker.getState() == Thread.State.WAITING || result.isDone());
      assertThat(result.isDone()).isFalse();
      return result;
    } catch (final AssertionError | Exception failure) {
      result.cancel(true);
      throw failure;
    }
  }

  @FunctionalInterface
  private interface Drain {
    void run() throws InterruptedException;
  }

  @Test
  void simultaneousCompletionAndAdmissionAlwaysAgreeOnWhatRemains() throws Exception {
    try (final ExecutorService threads = Executors.newVirtualThreadPerTaskExecutor()) {
      for (int round = 0; round < 50; round++) {
        final RestartAdmission gate = new RestartAdmission();
        final Permit worker = gate.worker().orElseThrow();
        final Permit chat = gate.interactive(Operation.INVESTIGATION);
        gate.request();
        final CyclicBarrier start = new CyclicBarrier(2);
        final Future<?> lastWorker = threads.submit(() -> {
          start.await();
          worker.close();
          return null;
        });
        start.await();
        try {
          final Permit admitted = gate.interactive(Operation.PRICING);
          lastWorker.get();
          assertThat(gate.status().operations()).containsEntry(Operation.PRICING, 1);
          admitted.close();
        } catch (final RestartPendingException closed) {
          assertThat(gate.status().workers()).isZero();
        }
        final Future<?> lastChat = threads.submit(() -> {
          start.await();
          chat.close();
          return null;
        });
        start.await();
        final Optional<Permit> write = gate.write();
        if (write.isEmpty()) {
          assertThat(gate.status().phase()).isEqualTo(Phase.RESTARTING);
        }
        lastChat.get();
        assertThat(gate.write()).isEmpty();
        write.ifPresent(Permit::close);
        gate.awaitIdle();
      }
    }
  }
}
