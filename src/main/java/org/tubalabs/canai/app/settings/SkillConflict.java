package org.tubalabs.canai.app.settings;

public final class SkillConflict extends IllegalStateException {
  public SkillConflict() {
    this(null);
  }

  SkillConflict(Throwable cause) {
    super("The repository or testing branch changed. Compare the latest version "
        + "in a new tab and reapply your edits there.", cause);
  }
}
