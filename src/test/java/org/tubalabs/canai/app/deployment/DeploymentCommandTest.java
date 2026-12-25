package org.tubalabs.canai.app.deployment;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.RETURNS_SELF;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.mockConstruction;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.mockito.Mockito.withSettings;

import java.io.IOException;
import java.io.OutputStream;
import java.nio.file.Path;
import java.time.Duration;
import java.util.HashMap;
import java.util.Map;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.mockito.InOrder;
import org.mockito.MockedConstruction;
import org.tubalabs.canai.app.board.registration.BoardBaseDbo;
import org.tubalabs.canai.app.notification.OperationalAlerts;
import org.tubalabs.canai.app.settings.ManualTestHookSuccessDbo;
import org.tubalabs.canai.board.hooks.DeploymentSettingsDbo;
import org.tubalabs.canai.board.hooks.DeploymentSettingsDbo.Mode;

class DeploymentCommandTest {
  @Test
  void waitsForTheBuildAndRequiresSuccessfulExit(@TempDir Path directory) throws Exception {
    final Process process = mock(Process.class);
    final Map<String, String> environment = new HashMap<>();
    final DeploymentSettingsDbo plan = DeploymentSettingsDbo.OFF.toBuilder()
        .mode(Mode.INTERVAL).intervalMinutes(1).command("build").build();
    final ManualTestHookSuccessDbo revision = new ManualTestHookSuccessDbo("test", "a".repeat(40));
    final OperationalAlerts alerts = mock(OperationalAlerts.class);
    final BoardBaseDbo board = new BoardBaseDbo("demo", "Demo", "local", null);
    final DeploymentCommand command = new DeploymentCommand(alerts);
    final Path output = directory.resolve("output.log");
    when(process.getOutputStream()).thenReturn(OutputStream.nullOutputStream());
    when(process.waitFor(plan.timeoutMinutes(), TimeUnit.MINUTES))
        .thenReturn(Duration.ofMinutes(plan.timeoutMinutes()).compareTo(Duration.ofMinutes(10)) > 0,
            true, false);
    when(process.exitValue()).thenReturn(0, 17);
    try (final MockedConstruction<ProcessBuilder> builders = mockConstruction(ProcessBuilder.class,
        withSettings().defaultAnswer(RETURNS_SELF), (builder, context) -> {
          when(builder.environment()).thenReturn(environment);
          if (context.getCount() == 4) {
            when(builder.start()).thenThrow(new IOException("missing"));
          } else {
            when(builder.start()).thenReturn(process);
          }
        })) {
      command.run(board, plan, revision, directory, output);
      final InOrder launch = inOrder(process, alerts);
      launch.verify(alerts).deploymentStarted(board);
      launch.verify(process).waitFor(plan.timeoutMinutes(), TimeUnit.MINUTES);
      assertThat(environment).containsEntry("CANAI_TESTING_BRANCH", "test")
          .containsEntry("CANAI_TESTING_COMMIT", revision.commit());
      assertThatThrownBy(() -> command.run(board, plan, revision, directory, output))
          .isInstanceOf(DeploymentFailure.class).hasMessageContaining("status 17");
      assertThatThrownBy(() -> command.run(board, plan, revision, directory, output))
          .isInstanceOf(DeploymentFailure.class).hasMessageContaining("Timed out");
      assertThatThrownBy(() -> command.run(board, plan, revision, directory, output))
          .isInstanceOf(IOException.class);
      verify(alerts, times(3)).deploymentStarted(board);
      assertThat(builders.constructed()).hasSize(4);
    }
  }
}
