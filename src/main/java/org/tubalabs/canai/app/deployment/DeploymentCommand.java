package org.tubalabs.canai.app.deployment;

import java.io.IOException;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.concurrent.TimeUnit;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;
import org.tubalabs.canai.app.board.registration.BoardBaseDbo;
import org.tubalabs.canai.app.notification.OperationalAlerts;
import org.tubalabs.canai.app.settings.ManualTestHookSuccessDbo;
import org.tubalabs.canai.board.hooks.DeploymentSettingsDbo;
import org.tubalabs.canai.board.hooks.HookCommand;

@Component
@RequiredArgsConstructor
class DeploymentCommand {
  private final OperationalAlerts alerts;

  void run(BoardBaseDbo board, DeploymentSettingsDbo settings, ManualTestHookSuccessDbo revision,
      Path directory, Path output) throws IOException, InterruptedException {
    final ProcessBuilder builder = new HookCommand(settings.command()).process(Map.of())
        .directory(directory.toFile()).redirectErrorStream(true)
        .redirectOutput(ProcessBuilder.Redirect.appendTo(output.toFile()));
    builder.environment().put("CANAI_TESTING_BRANCH", revision.testingBranch());
    builder.environment().put("CANAI_TESTING_COMMIT", revision.commit());
    final Process process = builder.start();
    try {
      alerts.deploymentStarted(board);
      process.getOutputStream().close();
      if (!process.waitFor(settings.timeoutMinutes(), TimeUnit.MINUTES)) {
        throw new DeploymentFailure("Timed out after " + settings.timeoutMinutes() + " minutes.");
      }
      if (process.exitValue() != 0) {
        throw new DeploymentFailure("Deployment exited with status " + process.exitValue() + ".");
      }
    } finally {
      if (process.isAlive()) {
        final List<ProcessHandle> children = process.descendants().toList();
        children.reversed().forEach(ProcessHandle::destroyForcibly);
        process.destroyForcibly().waitFor();
      }
    }
  }
}
