package org.tubalabs.canai.integration.ai.codex;

import java.io.IOException;
import java.nio.file.Path;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;
import org.springframework.util.StringUtils;
import org.tubalabs.canai.integration.ai.AIEffort;
import org.tubalabs.canai.integration.ai.AgentException;
import org.tubalabs.canai.integration.ai.EngineChoice;
import org.tubalabs.canai.integration.ai.HarnessRequest;
import org.tubalabs.canai.integration.ai.HarnessRequest.Access;
import org.tubalabs.canai.integration.ai.McpConnection;

@Component
class CodexCli {
  private final CodexCliSettingsService settings;
  private final String defaultExecutable;

  CodexCli(CodexCliSettingsService settings,
      @Value("${CANAI_CODEX_EXECUTABLE:codex}") String defaultExecutable) {
    this.settings = settings;
    this.defaultExecutable = defaultExecutable.isBlank() ? "codex" : defaultExecutable;
  }

  boolean available() {
    try {
      return executable().isPresent();
    } catch (final AgentException e) {
      return false;
    }
  }

  static boolean automaticReview(Access access) {
    return access == Access.WORKSPACE_WRITE;
  }

  ProcessBuilder process(HarnessRequest request, Path response, List<String> telemetry) {
    final List<String> arguments = new ArrayList<>(List.of("exec"));
    // Non-interactive exec rejects approvals routed to a human.
    if (request.access() == Access.YOLO) {
      arguments.addAll(List.of("--dangerously-bypass-approvals-and-sandbox", "--ephemeral"));
    } else if (automaticReview(request.access())) {
      arguments.add("--approve-for-me");
      request.reportDirectory().ifPresent(path ->
          arguments.addAll(List.of("--add-dir", path.toAbsolutePath().toString())));
    } else if (request.operation() == HarnessRequest.Operation.DREAM) {
      arguments.addAll(List.of("--ephemeral", "--ignore-user-config", "--ignore-rules",
          "-c", "project_doc_max_bytes=0", "-c", "skills.include_instructions=false",
          "-c", "permissions.dream.filesystem={':minimal'='read',':workspace_roots'='read'}",
          "-c", "default_permissions='dream'", "-c", "approval_policy='never'",
          "-c", "web_search='disabled'", "-c", "agents.max_threads=1",
          "--disable", "memories", "--disable", "hooks", "--disable", "plugins"));
    } else if (request.operation() == HarnessRequest.Operation.TEXT_ONLY) {
      arguments.addAll(CodexTextOnly.options(request.runDirectory()));
    } else {
      arguments.addAll(List.of("--sandbox", "read-only"));
      if (request.operation() == HarnessRequest.Operation.YOLO_PLAN) {
        arguments.add("--ephemeral");
      }
    }
    arguments.addAll(List.of("--skip-git-repo-check", "--json",
        "--output-last-message", response.toString()));
    final EngineChoice choice = request.choice();
    if (choice.mode() != null) {
      arguments.add("--model=" + choice.mode().modelName());
    }
    if (choice.effort() != null) {
      final String effort = effort(choice.effort());
      arguments.addAll(List.of("-c", "model_reasoning_effort='" + effort + "'"));
    }
    arguments.addAll(telemetry);
    // Override the canonical server table for this invocation, including resume and fork.
    request.mcp().ifPresent(connection -> arguments.addAll(boardOptions(connection)));
    request.thread().ifPresent(thread -> {
      arguments.add(thread.fork() ? "fork" : "resume");
      arguments.add(thread.id().toString());
    });
    arguments.add("-");
    final ProcessBuilder process = command(arguments)
        .directory(request.workspace().toAbsolutePath().toFile());
    request.reportDirectory().ifPresent(path ->
        process.environment().put("CANAI_REPORT_DIR", path.toAbsolutePath().toString()));
    request.mcp().ifPresent(connection ->
        process.environment().put(McpConnection.TOKEN_ENV, connection.token()));
    return process;
  }

  ProcessBuilder appServer() {
    return appServer(Optional.empty(), List.of());
  }

  ProcessBuilder appServer(McpConnection connection) {
    return appServer(Optional.of(connection), List.of());
  }

  ProcessBuilder appServer(Optional<McpConnection> connection, List<String> telemetry) {
    if (connection.flatMap(McpConnection::leaseTimeout).isPresent()) {
      throw new AgentException("Read-only conversations cannot use a write connection.");
    }
    return server(connection, telemetry);
  }

  ProcessBuilder implementationServer(HarnessRequest request, List<String> telemetry) {
    final ProcessBuilder server = server(request.mcp(), telemetry);
    server.environment().put("CANAI_REPORT_DIR",
        request.reportDirectory().orElseThrow().toAbsolutePath().toString());
    return server;
  }

  private ProcessBuilder server(Optional<McpConnection> connection, List<String> telemetry) {
    final List<String> options = new ArrayList<>(telemetry);
    connection.ifPresent(value -> options.addAll(boardOptions(value)));
    options.addAll(List.of("app-server", "--listen", "stdio://"));
    final ProcessBuilder server = command(options);
    connection.ifPresent(value -> server.environment().put(McpConnection.TOKEN_ENV, value.token()));
    return server;
  }

  private static List<String> boardOptions(McpConnection connection) {
    return List.of("-c", server(connection), "-c",
        "shell_environment_policy.filters." + McpConnection.TOKEN_ENV + "='exclude'");
  }

  private static String server(McpConnection connection) {
    final String leases = connection.leaseTimeout().map(timeout ->
        ",tool_timeout_sec=" + Math.max(1, timeout.toSeconds())
            + ",omit_tools_from=['code_mode','deferred']").orElse("");
    return "mcp_servers.canai={url='" + connection.endpoint()
        + "',bearer_token_env_var='" + McpConnection.TOKEN_ENV
        + "',required=true,startup_timeout_sec=60" + leases + "}";
  }

  static String effort(AIEffort effort) {
    return effort == AIEffort.EXTRA_HIGH ? "xhigh" : effort.name().toLowerCase(Locale.ROOT);
  }

  private ProcessBuilder command(List<String> arguments) {
    final Path binary = executable().orElseThrow(() -> new AgentException(
        "Codex executable is unavailable. Set its path in Harnesses or CANAI_CODEX_EXECUTABLE."));
    final List<String> command = new ArrayList<>(arguments);
    command.addFirst(binary.toString());
    final ProcessBuilder builder = new ProcessBuilder(command);
    builder.environment().remove("CANAI_REPORT_DIR");
    builder.environment().remove(McpConnection.TOKEN_ENV);
    builder.environment().remove("GH_TOKEN");
    builder.environment().remove("GITHUB_TOKEN");
    builder.environment().remove("CANAI_GITHUB_APP_PRIVATE_KEY_FILE");
    return builder;
  }

  private Optional<Path> executable() {
    final String executable = configured().map(CodexCliSettingsDbo::codexExecutable)
        .filter(StringUtils::hasText).orElse(defaultExecutable);
    return CodexExecutable.find(executable);
  }

  Duration runTimeout() {
    return Duration.ofSeconds(configured().map(CodexCliSettingsDbo::runTimeoutSeconds)
        .orElse(CodexCliSettingsDbo.DEFAULT_RUN_TIMEOUT_SECONDS));
  }

  private Optional<CodexCliSettingsDbo> configured() {
    try {
      return settings.loadCliSettings();
    } catch (final IOException e) {
      throw new AgentException("Could not read Codex harness settings.", e);
    }
  }
}
