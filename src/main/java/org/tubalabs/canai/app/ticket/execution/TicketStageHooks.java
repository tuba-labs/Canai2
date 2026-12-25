package org.tubalabs.canai.app.ticket.execution;

import java.io.IOException;
import java.nio.file.FileAlreadyExistsException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.TimeUnit;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;
import org.tubalabs.canai.app.notification.OperationalAlerts;
import org.tubalabs.canai.app.runtime.CanaiRuntimeDirectory;
import org.tubalabs.canai.app.settings.BoardHookSettings;
import org.tubalabs.canai.app.settings.BoardSettingsManager;
import org.tubalabs.canai.app.settings.HookProblemDbo;
import org.tubalabs.canai.app.settings.HookProblems;
import org.tubalabs.canai.board.hooks.BoardHookSettingsDbo;
import org.tubalabs.canai.board.hooks.BoardHookSettingsDbo.Hook;
import org.tubalabs.canai.board.hooks.HookCommand;
import org.tubalabs.canai.board.hooks.TicketHook;
import org.tubalabs.canai.board.prompts.context.TicketPromptContext;
import org.tubalabs.canai.board.ticket.history.ManualHookDbo;
import org.tubalabs.canai.integration.ai.preparation.Preparation.Phase;
import org.tubalabs.canai.integration.ai.preparation.PreparationTimer.Span;
import org.tubalabs.canai.integration.ai.prompts.PromptInput;
import org.tubalabs.canai.integration.ai.prompts.PromptWork;

@Component
@RequiredArgsConstructor
@Slf4j
class TicketStageHooks {
  private final BoardHookSettings commands;
  private final BoardSettingsManager settings;
  private final CanaiRuntimeDirectory runtime;
  private final HookProblems problems;
  private final OperationalAlerts alerts;

  enum Outcome {
    SKIPPED, FAILED, SUCCEEDED
  }

  Outcome run(TicketExecution execution, TicketHook hook, long stageVersion, Path workspace,
      PromptWork work) {
    final ManualHookTiming timing = new ManualHookTiming(execution, hook, stageVersion);
    try {
      final BoardHookSettingsDbo hooks = commands.load(execution.board());
      final Hook configured = hooks.commands().get(hook);
      if (configured == null || !configured.enabled()
          || hook == TicketHook.BEGIN_MANUAL_TEST
          && (hooks.deployment().enabled() || hooks.deployment().onMerge()
              || commands.replaced(execution.board(), configured.command()))) {
        timing.record(ManualHookDbo.Outcome.SKIPPED);
        return Outcome.SKIPPED;
      }
      final Path logFile = claim(execution, hook, stageVersion);
      final boolean setup = hook == TicketHook.BEGIN_DESIGN
          || hook == TicketHook.BEGIN_IMPLEMENTATION || hook == TicketHook.BEGIN_CANCELLATION;
      try (final Span ignored = setup ? execution.timer().measure(Phase.SETUP) : () -> {}) {
        return runCommand(execution, hook, stageVersion, workspace, work, timing, configured,
            logFile);
      }
    } catch (final FileAlreadyExistsException ignored) {
      // Each stage entry owns one log. A resumed worker must not repeat its side effects.
      return Outcome.SKIPPED;
    } catch (final InterruptedException e) {
      timing.record(ManualHookDbo.Outcome.FAILED);
      report(execution, hook, stageVersion, "Hook interrupted.");
      Thread.currentThread().interrupt();
      log.warn("Stage hook {} interrupted for {}", hook, execution.id());
    } catch (final IOException | RuntimeException e) {
      timing.record(ManualHookDbo.Outcome.FAILED);
      report(execution, hook, stageVersion, "Could not run the hook. Check the Canai log.");
      log.warn("Stage hook {} failed for {}", hook, execution.id(), e);
    }
    return Outcome.FAILED;
  }

