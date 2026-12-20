package org.tubalabs.canai.app.ticket.execution;

import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;

import java.util.List;
import java.util.Optional;
import java.util.concurrent.FutureTask;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.tubalabs.canai.app.ai.HarnessRunManager;
import org.tubalabs.canai.app.restart.RestartAdmission;
import org.tubalabs.canai.app.restart.RestartAdmission.Permit;
import org.tubalabs.canai.app.restart.RestartAdmission.Phase;
import org.tubalabs.canai.app.restart.RestartCheckpoint;

@Tag("automated-integration")
@Timeout(15)
class WorkDrainTest {
  @ParameterizedTest
  @ValueSource(booleans = {true, false})
  void handoverAndStandaloneShutdownWaitForAdmittedScans(boolean managed) throws Exception {
    final RestartAdmission admission = new RestartAdmission();
    final RestartCheckpoint checkpoint = mock(RestartCheckpoint.class);
    final WorkDrain work = new WorkDrain(Optional.empty(), admission, mock(HarnessRunManager.class),
        List.of(checkpoint));
    final FutureTask<Void> stopping = new FutureTask<>(() -> {
      if (managed) {
        work.checkpoint();
      } else {
        work.drain();
      }
      return null;
    });
    try (final Permit scan = admission.reconciliation().orElseThrow()) {
      if (managed) {
        work.prepare();
      }
      final Thread waiter = Thread.startVirtualThread(stopping);
      await().until(() -> admission.status().phase() == Phase.RESTARTING
          && (stopping.isDone() || waiter.getState() == Thread.State.WAITING));
      assertThat(admission.reconciliation()).isEmpty();
      assertThat(stopping.isDone()).isFalse();
      verifyNoInteractions(checkpoint);
    }
    stopping.get(2, TimeUnit.SECONDS);
    verify(checkpoint).save();
    assertThat(admission.reconciliation()).isEmpty();
    final Optional<Permit> read = admission.read();
    read.ifPresent(Permit::close);
    assertThat(read.isPresent()).isEqualTo(!managed);
  }
}
