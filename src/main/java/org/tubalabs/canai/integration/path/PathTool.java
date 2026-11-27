package org.tubalabs.canai.integration.path;

import java.util.Optional;

public interface PathTool {

  default String name() {
    return getClass().getSimpleName();
  }

  boolean isAvailable();

  boolean isCritical();

  default Optional<String> version() {
    return Optional.empty();
  }
}
