package org.tubalabs.canai.app.notification.matrix;

import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.fasterxml.jackson.databind.json.JsonMapper;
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
import org.mockito.ArgumentCaptor;
import org.tubalabs.canai.app.ai.HarnessRunManager;
import org.tubalabs.canai.app.notification.matrix.MatrixSdkInstallation.Status;
import org.tubalabs.canai.app.restart.RestartAdmission;
import org.tubalabs.canai.app.restart.RestartAdmission.Operation;
import org.tubalabs.canai.app.settings.BoardSettingsManager;
import org.tubalabs.canai.integration.ai.Harness;
import org.tubalabs.canai.integration.ai.HarnessRegistry;
import org.tubalabs.canai.integration.ai.HarnessRequest;
import org.tubalabs.canai.integration.ai.HarnessResult;
import org.tubalabs.canai.integration.ai.HarnessRun;
import org.tubalabs.canai.integration.node.NodeTools;
import org.tubalabs.canai.integration.notification.matrix.session.MatrixRuntimeCheck;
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
        new MatrixSdkMaintenance(harnesses, runs, storage, JsonMapper.builder().build()), admission);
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
    when(run.completion()).thenReturn(reply("""
        {"status":"failed","operation":"native","cause":"tls","output":"private"}
        """));
    assertThat(attempt().message()).contains("Native binary", "certificate")
        .doesNotContain("private");
    verify(storage, never()).publish(any(), any(), any());
    when(run.completion()).thenReturn(reply("{\"status\":\"staged\"}"));
    when(storage.publish(any(), any(), any())).thenReturn(MatrixRuntimeCheck.SDK_FILES,
        MatrixRuntimeCheck.SDK_FILES, MatrixRuntimeCheck.READY);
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
  void reusesExistingToolsAndCorrectsAFailedNativeLoadInOneAttempt(@TempDir Path temp)
      throws IOException {
    final NodeTools tools = new NodeTools(temp.resolve("node"), temp.resolve("npm/bin/npm-cli.js"));
    when(storage.existing(any())).thenReturn(Optional.of(tools));
    when(codex.enabled()).thenReturn(true);
    final HarnessRun run = mock(HarnessRun.class);
    when(run.completion()).thenReturn(reply("{\"status\":\"staged\"}"));
    when(codex.start(any())).thenReturn(run);
    when(storage.publish(any(), any(), any())).thenReturn(MatrixRuntimeCheck.NATIVE_LOAD,
        MatrixRuntimeCheck.READY);
    assertThat(attempt().ready()).isTrue();
    final ArgumentCaptor<HarnessRequest> requests = ArgumentCaptor.forClass(HarnessRequest.class);
    verify(codex, times(2)).start(requests.capture());
    assertThat(requests.getAllValues()).allSatisfy(request -> {
      assertThat(request.nodeTools()).contains(tools);
      assertThat(request.prompt()).contains("Reuse", "CANAI_NPM_CLI").doesNotContain("dist/");
      assertThat(request.workspace()).doesNotExist();
    });
    assertThat(requests.getValue().prompt()).contains("Native SDK load failed");
  }

  @Test
  void provisionsManagedToolsWhenNpmProvesIncompatible(@TempDir Path temp) throws IOException {
    final NodeTools tools = new NodeTools(temp.resolve("node"), temp.resolve("npm/bin/npm-cli.js"));
    when(storage.existing(any())).thenReturn(Optional.of(tools));
    when(codex.enabled()).thenReturn(true);
    final HarnessRun first = mock(HarnessRun.class);
    final HarnessRun repair = mock(HarnessRun.class);
    when(codex.start(any())).thenReturn(first, repair);
    when(first.completion()).thenReturn(reply("""
        {"status":"failed","operation":"npm","cause":"incompatible","details":"private log"}
        """));
    when(repair.completion()).thenReturn(reply("{\"status\":\"staged\"}"));
    when(storage.publish(any(), any(), any())).thenReturn(MatrixRuntimeCheck.READY);
    assertThat(attempt().ready()).isTrue();
    final ArgumentCaptor<HarnessRequest> requests = ArgumentCaptor.forClass(HarnessRequest.class);
    verify(codex, times(2)).start(requests.capture());
    assertThat(requests.getValue().nodeTools()).isEmpty();
    assertThat(requests.getValue().prompt()).contains("nodejs.org/dist/", "--use-env-proxy",
        "package/LICENSE").doesNotContain("private log");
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
      assertThat(installation.start(started.revision()).revision()).isEqualTo(started.revision());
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
