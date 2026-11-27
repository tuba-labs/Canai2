package org.tubalabs.canai.integration.ai.codex;

import java.io.IOException;
import java.util.Optional;

public interface CodexCliSettingsService {
  void saveCliSettings(CodexCliSettingsDbo settings) throws IOException;

  Optional<CodexCliSettingsDbo> loadCliSettings() throws IOException;
}
