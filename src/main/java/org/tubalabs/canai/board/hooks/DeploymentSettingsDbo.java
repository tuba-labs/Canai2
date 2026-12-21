package org.tubalabs.canai.board.hooks;

import java.time.LocalTime;
import java.time.format.DateTimeParseException;
import java.util.Objects;
import lombok.Builder;

@Builder(toBuilder = true)
public record DeploymentSettingsDbo(Mode mode, int intervalMinutes, String dailyTime,
                                    int timeoutMinutes, String command) {
  public static final DeploymentSettingsDbo OFF =
      new DeploymentSettingsDbo(Mode.OFF, 10, "02:00", 60, "");

  public DeploymentSettingsDbo {
    Objects.requireNonNull(mode);
    command = Objects.requireNonNullElse(command, "").strip();
    if (intervalMinutes < 1 || intervalMinutes > 1440) {
      throw new IllegalArgumentException("Choose an interval from 1 minute to 24 hours.");
    }
    if (timeoutMinutes < 1) {
      throw new IllegalArgumentException("Enter a positive timeout in whole minutes.");
    }
    try {
      if (dailyTime == null || dailyTime.length() != 5) {
        throw new IllegalArgumentException("Enter a daily time in HH:mm format.");
      }
      LocalTime.parse(dailyTime);
    } catch (final DateTimeParseException e) {
      throw new IllegalArgumentException("Enter a daily time in HH:mm format.", e);
    }
    if (mode != Mode.OFF || !command.isEmpty()) {
      if (!new HookCommand(command).variables().isEmpty()) {
        throw new IllegalArgumentException("Deployment commands cannot use ticket placeholders.");
      }
    }
  }

  public boolean enabled() {
    return mode != Mode.OFF;
  }

  public enum Mode {
    OFF, INTERVAL, DAILY
  }
}
