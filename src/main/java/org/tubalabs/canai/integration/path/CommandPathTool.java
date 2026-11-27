package org.tubalabs.canai.integration.path;

import java.util.function.BooleanSupplier;

record CommandPathTool(String name, boolean isCritical, BooleanSupplier available)
    implements PathTool {
  CommandPathTool(String name, boolean critical, ExecutablePath path) {
    this(name, critical, () -> path.contains(name));
  }

  @Override
  public boolean isAvailable() {
    return available.getAsBoolean();
  }
}
