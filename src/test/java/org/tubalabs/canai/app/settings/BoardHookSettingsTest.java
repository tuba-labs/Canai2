package org.tubalabs.canai.app.settings;

import static org.assertj.core.api.Assertions.assertThat;
import static org.tubalabs.canai.app.board.registration.BoardRegistrationFixture.registrations;
import static org.tubalabs.canai.app.settings.BoardSettingsFixture.createHookSettings;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.tubalabs.canai.app.board.registration.BoardBaseDbo;
import org.tubalabs.canai.app.board.registration.BoardBaseService;
import org.tubalabs.canai.app.runtime.CanaiRuntimeDirectory;
import org.tubalabs.canai.board.hooks.BoardHookSettingsDbo;
import org.tubalabs.canai.board.hooks.BoardHookSettingsDbo.Hook;
import org.tubalabs.canai.board.hooks.DeploymentSettingsDbo;
import org.tubalabs.canai.board.hooks.DeploymentSettingsDbo.Mode;
import org.tubalabs.canai.board.hooks.TicketHook;

class BoardHookSettingsTest {
  @Test
  void independentSchedulesSurviveRestartAndPreserveLegacyHooks(@TempDir Path directory)
      throws IOException {
    final CanaiRuntimeDirectory runtime = new CanaiRuntimeDirectory("", directory.toString());
    final BoardBaseService boards = registrations(runtime);
    final BoardBaseDbo first = new BoardBaseDbo("one", "One", "local", null);
    final BoardBaseDbo other = new BoardBaseDbo("two", "Two", "other", null);
    final BoardHookSettings hooks = createHookSettings(boards);
    final Path file = boards.sourceCheckoutDirectory(first).resolveSibling("stage-hooks.yml");
    Files.createDirectories(file.getParent());
    Files.writeString(file, """
        commands:
          BEGIN_MANUAL_TEST:
            enabled: true
            command: deploy
        """);
    final BoardHookSettingsDbo previous = hooks.load(first);
    assertThat(previous.testUrl()).isEmpty();
    assertThat(previous.showOpenTest()).isFalse();
    assertThat(previous.deployment().enabled()).isFalse();
    assertThat(previous.commands()).containsEntry(TicketHook.BEGIN_MANUAL_TEST,
        new Hook(true, "deploy"));
    Files.writeString(file, """
        deployment:
          mode: INTERVAL
          intervalMinutes: 75
          dailyTime: "02:00"
          timeoutMinutes: 60
          command: publish
        hideDeployNow: true
        """);
    final BoardHookSettingsDbo legacy = hooks.load(first);
    assertThat(legacy.hideDeployNow()).isTrue();
    assertThat(legacy.deployment()).isEqualTo(
        new DeploymentSettingsDbo(Mode.INTERVAL, 75, "02:00", 60, "publish"));
    assertThat(legacy.deployment().cron()).isEqualTo("@every 75m");
    final DeploymentSettingsDbo daily =
        new DeploymentSettingsDbo(Mode.DAILY, 10, "02:02", 90, "publish");
    hooks.save(other, new BoardHookSettingsDbo(Map.of(), daily));
    for (final int minutes : new int[] {1, 1440}) {
      final DeploymentSettingsDbo interval = new DeploymentSettingsDbo(
          Mode.INTERVAL, minutes, "07:00", 30, "build");
      hooks.save(first, previous.toBuilder().deployment(interval).build());
      final BoardHookSettings reopened = createHookSettings(registrations(runtime));
      assertThat(reopened.load(first).deployment()).isEqualTo(interval);
      assertThat(reopened.load(first).commands()).isEqualTo(previous.commands());
      assertThat(reopened.load(other).deployment()).isEqualTo(daily);
    }
  }
}
