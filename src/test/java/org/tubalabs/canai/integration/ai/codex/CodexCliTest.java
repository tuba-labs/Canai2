package org.tubalabs.canai.integration.ai.codex;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import java.net.URI;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.tubalabs.canai.integration.ai.AIEffort;
import org.tubalabs.canai.integration.ai.AIModel;
import org.tubalabs.canai.integration.ai.AgentException;
import org.tubalabs.canai.integration.ai.EngineChoice;
import org.tubalabs.canai.integration.ai.HarnessRequest;
import org.tubalabs.canai.integration.ai.HarnessThread;
import org.tubalabs.canai.integration.ai.McpConnection;
import org.tubalabs.canai.integration.node.NodeTools;

class CodexCliTest {
  @Test
  void confinesMatrixMaintenanceToStagingAndReleaseDownloads(@TempDir Path directory) {
    final CodexCli cli = new CodexCli(mock(CodexCliSettingsService.class),
        FixtureCodex.javaExecutable().toString());
    final HarnessRequest request = new HarnessRequest(new EngineChoice("codex", null, null),
        "fixture", directory.resolve("workspace"), directory, HarnessRequest.Access.MATRIX_SDK);
    final ProcessBuilder process = cli.process(request, directory.resolve("reply"), List.of());
    assertThat(process.command()).contains("--ephemeral", "--strict-config", "--ignore-rules",
        "--ignore-user-config", "--skip-git-repo-check", "approval_policy='never'",
        "default_permissions='matrix'", "features.network_proxy=true",
        "permissions.matrix.network.enabled=true", "mcp_servers={}", "features.apps=false",
        "permissions.matrix.filesystem={':minimal'='read',':workspace_roots'='write'}")
        .doesNotContain("--sandbox", "--approve-for-me", "--add-dir");
    assertThat(process.command().toString()).contains("registry.npmjs.org", "github.com",
        "release-assets.githubusercontent.com", "nodejs.org", "api.github.com",
        "windows.sandbox='mxc'").doesNotContain(":root", "'*'='allow'");
    process.environment().put("CANAI_MATRIX_TOKEN", "secret");
    process.environment().put("NODE_OPTIONS", "secret");
    CodexSdkSandbox.isolate(process, request);
    assertThat(process.environment()).doesNotContainKeys("CANAI_MATRIX_TOKEN", "NODE_OPTIONS",
        "CANAI_RUNTIME_DIR", McpConnection.TOKEN_ENV, "CANAI_REPORT_DIR");
    final NodeTools tools = new NodeTools(directory.resolve("tools/node"),
        directory.resolve("tools/npm/bin/npm-cli.js"));
    final ProcessBuilder reuse = cli.process(request.toBuilder().nodeTools(Optional.of(tools))
        .build(), directory.resolve("reply"), List.of());
    assertThat(reuse.environment()).containsEntry("CANAI_NODE", tools.executable().toString())
        .containsEntry("CANAI_NPM_CLI", tools.npmCli().toString())
        .containsEntry("TEMP", request.workspace().toString());
    assertThat(reuse.command().toString()).contains("'" + tools.executable() + "'='read'",
            "'" + directory.resolve("tools/npm") + "'='read'")
        .doesNotContain("'" + directory.resolve("tools") + "'=", ":root");
    assertThatThrownBy(() -> request.withMcp(new McpConnection(
        URI.create("http://localhost/mcp"), "secret", () -> {})))
        .isInstanceOf(IllegalArgumentException.class);
  }

