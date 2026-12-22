package org.tubalabs.canai.app.deployment;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;
import org.tubalabs.canai.app.board.registration.BoardBaseDbo;
import org.tubalabs.canai.app.board.registration.BoardBaseService;
import org.tubalabs.canai.app.restart.RestartAdmission;
import org.tubalabs.canai.app.settings.BoardSettingsManager;
import org.tubalabs.canai.integration.git.GitDeployment;
import org.tubalabs.canai.integration.git.GitRefNames;
import org.tubalabs.canai.integration.git.MergeRefs;

/** Derive the installation from the running JVM, never from a request or hook command. */
@Component
@RequiredArgsConstructor
class AgentInstallation {
  private final ObjectMapper json;
  private final DeploymentLauncher launcher;
  private final RestartAdmission admission;
  private final BoardBaseService boards;
  private final BoardSettingsManager settings;
  private final GitDeployment git;

  Path state() throws IOException {
    final Path releases = jar().getParent().getParent();
    if (!releases.endsWith("releases") || releases.getParent() == null) {
      throw new IOException("Expected a launcher release.");
    }
    return releases.getParent();
  }

  private Path jar() throws IOException {
    return Path.of(System.getProperty("java.class.path")).toRealPath();
  }

  RunningDbo running(long pid) throws IOException {
    final Path root = state();
    final RunningDbo app = read("running.json", RunningDbo.class);
    final AgentDbo agent = read("agent.json", AgentDbo.class);
    if (!admission.status().instance().equals(app.instance()) || app.agent() != pid
        || app.id() != ProcessHandle.current().pid() || !jar().equals(app.jar())
        || !MergeRefs.validCommit(app.commit()) || app.publicPort() < 1 || app.publicPort() > 65535
        || !app.jar().getParent().getFileName().toString().startsWith(app.commit() + "-")
        || agent.id() != pid || agent.protocol() != 1 || !Files.isRegularFile(agent.jar())
        || !agent.jar().toRealPath().startsWith(root.resolve("releases"))
        || !launcher.board().equals(Optional.ofNullable(app.board()))
        || launcher.board().isPresent() != Files.exists(root.resolve("managed.json"))) {
      throw new IOException("Unexpected running installation.");
    }
    for (final String file : List.of("restart-test.ps1", "canai-process.ps1", "canai-proxy.ps1",
        "StopCanai.java", "proxy.json", "caddy.exe")) {
      if (!Files.isRegularFile(root.resolve(file))) {
        throw new IOException("Missing launcher file " + file);
      }
    }
    return app;
  }

  <T> T read(String name, Class<T> type) throws IOException {
    return json.readValue(Files.readAllBytes(state().resolve(name)), type);
  }

  Target verify(long pid) throws IOException {
    final RunningDbo app = running(pid);
    final Path source = Path.of("").toRealPath();
    final String url = git.origin(source);
    final String origin = DeploymentLauncher.digest(url);
    final String branch = git.branch(source);
    if (url.isBlank() || !GitRefNames.validBranch(branch)) {
      throw new IOException("Invalid testing checkout.");
    }
    if (launcher.board().isPresent()) {
      final BindingDbo binding = read("managed.json", BindingDbo.class);
      final BoardBaseDbo board = boards.find(app.board()).orElseThrow();
      if (!launcher.installedAt(state()) || !app.board().equals(binding.board())
          || !source.equals(binding.source()) || app.publicPort() != binding.port()
          || !branch.equals(binding.branch()) || !origin.equalsIgnoreCase(binding.origin())
          || !matches(board, url, branch)) {
        throw new IOException("Managed installation does not match the registered board.");
      }
    }
    if (app.board() == null && app.branch() == null && app.origin() == null) {
      // Older hook receipts have no branch or fingerprint. Require independent registration.
      for (final BoardBaseDbo board : boards.list()) {
        if (matches(board, url, branch)) {
          return new Target(state(), source, branch, origin, app);
        }
      }
      throw new IOException("No matching registered testing checkout.");
    }
    if (!branch.equals(app.branch()) || !origin.equalsIgnoreCase(app.origin())) {
      throw new IOException("Running deployment differs from the checkout.");
    }
    return new Target(state(), source, branch, origin, app);
  }

  private boolean matches(BoardBaseDbo board, String url, String branch) throws IOException {
    return url.equals(board.gitPath())
        && settings.loadBranches(board).testingBranch().filter(branch::equals).isPresent();
  }

  record Target(Path state, Path source, String branch, String origin, RunningDbo app) {
  }

  @JsonIgnoreProperties(ignoreUnknown = true)
  record RunningDbo(UUID instance, long id, Path jar, int publicPort, long agent, String commit,
                    String board, String branch, String origin) {
  }

  @JsonIgnoreProperties(ignoreUnknown = true)
  private record AgentDbo(long id, int protocol, Path jar) {
  }

  private record BindingDbo(String board, Path source, String branch, String origin, int port) {
  }
}