  private Outcome runCommand(TicketExecution execution, TicketHook hook, long stageVersion,
      Path workspace, PromptWork work, ManualHookTiming timing, Hook configured, Path logFile)
      throws IOException, InterruptedException {
    final HookCommand command = new HookCommand(configured.command());
    final Map<String, String> values = values(execution, work, command.variables());
    final ProcessBuilder builder = command.process(values).directory(workspace.toFile())
        .redirectErrorStream(true).redirectOutput(ProcessBuilder.Redirect.appendTo(logFile.toFile()));
    if (hook == TicketHook.BEGIN_RELEASE_CANDIDATE) {
      execution.ticket().releaseCandidate().ifPresent(release -> {
        builder.environment().put("CANAI_RC_BRANCH", release.targetBranch());
        builder.environment().put("CANAI_TESTING_BRANCH", release.sourceBranch());
        builder.environment().put("CANAI_RELEASE_TAG", release.tagName());
        builder.environment().put("CANAI_RELEASE_COMMIT", release.commitId());
        builder.environment().put("CANAI_RC_ID", execution.id().value());
      });
    }
    final Optional<String> failure = execute(execution, hook, builder, settings.hookTimeout(),
        hook == TicketHook.BEGIN_MANUAL_TEST ? Optional.of(timing) : Optional.empty());
    if (failure.isEmpty()) {
      timing.record(ManualHookDbo.Outcome.SUCCEEDED);
      return Outcome.SUCCEEDED;
    }
    timing.record(ManualHookDbo.Outcome.FAILED);
    final String reason = failure.orElseThrow();
    log.warn("Stage hook {} failed for {}. {} See {}", hook, execution.id(), reason, logFile);
    report(execution, hook, stageVersion, reason);
    return Outcome.FAILED;
  }

  Hook verifier(TicketExecution execution) throws IOException {
    return commands.buildVerifier(execution.board()).orElseThrow(() -> new RepairStopped(
        "Build check unavailable. Enable Verify build repair in Stage hooks or choose Rework."));
  }

  void verifyRepair(TicketExecution execution, Hook configured, PromptWork work, Path workspace)
      throws IOException, InterruptedException {
    if (!configured.equals(verifier(execution))) {
      throw new RepairStopped("The build check changed. Review Stage hooks before retrying.");
    }
    final HookCommand command = new HookCommand(configured.command());
    final long version = execution.ticket().version();
    final Path log = claim(execution, TicketHook.VERIFY_REPAIR, version);
    final ProcessBuilder builder = command.process(values(execution, work, command.variables()))
        .directory(workspace.toFile()).redirectErrorStream(true).redirectOutput(log.toFile());
    execute(execution, TicketHook.VERIFY_REPAIR, builder, settings.hookTimeout(), Optional.empty())
        .ifPresent(reason -> {
          report(execution, TicketHook.VERIFY_REPAIR, version, reason);
          throw new RepairStopped("Build verification failed. " + reason
              + " Changes retained. Review the build log and choose Rework.");
        });
  }

  private void report(TicketExecution execution, TicketHook hook, long version, String reason) {
    problems.record(execution.board(), new HookProblemDbo(execution.id(), hook, version,
        Instant.now().toEpochMilli(), reason));
  }

  private Path claim(TicketExecution execution, TicketHook hook, long stageVersion)
      throws IOException {
    final Path logs = runtime.path().resolve("runs").resolve(execution.board().id())
        .resolve(execution.id().value()).resolve("hooks");
    Files.createDirectories(logs);
    return Files.createFile(logs.resolve(stageVersion + "-" + hook.name() + ".log"));
  }

  private Map<String, String> values(TicketExecution execution, PromptWork work,
      List<String> variables) throws IOException {
    final TicketPromptContext context = new TicketPromptContext(
        new PromptInput.Saved(execution.id(), work), execution.store(),
        () -> {
          throw new IllegalStateException("Hooks use scalar ticket values.");
        },
        Instant.now(), variables, settings.loadBranches(execution.board()));
    return execution.owned(() -> context.values(variables));
  }

  private Optional<String> execute(TicketExecution execution, TicketHook hook,
      ProcessBuilder builder, Duration timeout, Optional<ManualHookTiming> timing)
      throws IOException, InterruptedException {
    final Process process = builder.start();
    try {
      timing.ifPresent(ManualHookTiming::started);
      alerts.hookStarted(execution.board(), execution.id(), hook);
      execution.track(process.toHandle(), timeout);
      process.getOutputStream().close();
      if (timing.isPresent() && process.isAlive()) {
        timing.orElseThrow().record(ManualHookDbo.Outcome.STARTED);
      }
      if (!process.waitFor(timeout.toSeconds(), TimeUnit.SECONDS)) {
        return Optional.of("Timed out after " + timeout.toSeconds() + " seconds.");
      }
      return process.exitValue() == 0 ? Optional.empty()
          : Optional.of("Exited with status " + process.exitValue() + ".");
    } finally {
      if (process.isAlive()) {
        final List<ProcessHandle> children = process.descendants().toList();
        children.reversed().forEach(ProcessHandle::destroyForcibly);
        process.destroyForcibly();
        process.waitFor(2, TimeUnit.SECONDS);
      }
    }
  }
}
