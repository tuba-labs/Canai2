package org.tubalabs.canai.http;

import java.util.Map;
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
      throw new IllegalArgumentException("Choose a deployment schedule.", e);
    }
    try {
      return new DeploymentSettingsDbo(selected, Integer.parseInt(interval), time,
          Integer.parseInt(timeout), command);
    } catch (final NumberFormatException e) {
      throw new IllegalArgumentException("Use whole minutes for the interval and timeout.", e);
    }
  }
}
