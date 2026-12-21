package org.tubalabs.canai.tools;

import java.util.OptionalInt;

/** Transient feedback for an operation whose stages can have different units. */
@FunctionalInterface
public interface ProgressReporter {
  ProgressReporter NONE = (percent, message) -> { };

  void update(OptionalInt percent, String message);

  default void stage(String message) {
    update(OptionalInt.empty(), message);
  }
}