  @Test
  void configuresOneBoardForResumedAndForkedRunsWithoutLeakingSecrets(@TempDir Path directory)
      throws Exception {
    final CodexCli cli = new CodexCli(mock(CodexCliSettingsService.class),
        FixtureCodex.javaExecutable().toString());
    final URI endpoint = URI.create("http://127.0.0.1:8081/mcp/boards/test");
    final McpConnection grant = new McpConnection(endpoint, "private-fixture", () -> {});
    final Path config = Files.createDirectory(directory.resolve(".codex")).resolve("config.toml");
    final String original = "[mcp_servers.canai]\nurl = '" + endpoint + "'\n";
    Files.writeString(config, original);
    for (final boolean fork : List.of(true, false)) {
      final HarnessThread thread = new HarnessThread(UUID.randomUUID(), fork);
      final HarnessRequest request = new HarnessRequest(new EngineChoice(null, null), "fixture",
          directory, directory, HarnessRequest.Access.READ_ONLY, update -> {}, Optional.of(thread))
          .withMcp(grant);
      final ProcessBuilder process = cli.process(request, directory.resolve("reply"), List.of());
      assertThat(process.command().stream().filter(arg -> arg.startsWith("mcp_servers.canai=")))
          .hasSize(1);
      assertThat(process.command()).contains("read-only", fork ? "fork" : "resume");
      assertThat(process.command().toString())
          .doesNotContain("tool_timeout_sec", "omit_tools_from");
      assertThat(process.command().toString()).doesNotContain(grant.token());
      assertThat(request.toString()).doesNotContain(grant.token());
      assertThat(process.environment()).containsEntry(McpConnection.TOKEN_ENV, grant.token());
      assertThat(Files.readString(config)).isEqualTo(original);
    }
    assertThat(cli.appServer().environment()).doesNotContainKey(McpConnection.TOKEN_ENV);
    final ProcessBuilder chat = cli.appServer(grant);
    assertThat(chat.command().stream().filter(arg -> arg.startsWith("mcp_servers.canai=")))
        .singleElement().asString().contains(endpoint.toString()).doesNotContain("tool_timeout_sec");
    assertThat(chat.command().toString()).doesNotContain(grant.token());
    assertThat(chat.environment()).containsEntry(McpConnection.TOKEN_ENV, grant.token());
  }

  @Test
  void configuresLongDirectCallsOnlyForManagedLeaseConnections(@TempDir Path directory) {
    final CodexCli cli = new CodexCli(mock(CodexCliSettingsService.class),
        FixtureCodex.javaExecutable().toString());
    final McpConnection connection = new McpConnection(
        URI.create("http://127.0.0.1:8081/mcp/boards/test"), "private-fixture",
        Optional.of(Duration.ofSeconds(725)), () -> {});
    final HarnessRequest request = new HarnessRequest(new EngineChoice(null, null),
        "fixture", directory, directory, HarnessRequest.Access.WORKSPACE_WRITE).withMcp(connection);
    final ProcessBuilder process = cli.process(request, directory.resolve("reply"), List.of());
    assertThat(process.command().stream().filter(arg -> arg.startsWith("mcp_servers.canai=")))
        .singleElement().asString().contains("tool_timeout_sec=725",
            "omit_tools_from=['code_mode','deferred']", "required=true")
        .doesNotContain(connection.token());
    assertThat(process.environment()).containsEntry(McpConnection.TOKEN_ENV, connection.token());
    assertThatThrownBy(() -> cli.appServer(connection)).isInstanceOf(AgentException.class);
  }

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
  void grantsOnlyTheImplementationReportDirectoryOutsideTheWorkspace(@TempDir Path directory) {
    final CodexCli cli = new CodexCli(mock(CodexCliSettingsService.class),
        FixtureCodex.javaExecutable().toString());
    final HarnessRequest base = new HarnessRequest(new EngineChoice(null, null), "fixture",
        directory.resolve("workspace"), directory.resolve("run"),
        HarnessRequest.Access.WORKSPACE_WRITE);
    final HarnessRequest implementation = base.toBuilder()
        .operation(HarnessRequest.Operation.IMPLEMENTATION).build();
    final Path reply = directory.resolve("reply");
    final ProcessBuilder process = cli.process(implementation, reply, List.of());
    final String report = directory.resolve("run/report").toString();
    assertThat(process.command()).containsSequence("--add-dir", report);
    assertThat(process.environment()).containsEntry("CANAI_REPORT_DIR", report);
    assertThat(cli.process(base, reply, List.of()).command()).doesNotContain("--add-dir");
    assertThatThrownBy(() -> implementation.toBuilder()
        .runDirectory(base.workspace().resolve("run")).build())
        .isInstanceOf(IllegalArgumentException.class);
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
