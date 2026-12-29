package org.tubalabs.canai.integration.ai.codex;

import static java.nio.charset.StandardCharsets.UTF_8;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.awaitility.Awaitility.await;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.spy;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import com.fasterxml.jackson.databind.ObjectMapper;
import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.List;
import java.util.Optional;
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
import org.tubalabs.canai.integration.ai.codex.timing.CodexTiming;

class CodexHarnessTest {
  @TempDir
  Path directory;

  @Test
  void otherPlatformsUseTheOriginalBuilderWithoutWindowsJobs() throws IOException {
    final ProcessBuilder command = mock(ProcessBuilder.class);
    final Process launched = mock(Process.class);
    when(command.start()).thenReturn(launched);
    final CodexLauncher launcher = CodexLauncher.forPlatform(false);
    assertThat(launcher.start(command, false)).isSameAs(launched);
    assertThat(launcher.start(command, true)).isSameAs(launched);
  }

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

      await().pollDelay(Duration.ZERO).pollInterval(Duration.ofMillis(10))
          .atMost(Duration.ofSeconds(3))
          .until(() -> run.timing().orElseThrow().testMs() > 0);
      Files.createFile(request.runDirectory().resolve("release"));
      final HarnessResult result = run.completion().toCompletableFuture().get(5, TimeUnit.SECONDS);
      assertThat(result.response()).isEqualTo("Reply to " + request.prompt());
      assertThat(stderr).hasContent("fixture diagnostic");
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
  void reportsTheExitCodeAndPreservesDiagnostics() throws IOException {
    final HarnessRequest request = request();
    final CodexRunFiles files = CodexRunFiles.prepare(request);
    final Process process = mock(Process.class);
    final String output = "{\"type\":\"thread.started\"}\n";
    when(process.toHandle()).thenReturn(mock(ProcessHandle.class));
    when(process.getInputStream()).thenReturn(new ByteArrayInputStream(output.getBytes(UTF_8)));
    when(process.exitValue()).thenReturn(23);
    final CompletableFuture<Process> exit = new CompletableFuture<>();
    when(process.onExit()).thenReturn(exit);
    final CodexTiming timing = spy(new CodexTiming());
    when(timing.elapsedMs()).thenReturn(17L);
    final HarnessRun run = new CodexRun(process, files, new ObjectMapper(), timing,
        Optional.empty(), request, new CodexUsage());
    Files.writeString(files.stderr(), "fixture diagnostic");
    exit.complete(process);

    assertThatThrownBy(() -> run.completion().toCompletableFuture().get(5, TimeUnit.SECONDS))
        .hasRootCauseInstanceOf(AgentException.class)
        .hasRootCauseMessage("Codex exited with code 23. See "
            + request.runDirectory().resolve("stderr.log"));
    assertThat(request.runDirectory().resolve("stderr.log")).hasContent("fixture diagnostic");
    assertThat(files.stdout()).hasContent(output);
    assertThat(run.timing().orElseThrow().elapsedMs()).isEqualTo(17);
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
    return await().alias("output in " + path).pollDelay(Duration.ZERO)
        .pollInterval(Duration.ofMillis(10)).atMost(Duration.ofSeconds(5))
        .until(() -> Files.exists(path) ? Files.readString(path) : "",
            content -> content.contains(expected));
  }
}
