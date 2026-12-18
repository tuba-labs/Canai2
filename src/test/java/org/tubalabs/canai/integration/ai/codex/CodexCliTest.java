package org.tubalabs.canai.integration.ai.codex;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.tubalabs.canai.integration.ai.AIEffort;
import org.tubalabs.canai.integration.ai.AIModel;
import org.tubalabs.canai.integration.ai.EngineChoice;
import org.tubalabs.canai.integration.ai.HarnessRequest;
import org.tubalabs.canai.integration.ai.HarnessThread;

class CodexCliTest {
  @Test
  void passesTheEngineChoiceAndRunsReadOnly(@TempDir Path directory) throws Exception {
    final Path workspace = Files.createDirectory(directory.resolve("workspace"));
    final HarnessRequest request = new HarnessRequest(
        new EngineChoice(new AIModel("fixture-model"), AIEffort.EXTRA_HIGH),
        "prompt", workspace, directory);
    final Path response = directory.resolve("response.txt");
    final CodexCli cli = new CodexCli(mock(CodexCliSettingsService.class),
        FixtureCodex.javaExecutable().toString());
    final ProcessBuilder process = cli.process(request, response, List.of());

    assertThat(new CodexPathTool(cli).isAvailable()).isTrue();
    assertThat(process.directory()).isEqualTo(workspace.toFile());
    assertThat(process.command()).containsExactly(FixtureCodex.javaExecutable().toString(), "exec",
        "--sandbox", "read-only", "--skip-git-repo-check", "--json",
        "--output-last-message", response.toString(), "--model=fixture-model",
        "-c", "model_reasoning_effort='xhigh'", "-");
    assertThat(cli.appServer().command()).containsExactly(FixtureCodex.javaExecutable().toString(),
        "app-server", "--listen", "stdio://");
  }

  @Test
  void continuesAnExplicitReadOnlyThread(@TempDir Path directory) {
    final UUID id = UUID.randomUUID();
    final CodexCli cli = new CodexCli(mock(CodexCliSettingsService.class),
        FixtureCodex.javaExecutable().toString());
    for (final boolean fork : List.of(false, true)) {
      final HarnessRequest request = new HarnessRequest(new EngineChoice(null, null),
          "message", directory, directory, HarnessRequest.Access.READ_ONLY,
          update -> {}, Optional.of(new HarnessThread(id, fork)));
      assertThat(cli.process(request, directory.resolve("reply"), List.of()).command())
          .containsSubsequence("exec", "--sandbox", "read-only", "--json",
              fork ? "fork" : "resume", id.toString(), "-")
          .doesNotContain("--last", "--ephemeral");
    }
  }

  @Test
  void routesWorkspaceWriteApprovalsToAutomaticReview(@TempDir Path directory) {
    final HarnessRequest request = new HarnessRequest(new EngineChoice(null, null),
        "prompt", directory, directory, HarnessRequest.Access.WORKSPACE_WRITE);
    final Path response = directory.resolve("response.txt");
    final CodexCli cli = new CodexCli(mock(CodexCliSettingsService.class),
        FixtureCodex.javaExecutable().toString());
    final ProcessBuilder process = cli.process(request, response,
        List.of("-c", "otel.trace_exporter='none'"));

    assertThat(process.command()).containsExactly(FixtureCodex.javaExecutable().toString(), "exec",
        "--approve-for-me", "--skip-git-repo-check", "--json",
        "--output-last-message", response.toString(), "-c", "otel.trace_exporter='none'", "-");
  }

  @Test
  void readsTheSavedExecutableAndFallsBackWhenCleared(@TempDir Path directory) throws Exception {
    final CodexCliSettingsService settings = mock(CodexCliSettingsService.class);
    final CodexCli cli = new CodexCli(settings, FixtureCodex.javaExecutable().toString());
    when(settings.loadCliSettings()).thenReturn(Optional.of(
        new CodexCliSettingsDbo(directory.resolve("missing-codex").toString())));

    assertThat(cli.available()).isFalse();
    when(settings.loadCliSettings()).thenReturn(Optional.of(new CodexCliSettingsDbo(null)));
    assertThat(cli.available()).isTrue();
  }
}
