package org.tubalabs.canai.app.restart;

import lombok.Builder;

@Builder(toBuilder = true)
public record WorkSettingsDbo(boolean paused, boolean enableOnStart, String reason) {
  static final WorkSettingsDbo DEFAULT = new WorkSettingsDbo(false, true, "");

  public WorkSettingsDbo {
    reason = reason == null ? "" : reason.strip();
    if (reason.length() > 250 || reason.lines().count() > 1) {
      throw new IllegalArgumentException("Use one line of up to 250 characters for the reason.");
    }
  }
}
