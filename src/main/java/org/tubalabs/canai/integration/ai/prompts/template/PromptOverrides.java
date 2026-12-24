package org.tubalabs.canai.integration.ai.prompts.template;

import java.io.IOException;
import java.util.Optional;

public interface PromptOverrides {
  boolean directoryExists() throws IOException;

  Optional<String> text(String filename) throws IOException;

  Optional<PromptOverrideDbo> inspect(String filename, String bundled) throws IOException;

  void save(String filename, PromptOverrideDbo override) throws IOException;

  void reset(String filename) throws IOException;

  void acknowledge(String filename, String bundled) throws IOException;
}
