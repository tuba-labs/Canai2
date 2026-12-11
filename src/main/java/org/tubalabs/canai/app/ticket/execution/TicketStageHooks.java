package org.tubalabs.canai.app.ticket.execution;

import java.io.IOException;
import java.nio.file.FileAlreadyExistsException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.concurrent.TimeUnit;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;
import org.tubalabs.canai.app.runtime.CanaiRuntimeDirectory;
import org.tubalabs.canai.app.settings.BoardHookSettings;
import org.tubalabs.canai.app.settings.BoardSettingsManager;
import org.tubalabs.canai.board.hooks.BoardHookSettingsDbo.Hook;
import org.tubalabs.canai.board.hooks.HookCommand;
import org.tubalabs.canai.board.hooks.TicketHook;
import org.tubalabs.canai.board.prompts.context.TicketPromptContext;
import org.tubalabs.canai.integration.ai.prompts.PromptInput;
import org.tubalabs.canai.integration.ai.prompts.PromptWork;

@Component
@RequiredArgsConstructor
@Slf4j
class TicketStageHooks {
  private final BoardHookSettings commands;
  private final BoardSettingsManager settings;
  private final CanaiRuntimeDirectory runtime;

  void run(TicketExecution execution, TicketHook hook, long stageVersion, Path workspace,
      PromptWork work) {
    try {
      final Hook configured = commands.load(execution.board()).commands().get(hook);
      if (configured == null || !configured.enabled()) {
        return;
      }
      final Path logFile = claim(execution, hook, stageVersion);
      final HookCommand command = new HookCommand(configured.command());
      final Map<String, String> values = values(execution, work, command.variables());
      final ProcessBuilder builder = command.process(values).directory(workspace.toFile())
          .redirectErrorStream(true).redirectOutput(ProcessBuilder.Redirect.appendTo(
              logFile.toFile()));
      execute(execution, builder, settings.hookTimeout(), hook, logFile);
    } catch (final FileAlreadyExistsException ignored) {
      // The hook was already started for this stage entry.
    } catch (final InterruptedException e) {
      Thread.currentThread().interrupt();
      log.warn("Stage hook {} interrupted for {}", hook, execution.id());
    } catch (final IOException | RuntimeException e) {
      log.warn("Stage hook {} failed for {}", hook, execution.id(), e);
    }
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

  private static void execute(TicketExecution execution, ProcessBuilder builder, Duration timeout,
      TicketHook hook, Path logFile) throws IOException, InterruptedException {
    final Process process = builder.start();
    try {
      execution.track(process.toHandle(), timeout);
      process.getOutputStream().close();
      if (!process.waitFor(timeout.toSeconds(), TimeUnit.SECONDS)) {
        log.warn("Stage hook {} timed out for {} after {} seconds. See {}", hook, execution.id(),
            timeout.toSeconds(), logFile);
      } else if (process.exitValue() != 0) {
        log.warn("Stage hook {} exited with status {} for {}. See {}", hook, process.exitValue(),
            execution.id(), logFile);
      }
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
