package org.tubalabs.canai.app.notification.settings;

import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import java.util.List;
import org.tubalabs.canai.app.runtime.CanaiRuntimeDirectory;
import org.tubalabs.canai.app.settings.YamlSettingsStore;
import org.tubalabs.canai.integration.notification.BotVerification;
import org.tubalabs.canai.integration.notification.NotificationProvider;
import org.tubalabs.canai.integration.notification.matrix.session.MatrixSessionFixture;
import org.tubalabs.canai.integration.notification.matrix.session.MatrixSessions;

public final class NotificationFixture {
  private NotificationFixture() {
  }

  public static NotificationSettings settings(CanaiRuntimeDirectory runtime, YamlSettingsStore yaml,
      NotificationProvider... providers) {
    return new NotificationSettings(new DestinationRepository(runtime, yaml), List.of(providers),
        ignored -> {}, MatrixSessionFixture.sessions(runtime), bots(runtime, yaml));
  }

  public static NotificationSettings settings(CanaiRuntimeDirectory runtime, YamlSettingsStore yaml,
      NotificationProvider provider, MatrixSessions sessions) {
    return new NotificationSettings(new DestinationRepository(runtime, yaml), List.of(provider),
        ignored -> {}, sessions, bots(runtime, yaml));
  }

  public static BotConnections bots(CanaiRuntimeDirectory runtime, YamlSettingsStore yaml) {
    final BotVerification verification = mock(BotVerification.class);
    when(verification.identity(anyString(), anyString())).thenReturn("test-bot");
    return new BotConnections(new BotConnectionRepository(runtime, yaml), verification,
        ignored -> {});
  }
}
