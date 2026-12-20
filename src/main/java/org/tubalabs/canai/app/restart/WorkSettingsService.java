package org.tubalabs.canai.app.restart;

import java.io.IOException;
import java.nio.file.Path;
import lombok.RequiredArgsConstructor;
import org.springframework.context.event.EventListener;
import org.springframework.stereotype.Service;
import org.tubalabs.canai.app.runtime.CanaiRuntimeDirectory;
import org.tubalabs.canai.app.settings.YamlSettingsStore;

@Service
@RequiredArgsConstructor
public class WorkSettingsService {
  private final CanaiRuntimeDirectory runtime;
  private final YamlSettingsStore yaml;
  private final RestartAdmission admission;
  private boolean started;

  @EventListener(OwnershipAcquired.class)
  synchronized void start() throws IOException {
    // A rollback returns ownership to the same process. Keep its temporary pause.
    if (!started) {
      final WorkSettingsDbo saved = yaml.load(file(), WorkSettingsDbo.class)
          .orElse(WorkSettingsDbo.DEFAULT);
      admission.configure(saved.enableOnStart() ? saved.toBuilder().paused(false).build() : saved);
      started = true;
    }
  }

  public synchronized void save(WorkSettingsDbo settings) throws IOException {
    yaml.save(file(), settings);
    admission.configure(settings);
  }

  private Path file() {
    return runtime.path().resolve("work-settings.yml");
  }
}
