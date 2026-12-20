package org.tubalabs.canai.app.notification.matrix;

import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.CompletableFuture;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.tubalabs.canai.app.ai.HarnessRunManager;
import org.tubalabs.canai.app.notification.matrix.MatrixSdkInstallation.Status;
import org.tubalabs.canai.app.restart.RestartAdmission;
import org.tubalabs.canai.app.restart.RestartAdmission.Operation;
import org.tubalabs.canai.app.settings.BoardSettingsManager;
import org.tubalabs.canai.integration.ai.Harness;
import org.tubalabs.canai.integration.ai.HarnessRegistry;
import org.tubalabs.canai.integration.ai.HarnessResult;
import org.tubalabs.canai.integration.ai.HarnessRun;
import org.tubalabs.canai.integration.notification.matrix.session.MatrixSdkStorage;

class MatrixSdkInstallationTest {
  private final Harness codex = mock(Harness.class);
  private final MatrixSdkStorage storage = mock(MatrixSdkStorage.class);
  private final RestartAdmission admission = new RestartAdmission();
  private MatrixSdkInstallation installation;

  @BeforeEach
  void setup(@TempDir Path temp) throws IOException {
    when(codex.id()).thenReturn("codex");
    when(codex.runTimeout()).thenReturn(Duration.ofSeconds(5));
    when(storage.prepare()).thenAnswer(call -> Files.createTempDirectory(temp, "attempt"));
    final HarnessRunManager runs = new HarnessRunManager(mock(BoardSettingsManager.class));
    final HarnessRegistry harnesses = new HarnessRegistry(List.of(codex));
    installation = new MatrixSdkInstallation(
        new MatrixSdkMaintenance(harnesses, runs, storage), admission);
  }

  @Test
  void retriesAfterUnavailableFailureAndFailedVerification() throws IOException {
    assertThat(attempt().message()).contains("Codex unavailable");
    verify(codex, never()).start(any());
    when(codex.enabled()).thenReturn(true);
    final HarnessRun run = mock(HarnessRun.class);
    when(codex.start(any())).thenReturn(run);
    when(run.completion()).thenReturn(reply("private diagnostic"));
    assertThat(attempt().message()).contains("Installation failed").doesNotContain("private");
    verify(storage, never()).publish(any());
    when(run.completion()).thenReturn(reply("INSTALLED"));
    when(storage.publish(any())).thenReturn(false, true);
    assertThat(attempt().message()).contains("verification failed");
    final Status before = installation.status();
    final Status ready = attempt();
    assertThat(ready.ready()).isTrue();
    assertThat(ready.percent()).isEqualTo(100);
    assertThat(installation.start(ready.revision())).isEqualTo(ready);
    installation.required(before);
    assertThat(installation.status()).isEqualTo(ready);
    installation.required(ready);
    assertThat(installation.status().ready()).isFalse();
  }

  @Test
  void retainsExclusiveOwnershipAndRestartPermitUntilTimedOutProcessStops() {
    final CompletableFuture<HarnessResult> done = new CompletableFuture<>();
    final HarnessRun slow = mock(HarnessRun.class);
    when(slow.completion()).thenReturn(done);
    when(codex.enabled()).thenReturn(true);
    when(codex.runTimeout()).thenReturn(Duration.ofMillis(1));
    when(codex.start(any())).thenReturn(slow);
    final Status started = installation.start(installation.status().revision());
    try {
      await().untilAsserted(() -> verify(slow).cancel());
      assertThat(installation.start(started.revision())).isEqualTo(started);
      assertThat(admission.status().operations()).containsEntry(Operation.MATRIX_SDK, 1);
      verify(codex).start(any());
    } finally {
      done.cancel(false);
    }
    await().until(() -> admission.status().operations().isEmpty());
    assertThat(installation.status().message()).contains("timed out");
    assertThat(installation.status().running()).isFalse();
  }

  private Status attempt() {
    installation.start(installation.status().revision());
    await().until(() -> !installation.status().running());
    return installation.status();
  }

  private static CompletableFuture<HarnessResult> reply(String text) {
    return CompletableFuture.completedFuture(
        new HarnessResult(text, Optional.empty(), Optional.empty()));
  }
}
