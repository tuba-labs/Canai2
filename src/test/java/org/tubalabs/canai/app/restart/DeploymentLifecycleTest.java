package org.tubalabs.canai.app.restart;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;

import java.io.IOException;
import java.nio.file.Path;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.context.ApplicationEventPublisher;
import org.tubalabs.canai.app.runtime.CanaiRuntimeDirectory;
import org.tubalabs.canai.app.ticket.execution.WorkDrain;

class DeploymentLifecycleTest {
  @Test
  void ownershipCanReturnOnlyAfterCandidateHasRelinquishedIt(@TempDir Path home)
      throws Exception {
    final CanaiRuntimeDirectory runtime = new CanaiRuntimeDirectory(home.toString(), "");
    final RuntimeOwnership first = new RuntimeOwnership(runtime, true);
    final RuntimeOwnership second = new RuntimeOwnership(runtime, true);
    final WorkDrain work = mock(WorkDrain.class);
    final ApplicationEventPublisher events = mock(ApplicationEventPublisher.class);
    final RestartAdmission gate = new RestartAdmission();
    gate.starting();
    final DeploymentLifecycle original = new DeploymentLifecycle(first, gate, work, events);
    final RestartAdmission standby = new RestartAdmission();
    standby.starting();
    final DeploymentLifecycle candidate = new DeploymentLifecycle(second, standby, work, events);
    try {
      assertThat(runtime.path()).doesNotExist();
      assertThatThrownBy(candidate::activate).isInstanceOf(IllegalStateException.class);
      original.ready();
      candidate.ready();
      original.activate();
      original.commit();
      assertThatThrownBy(candidate::activate).isInstanceOf(IOException.class);
      assertThatThrownBy(() -> new RuntimeOwnership(runtime, false)).isInstanceOf(IOException.class);
      original.prepare();
      verify(work).prepare();
      original.relinquish();
      verify(work).checkpoint();
      candidate.activate();
      assertThat(standby.write()).isEmpty();
      assertThat(standby.worker()).isEmpty();
      assertThat(standby.read()).isEmpty();
      assertThatThrownBy(original::resume).isInstanceOf(IOException.class);
      candidate.retire();
      original.resume();
      try (final RestartAdmission.Permit permit = gate.worker().orElseThrow()) {
        assertThat(gate.status().workers()).isOne();
      }
      assertThatThrownBy(candidate::commit).isInstanceOf(IllegalStateException.class);
    } finally {
      second.release();
      first.release();
    }
  }
}
