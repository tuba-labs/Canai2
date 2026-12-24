package org.tubalabs.canai.board.hooks;

import java.time.LocalTime;
import java.time.format.DateTimeParseException;
import java.util.Objects;
import lombok.Builder;
import org.tubalabs.canai.board.InvalidSetting;

@Builder(toBuilder = true)
public record DeploymentSettingsDbo(Mode mode, int intervalMinutes, String dailyTime,
                                    int timeoutMinutes, String command) {
  public static final DeploymentSettingsDbo OFF =
      new DeploymentSettingsDbo(Mode.OFF, 10, "02:00", 60, "");

  public DeploymentSettingsDbo {
    Objects.requireNonNull(mode);
    command = Objects.requireNonNullElse(command, "").strip();
    if (intervalMinutes < 1 || intervalMinutes > 1440) {
      throw new InvalidSetting("deploymentInterval",
          "Choose an interval from 1 minute to 24 hours.");
    }
    if (timeoutMinutes < 1) {
      throw new InvalidSetting("deploymentTimeout", "Enter a positive timeout in whole minutes.");
    }
    try {
      if (dailyTime == null || dailyTime.length() != 5) {
        throw new InvalidSetting("deploymentTime", "Enter a daily time in HH:mm format.");
      }
      LocalTime.parse(dailyTime);
    } catch (final DateTimeParseException e) {
      throw new InvalidSetting("deploymentTime", "Enter a daily time in HH:mm format.", e);
    }
    if ((mode != Mode.OFF || !command.isEmpty()) && !parse(command).variables().isEmpty()) {
      throw new InvalidSetting("deploymentCommand",
          "Deployment commands cannot use ticket placeholders.");
    }
  }

  private static HookCommand parse(String command) {
    try {
      return new HookCommand(command);
    } catch (final IllegalArgumentException e) {
      throw new InvalidSetting("deploymentCommand", e.getMessage(), e);
    }
  }

  public boolean enabled() {
    return mode != Mode.OFF;
  }

  public enum Mode {
    OFF, INTERVAL, DAILY
  }
}
