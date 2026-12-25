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

class CodexCliTest {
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
        .singleElement().asString().contains("startup_timeout_sec=60", "tool_timeout_sec=725",
            "omit_tools_from=['code_mode','deferred']", "required=true")
        .doesNotContain(connection.token());
    assertThat(process.environment()).containsEntry(McpConnection.TOKEN_ENV, connection.token());
    final HarnessRequest write = request.toBuilder().workspace(directory.resolve("work"))
        .operation(HarnessRequest.Operation.IMPLEMENTATION).build();
    final ProcessBuilder live = cli.implementationServer(write, List.of());
    assertThat(live.command()).contains("app-server").containsAll(process.command().stream()
        .filter(arg -> arg.startsWith("mcp_servers.canai=")).toList());
    assertThat(live.environment()).containsEntry(McpConnection.TOKEN_ENV, connection.token())
        .containsEntry("CANAI_REPORT_DIR", write.reportDirectory().orElseThrow().toString());
    assertThatThrownBy(() -> cli.appServer(connection)).isInstanceOf(AgentException.class);
  }

  @Test
  void isolatesDreamsWithoutChangingCoding(@TempDir Path directory) {
    final CodexCli cli = new CodexCli(mock(CodexCliSettingsService.class),
        FixtureCodex.javaExecutable().toString());
    final HarnessRequest prompt = new HarnessRequest(new EngineChoice(null, null),
        "Inspect", directory, directory);
    final HarnessRequest dream = prompt.toBuilder().operation(HarnessRequest.Operation.DREAM)
        .build();
    assertThatThrownBy(() -> dream.toBuilder()
        .responseText(Optional.of((id, delta) -> {})).build())
        .isInstanceOf(IllegalArgumentException.class);
    assertThat(cli.process(dream, directory.resolve("reply"), List.of()).command())
        .contains("--ignore-user-config", "project_doc_max_bytes=0", "default_permissions='dream'",
            "permissions.dream.filesystem={':minimal'='read',':workspace_roots'='read'}");
    assertThat(cli.process(prompt, directory.resolve("reply"), List.of()).command())
        .contains("--sandbox", "read-only").doesNotContain("project_doc_max_bytes=0");
  }

  @Test
  void onlyYoloUsesUnrestrictedEphemeralExecution(@TempDir Path directory) {
    final CodexCli cli = new CodexCli(mock(CodexCliSettingsService.class),
        FixtureCodex.javaExecutable().toString());
    final HarnessRequest request = new HarnessRequest(new EngineChoice("codex", null, null),
        "fixture", directory, directory, HarnessRequest.Access.YOLO);
    final ProcessBuilder process = cli.process(request, directory.resolve("reply"), List.of());
    assertThat(process.command()).containsSubsequence("exec",
        "--dangerously-bypass-approvals-and-sandbox", "--ephemeral", "--json")
        .doesNotContain("--sandbox", "--approve-for-me", "--add-dir");
    assertThat(process.environment()).doesNotContainKeys("CANAI_REPORT_DIR", McpConnection.TOKEN_ENV);
    assertThatThrownBy(() -> request.toBuilder()
        .thread(Optional.of(new HarnessThread(UUID.randomUUID(), false))).build())
        .isInstanceOf(IllegalArgumentException.class);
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
  void isolatesTextOnlyTurns(@TempDir Path directory) {
    final CodexCli cli = new CodexCli(mock(CodexCliSettingsService.class),
        FixtureCodex.javaExecutable().toString());
    final Path run = directory.resolve("run with spaces");
    final HarnessRequest request = new HarnessRequest(new EngineChoice(null, null), "fixture",
        directory, run).toBuilder().operation(HarnessRequest.Operation.TEXT_ONLY).build();
    final ProcessBuilder process = cli.process(request, directory.resolve("reply"), List.of());
    assertThat(process.command()).contains(
        "model_instructions_file='''" + run.resolve("instructions.md") + "'''");
    assertThat(process.command()).contains("--ignore-user-config", "--ephemeral",
        "permissions.classify.filesystem={':workspace_roots'='read'}",
        "default_permissions='classify'", "approval_policy='never'",
        "skills.include_instructions=false", "mcp_servers={}", "project_doc_max_bytes=0",
        "web_search='disabled'")
        .doesNotContain("resume", "fork", "--add-dir", "--approve-for-me");
    for (final String feature : List.of("shell_tool", "unified_exec", "view_image", "apps",
        "multi_agent", "plugins", "memories", "hooks", "code_mode")) {
      assertThat(process.command()).containsSequence("--disable", feature);
    }
    assertThat(process.environment()).doesNotContainKey(McpConnection.TOKEN_ENV);
    assertThatThrownBy(() -> request.withMcp(mock(McpConnection.class)))
        .isInstanceOf(IllegalArgumentException.class);
    assertThatThrownBy(() -> request.toBuilder().access(HarnessRequest.Access.WORKSPACE_WRITE)
        .build()).isInstanceOf(IllegalArgumentException.class);
  }

  @Test
  void preventsGlobalInstructionsFromEnteringTextOnlyTurns(@TempDir Path directory)
      throws Exception {
    final Path home = Files.createDirectory(directory.resolve("home"));
    final Path run = Files.createDirectory(directory.resolve("run"));
    Files.writeString(home.resolve("AGENTS.md"), "Private guidance");
    assertThatThrownBy(() -> CodexTextOnly.prepare(run, home)).isInstanceOf(AgentException.class);
    assertThat(run).isEmptyDirectory();
    CodexTextOnly.prepare(run, Files.createDirectory(directory.resolve("empty")));
    assertThat(Files.readString(run.resolve("instructions.md"))).doesNotContain("Private");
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
