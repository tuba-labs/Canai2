package org.tubalabs.canai.app.deployment;

import java.io.IOException;
import java.nio.file.Path;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;
import java.util.Locale;
import java.util.Optional;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.tubalabs.canai.app.board.registration.BoardBaseDbo;
import org.tubalabs.canai.app.board.registration.BoardBaseService;
import org.tubalabs.canai.app.settings.BoardHookSettings;
import org.tubalabs.canai.app.settings.BoardSettingsManager;
import org.tubalabs.canai.app.settings.DeploymentSuccessDbo;
import org.tubalabs.canai.app.settings.ManualTestHookSuccessDbo;
import org.tubalabs.canai.app.settings.ManualTestHookSuccesses;
import org.tubalabs.canai.board.hooks.BoardHookSettingsDbo;
import org.tubalabs.canai.board.hooks.DeploymentSettingsDbo;
import org.tubalabs.canai.integration.git.GitCheckoutException;
import org.tubalabs.canai.integration.git.GitDeployment;
import org.tubalabs.canai.integration.git.GitMerges;
import org.tubalabs.canai.integration.git.TemporaryGitDirectory;

@Service
@RequiredArgsConstructor
@Slf4j
final class BoardDeployment {
  private static final DateTimeFormatter TIME = DateTimeFormatter
      .ofPattern("uuuu-MM-dd HH:mm:ss 'UTC'", Locale.ROOT).withZone(ZoneOffset.UTC);

  private final BoardBaseService boards;
  private final BoardHookSettings hooks;
  private final BoardSettingsManager settings;
  private final GitMerges git;
  private final GitDeployment checkout;
  private final ManualTestHookSuccesses successes;
  private final DeploymentCommand command;
  private final DeploymentLogs logs;

  record Result(String message, boolean successful) {
  }

  Optional<Result> run(BoardBaseDbo board, DeploymentSettingsDbo plan, Clock clock,
      DeploymentTrigger trigger) {
    Optional<Path> output = Optional.empty();
    try {
      final BoardHookSettingsDbo saved = hooks.load(board);
      if (plan.command().isBlank() || !trigger.enabled(saved) || !saved.deployment().equals(plan)) {
        return Optional.empty();
      }
      if (hooks.launchesCanai(plan)) {
        throw new DeploymentFailure("Choose an application script instead of the Canai launcher.");
      }
      final Path source = boards.sourceCheckoutDirectory(board);
      final String branch = settings.loadBranches(board).testingBranch()
          .orElseThrow(() -> new DeploymentFailure("Set a testing branch in General."));
      if (trigger.merge().filter(merge -> !branch.equals(merge.testingBranch())).isPresent()) {
        return Optional.empty();
      }
      final String tip = git.fetch(source, boards.remote(board), branch);
      if (trigger.merge().filter(merge -> !tip.equals(merge.commit())
          && !git.includes(source, tip, merge.commit())).isPresent()) {
        throw new DeploymentFailure("Testing no longer includes the published merge.");
      }
      if (trigger.onlyNew(plan)) {
        final Optional<DeploymentSuccessDbo> previous = successes.deployment(board, branch);
        if (previous.isPresent() && !changed(source, previous.orElseThrow().revision(), tip)) {
          return trigger.manual()
              ? Optional.of(new Result("No new tickets merged since the last deployment.", true))
              : Optional.empty();
        }
      }
      final ManualTestHookSuccessDbo revision = new ManualTestHookSuccessDbo(branch, tip);
      final Path file = logs.start(board, clock.instant(), revision);
      output = Optional.of(file);
      try (final TemporaryGitDirectory build =
               new TemporaryGitDirectory(file.getParent(), "build-")) {
        checkout.checkout(source, tip, build.path());
        command.run(board, plan, revision, build.path(), file);
        final Instant completedAt = clock.instant();
        successes.deployed(board, new DeploymentSuccessDbo(revision, completedAt.toString()));
        return Optional.of(new Result("Deployed " + branch + " (" + tip.substring(0, 10)
            + ".) at " + TIME.format(completedAt), true));
      }
    } catch (final InterruptedException e) {
      logs.failed(board, clock.instant(), "Deployment interrupted.", output);
      Thread.currentThread().interrupt();
    } catch (final IOException | RuntimeException e) {
      final String reason = e instanceof DeploymentFailure ? e.getMessage()
          : "Check the testing branch, command and Canai log.";
      logs.failed(board, clock.instant(), reason, output);
      log.warn("Deployment failed for {}. {}", board.id(), reason, e);
    }
    return Optional.of(new Result("Deployment failed. See Problems for details.", false));
  }

  private boolean changed(Path source, ManualTestHookSuccessDbo previous, String tip) {
    if (previous.commit().equals(tip)) {
      return false;
    }
    if (!git.includes(source, tip, previous.commit())) {
      throw new GitCheckoutException("Testing no longer includes the last deployment.");
    }
    return checkout.hasMerge(source, previous.commit(), tip);
  }
}
