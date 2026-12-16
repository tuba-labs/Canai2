package org.tubalabs.canai.integration.ai.codex;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.awaitility.Awaitility.await;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import com.fasterxml.jackson.databind.ObjectMapper;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.List;
import java.util.OptionalInt;
import java.util.OptionalLong;
import java.util.concurrent.CancellationException;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.tubalabs.canai.integration.ai.AgentException;
import org.tubalabs.canai.integration.ai.EngineChoice;
import org.tubalabs.canai.integration.ai.Harness;
import org.tubalabs.canai.integration.ai.HarnessProgress;
import org.tubalabs.canai.integration.ai.HarnessRequest;
import org.tubalabs.canai.integration.ai.HarnessResult;
import org.tubalabs.canai.integration.ai.HarnessRun;
import org.tubalabs.canai.integration.ai.RunTiming;
import org.tubalabs.canai.integration.ai.TokenUsage;

class CodexHarnessTest {
  @TempDir
  Path directory;

  @Test
  void writesLiveLogsAndCompletesWithResponseAndUsage() throws Exception {
    final CompletableFuture<HarnessProgress> update = new CompletableFuture<>();
    final HarnessRequest base = request();
    final HarnessRequest request = new HarnessRequest(base.choice(), base.prompt(), directory,
        base.runDirectory(), base.access(), update::complete);
    final HarnessRun run = harness(request, "complete").start(request);
    try {
      final Path stdout = request.runDirectory().resolve("stdout.jsonl");
      final Path stderr = request.runDirectory().resolve("stderr.log");
      assertThat(update.get(5, TimeUnit.SECONDS))
          .isEqualTo(new HarnessProgress(OptionalInt.of(35), "Checking goals"));
      awaitOutput(stdout, "Checking goals");
      assertThat(run.progress()).hasValue(55);
      awaitOutput(stderr, "fixture diagnostic");
      final CompletableFuture<HarnessResult> abandonedWait = run.completion().toCompletableFuture();
      abandonedWait.cancel(false);
      assertThat(run.completion().toCompletableFuture()).isNotDone();

      await().atMost(Duration.ofSeconds(3))
          .until(() -> run.timing().orElseThrow().testMs() > 0);
      Files.createFile(request.runDirectory().resolve("release"));
      final HarnessResult result = run.completion().toCompletableFuture().get(5, TimeUnit.SECONDS);
      assertThat(result.response()).isEqualTo("Reply to " + request.prompt());
      assertThat(run.progress()).isEmpty();
      assertThat(result.usage()).contains(new TokenUsage(9, OptionalLong.of(4), 2));
      assertThat(result.usedEngine()).isEmpty();
      final RunTiming timing = run.timing().orElseThrow();
      assertThat(timing.testMs()).isPositive().isLessThanOrEqualTo(timing.elapsedMs());
      assertThat(timing.commandMs()).isZero();
      assertThat(timing.modelMs()).isEmpty();
      assertThat(run.timing()).contains(timing);
      assertThat(request.runDirectory().resolve("prompt.md")).hasContent(request.prompt());
      run.cancel();
      assertThat(run.completion().toCompletableFuture()).isCompletedWithValue(result);
    } finally {
      run.cancel();
    }
  }

  @Test
  void cancelsTheRunningProcessAndItsChild() throws Exception {
    final HarnessRequest request = request();
    final HarnessRun run = harness(request, "cancel").start(request);
    try {
      final String pids = awaitOutput(request.runDirectory().resolve("pids"), "\nready");
      final List<Long> processes = pids.lines().limit(2).map(Long::parseLong).toList();
      assertThat(processes).hasSize(2);

      run.cancel();
      run.cancel();

      assertThatThrownBy(() -> run.completion().toCompletableFuture().get(8, TimeUnit.SECONDS))
          .hasRootCauseInstanceOf(CancellationException.class);
      assertThat(processes).noneMatch(pid -> ProcessHandle.of(pid)
          .map(ProcessHandle::isAlive).orElse(false));
    } finally {
      run.cancel();
    }
  }

  @Test
  void reportsTheExitCodeAndPreservesDiagnostics() {
    final HarnessRequest request = request();
    final HarnessRun run = harness(request, "failure").start(request);

    assertThatThrownBy(() -> run.completion().toCompletableFuture().get(5, TimeUnit.SECONDS))
        .hasRootCauseInstanceOf(AgentException.class)
        .hasRootCauseMessage("Codex exited with code 23. See "
            + request.runDirectory().resolve("stderr.log"));
    assertThat(request.runDirectory().resolve("stderr.log")).hasContent("fixture diagnostic");
    assertThat(run.timing().orElseThrow().elapsedMs()).isPositive();
  }

  @Test
  void reportsLaunchFailureDirectly() {
    final HarnessRequest request = request();
    final Harness harness = new CodexHarness(
        new CodexCli(mock(CodexCliSettingsService.class),
            directory.resolve("missing-codex").toString()), new ObjectMapper(),
        mock(CodexModelCatalog.class));

    assertThat(harness.enabled()).isFalse();
    assertThatThrownBy(() -> harness.start(request))
        .isInstanceOf(AgentException.class).hasMessageContaining("executable is unavailable");
  }

  @Test
  void preservesAnExistingAttempt() throws IOException {
    final HarnessRequest request = request();
    final Path prompt = Files.createDirectories(request.runDirectory()).resolve("prompt.md");
    Files.writeString(prompt, "previous attempt");
    final CodexCli cli = mock(CodexCli.class);
    final Harness harness = new CodexHarness(
        cli, new ObjectMapper(), mock(CodexModelCatalog.class));

    assertThatThrownBy(() -> harness.start(request)).isInstanceOf(AgentException.class);
    assertThat(prompt).hasContent("previous attempt");
    verifyNoInteractions(cli);
  }

  @Test
  void rejectsAChoiceForADifferentHarness() {
    final HarnessRequest request = new HarnessRequest(new EngineChoice("other", null, null),
        "prompt", directory, directory.resolve("run"));
    final CodexCli cli = mock(CodexCli.class);
    final Harness harness = new CodexHarness(
        cli, new ObjectMapper(), mock(CodexModelCatalog.class));

    assertThatThrownBy(() -> harness.start(request)).isInstanceOf(AgentException.class)
        .hasMessageContaining("Expected codex");
    assertThat(request.runDirectory()).doesNotExist();
    verifyNoInteractions(cli);
  }

  private HarnessRequest request() {
    return new HarnessRequest(new EngineChoice(null, null), "Help with café\n",
        directory, directory.resolve("run with spaces"));
  }

  private static Harness harness(HarnessRequest request, String mode) {
    final CodexCli cli = mock(CodexCli.class);
    final Path response = request.runDirectory().resolve("response.txt");
    when(cli.process(eq(request), eq(response), anyList()))
        .thenReturn(FixtureCodex.command(mode, response).directory(request.workspace().toFile()));
    return new CodexHarness(cli, new ObjectMapper(), mock(CodexModelCatalog.class));
  }

  private static String awaitOutput(Path path, String expected) throws Exception {
    final long deadline = System.nanoTime() + Duration.ofSeconds(5).toNanos();
    while (System.nanoTime() < deadline) {
      if (Files.exists(path)) {
        final String content = Files.readString(path);
        if (content.contains(expected)) {
          return content;
        }
      }
      Thread.sleep(10);
    }
    throw new AssertionError("Timed out waiting for output in " + path);
  }
}
