package org.tubalabs.canai.http;

import java.util.Map;
import org.tubalabs.canai.board.InvalidSetting;
import org.tubalabs.canai.board.hooks.DeploymentSettingsDbo;
import org.tubalabs.canai.board.hooks.DeploymentSettingsDbo.Mode;

record DeploymentForm(String mode, String interval, String time, String timeout, String command) {
  static DeploymentForm from(DeploymentSettingsDbo saved) {
    return new DeploymentForm(saved.mode().name(), Integer.toString(saved.intervalMinutes()),
        saved.dailyTime(), Integer.toString(saved.timeoutMinutes()), saved.command());
  }

  static DeploymentForm submitted(Map<String, String> fields, DeploymentSettingsDbo saved) {
    final DeploymentForm defaults = from(saved);
    return new DeploymentForm(fields.getOrDefault("deploymentMode", defaults.mode()),
        fields.getOrDefault("deploymentInterval", defaults.interval()),
        fields.getOrDefault("deploymentTime", defaults.time()),
        fields.getOrDefault("deploymentTimeout", defaults.timeout()),
        fields.getOrDefault("deploymentCommand", defaults.command()));
  }

  DeploymentSettingsDbo settings() {
    final Mode selected;
    try {
      selected = Mode.valueOf(mode);
    } catch (final IllegalArgumentException e) {
      throw new InvalidSetting("deploymentMode", "Choose a deployment schedule.", e);
    }
    return new DeploymentSettingsDbo(selected, minutes("deploymentInterval", interval), time,
        minutes("deploymentTimeout", timeout), command);
  }

  private static int minutes(String field, String value) {
    try {
      return Integer.parseInt(value);
    } catch (final NumberFormatException e) {
      throw new InvalidSetting(field, "Use whole minutes for the interval and timeout.", e);
    }
  }
}
