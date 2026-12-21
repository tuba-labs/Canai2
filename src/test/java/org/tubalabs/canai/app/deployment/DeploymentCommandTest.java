package org.tubalabs.canai.app.deployment;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.RETURNS_SELF;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.mockConstruction;
import static org.mockito.Mockito.when;
import static org.mockito.Mockito.withSettings;

import java.io.OutputStream;
import java.nio.file.Path;
import java.time.Duration;
import java.util.HashMap;
import java.util.Map;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.mockito.MockedConstruction;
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
    final DeploymentCommand command = new DeploymentCommand();
    final Path output = directory.resolve("output.log");
    when(process.getOutputStream()).thenReturn(OutputStream.nullOutputStream());
    when(process.waitFor(plan.timeoutMinutes(), TimeUnit.MINUTES))
        .thenReturn(Duration.ofMinutes(plan.timeoutMinutes()).compareTo(Duration.ofMinutes(10)) > 0,
            true, false);
    when(process.exitValue()).thenReturn(0, 17);
    try (final MockedConstruction<ProcessBuilder> builders = mockConstruction(ProcessBuilder.class,
        withSettings().defaultAnswer(RETURNS_SELF), (builder, context) -> {
          when(builder.environment()).thenReturn(environment);
          when(builder.start()).thenReturn(process);
        })) {
      command.run(plan, revision, directory, output);
      assertThat(environment).containsEntry("CANAI_TESTING_BRANCH", "test")
          .containsEntry("CANAI_TESTING_COMMIT", revision.commit());
      assertThatThrownBy(() -> command.run(plan, revision, directory, output))
          .isInstanceOf(DeploymentFailure.class).hasMessageContaining("status 17");
      assertThatThrownBy(() -> command.run(plan, revision, directory, output))
          .isInstanceOf(DeploymentFailure.class).hasMessageContaining("Timed out");
      assertThat(builders.constructed()).hasSize(3);
    }
  }
}
