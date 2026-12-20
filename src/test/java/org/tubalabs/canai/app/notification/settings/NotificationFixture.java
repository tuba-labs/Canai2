package org.tubalabs.canai.app.notification.settings;

import java.util.List;
import org.tubalabs.canai.app.runtime.CanaiRuntimeDirectory;
import org.tubalabs.canai.app.settings.YamlSettingsStore;
import org.tubalabs.canai.integration.notification.NotificationProvider;

public final class NotificationFixture {
  private NotificationFixture() {
  }

  public static NotificationSettings settings(CanaiRuntimeDirectory runtime, YamlSettingsStore yaml,
      NotificationProvider... providers) {
    return new NotificationSettings(new DestinationRepository(runtime, yaml), List.of(providers),
        ignored -> {});
  }
}
