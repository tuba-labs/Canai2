package org.tubalabs.canai.app.settings;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.util.Optional;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Service;
import org.tubalabs.canai.app.board.registration.BoardBaseDbo;
import org.tubalabs.canai.app.board.registration.BoardBaseService;

/** Local to the registration, independent of ticket history and execution logs. */
@Service
@RequiredArgsConstructor
@Slf4j
public class ManualTestHookSuccesses {
  private final BoardBaseService boards;
  private final YamlSettingsStore yaml;

  private final ApplicationEventPublisher events;

  public void record(BoardBaseDbo board, String branch, String commit) {
    try {
      yaml.save(file(board, branch, "manual-test-hook-"),
          new ManualTestHookSuccessDbo(branch, commit));
      events.publishEvent(new HookCoverageChanged(board));
    } catch (final IOException | RuntimeException e) {
      log.warn("Could not save manual test hook success for {}", board.id(), e);
    }
  }

  public Optional<ManualTestHookSuccessDbo> latest(BoardBaseDbo board, String branch)
      throws IOException {
    return yaml.load(file(board, branch, "manual-test-hook-"), ManualTestHookSuccessDbo.class)
        .filter(success -> branch.equals(success.testingBranch()));
  }

  public void deployed(BoardBaseDbo board, DeploymentSuccessDbo success) throws IOException {
    yaml.save(file(board, success.revision().testingBranch(), "test-deployment-"), success);
    events.publishEvent(new HookCoverageChanged(board));
  }

  public Optional<DeploymentSuccessDbo> deployment(BoardBaseDbo board, String branch)
      throws IOException {
    return yaml.load(file(board, branch, "test-deployment-"), DeploymentSuccessDbo.class)
        .filter(success -> branch.equals(success.revision().testingBranch()));
  }

  private Path file(BoardBaseDbo board, String branch, String prefix) throws IOException {
    final UUID key = UUID.nameUUIDFromBytes(branch.getBytes(StandardCharsets.UTF_8));
    return boards.sourceCheckoutDirectory(board).resolveSibling(prefix + key + ".yml");
  }
}
