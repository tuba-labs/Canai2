package org.tubalabs.canai.app.deployment;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.util.Optional;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.tubalabs.canai.app.board.registration.BoardBaseDbo;
import org.tubalabs.canai.app.runtime.CanaiRuntimeDirectory;
import org.tubalabs.canai.app.settings.ManualTestHookSuccessDbo;
import org.tubalabs.canai.app.settings.YamlSettingsStore;

@Service
@RequiredArgsConstructor
@Slf4j
public class DeploymentLogs {
  private final CanaiRuntimeDirectory runtime;
  private final YamlSettingsStore yaml;

  Path start(BoardBaseDbo board, Instant time, ManualTestHookSuccessDbo revision)
      throws IOException {
    final Path directory = Files.createDirectories(directory(board));
    final Path output = Files.createTempFile(directory, time.toEpochMilli() + "-", ".log");
    return Files.writeString(output, time + " " + revision.testingBranch() + " "
        + revision.commit() + System.lineSeparator());
  }

  void failed(BoardBaseDbo board, Instant time, String reason, Optional<Path> output) {
    try {
      final String file = output.map(path -> path.getFileName().toString()).orElse("");
      yaml.save(problem(board), new DeploymentProblemDbo(time.toString(), reason, file));
    } catch (final IOException e) {
      log.warn("Could not save deployment failure for {}", board.id(), e);
    }
  }

  public Optional<DeploymentProblemDbo> latestFailure(BoardBaseDbo board) throws IOException {
    return yaml.load(problem(board), DeploymentProblemDbo.class);
  }

  private Path problem(BoardBaseDbo board) {
    return directory(board).resolve("last-failure.yml");
  }

  private Path directory(BoardBaseDbo board) {
    return runtime.runs().resolve(board.id()).resolve("deployments");
  }
}
