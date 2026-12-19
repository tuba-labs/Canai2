package org.tubalabs.canai.app.restart;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.Optional;
import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.tubalabs.canai.app.restart.RestartAdmission.Operation;
import org.tubalabs.canai.app.restart.RestartAdmission.Permit;
import org.tubalabs.canai.app.restart.RestartAdmission.Phase;

@Timeout(10)
class RestartAdmissionTest {
  private final RestartAdmission admission = new RestartAdmission();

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
      final Future<?> ready = threads.submit(() -> {
        admission.awaitIdle();
        return null;
      });
      try {
        assertThatThrownBy(() -> ready.get(100, TimeUnit.MILLISECONDS))
            .isInstanceOf(TimeoutException.class);
      } finally {
        write.close();
      }
      ready.get(2, TimeUnit.SECONDS);
    }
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
