package org.tubalabs.canai.app.deployment;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;
import org.tubalabs.canai.app.board.registration.BoardBaseDbo;
import org.tubalabs.canai.app.restart.RestartAdmission;
import org.tubalabs.canai.integration.git.MergeRefs;

/** Only the installed controller supplies the binding and publishes the running receipt. */
@Component
public class DeploymentLauncher {
  private final String boardId;
  private final Path state;
  private final ObjectMapper json;
  private final RestartAdmission admission;

  public DeploymentLauncher(@Value("${canai.test-deployment.board:}") String boardId,
      @Value("${canai.test-deployment.state:}") String state, ObjectMapper json,
      RestartAdmission admission) {
    this.boardId = state.isBlank() ? "" : boardId;
    this.state = Path.of(state);
    this.json = json;
    this.admission = admission;
  }

  public Optional<String> board() {
    return Optional.of(boardId).filter(id -> !id.isBlank());
  }

  public boolean manages(BoardBaseDbo board) {
    return board().filter(board.id()::equals).isPresent();
  }

  public boolean replaces(BoardBaseDbo board, List<String> command) {
    return manages(board) && launchesCanai(command);
  }

  public boolean launchesCanai(List<String> command) {
    if (board().isEmpty()) {
      return false;
    }
    for (int i = 1; i + 1 < command.size(); i++) {
      if ("-File".equalsIgnoreCase(command.get(i))) {
        return script().toString().equalsIgnoreCase(command.get(i + 1));
      }
    }
    return false;
  }

  public Optional<String> confirmed(BoardBaseDbo board, String branch) throws IOException {
    if (!manages(board)) {
      return Optional.empty();
    }
    final RunningDbo running = json.readValue(
        Files.readAllBytes(state.resolve("running.json")), RunningDbo.class);
    return Optional.ofNullable(running.commit()).filter(MergeRefs::validCommit)
        .filter(commit -> admission.status().instance().equals(running.instance())
            && boardId.equals(running.board()) && branch.equals(running.branch())
            && digest(board.gitPath()).equalsIgnoreCase(running.origin()));
  }

  boolean installed() {
    return Files.isRegularFile(script()) && Files.isRegularFile(state.resolve("managed.json"));
  }

  boolean installedAt(Path directory) throws IOException {
    return installed() && Files.isSameFile(directory, state);
  }

  CompletableFuture<Integer> start() throws IOException {
    return launch(state, "deploy", List.of("-File", script().toString(), "-Action", "check",
        "-Owner", admission.status().instance().toString()));
  }

  static CompletableFuture<Integer> launch(Path state, String operation, List<String> arguments)
      throws IOException {
    final String job = operation + "-" + UUID.randomUUID();
    final Path shell = Path.of(System.getenv("SystemRoot"),
        "System32", "WindowsPowerShell", "v1.0", "powershell.exe");
    final ProcessBuilder command = new ProcessBuilder(shell.toString(), "-NoProfile",
        "-NonInteractive", "-ExecutionPolicy", "Bypass")
        .redirectOutput(state.resolve(job + ".log").toFile())
        .redirectError(state.resolve(job + ".err").toFile());
    command.command().addAll(arguments);
    command.environment().put("GIT_TERMINAL_PROMPT", "0");
    command.environment().put("GCM_INTERACTIVE", "Never");
    return command.start().onExit().thenApply(Process::exitValue);
  }

  private Path script() {
    return state.resolve("restart-test.ps1");
  }

  static String digest(String url) {
    try {
      return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256")
          .digest(url.getBytes(StandardCharsets.UTF_8)));
    } catch (final NoSuchAlgorithmException e) {
      throw new IllegalStateException(e);
    }
  }

  @JsonIgnoreProperties(ignoreUnknown = true)
  private record RunningDbo(UUID instance, String board, String branch, String origin,
                            String commit) {
  }
}
