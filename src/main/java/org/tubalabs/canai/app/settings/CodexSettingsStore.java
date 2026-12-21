package org.tubalabs.canai.app.settings;

import java.io.IOException;
import java.util.Optional;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.tubalabs.canai.app.runtime.CanaiRuntimeDirectory;
import org.tubalabs.canai.integration.ai.codex.CodexCliSettingsDbo;
import org.tubalabs.canai.integration.ai.codex.CodexCliSettingsService;

@Service
@RequiredArgsConstructor
public class CodexSettingsStore implements CodexCliSettingsService {
  private static final String FILE_NAME = "codex.yml";
  private final CanaiRuntimeDirectory runtimeDirectory;
  private final YamlSettingsStore store;

  @Override
  public void saveCliSettings(CodexCliSettingsDbo settings) throws IOException {
    store.save(runtimeDirectory.path().resolve(FILE_NAME), settings);
  }

  @Override
  public Optional<CodexCliSettingsDbo> loadCliSettings() throws IOException {
    return store.load(runtimeDirectory.path().resolve(FILE_NAME), CodexCliSettingsDbo.class);
  }
}
