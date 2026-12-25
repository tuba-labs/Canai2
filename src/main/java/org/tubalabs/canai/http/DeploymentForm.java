package org.tubalabs.canai.http;

import java.util.Map;
import org.tubalabs.canai.board.InvalidSetting;
import org.tubalabs.canai.board.hooks.DeploymentSettingsDbo;
import org.tubalabs.canai.board.hooks.DeploymentSettingsDbo.Mode;

record DeploymentForm(boolean onMerge, boolean onCron, String cron, boolean cronOnlyNew,
                      boolean manualOnlyNew, String timeout, String command) {
  static DeploymentForm from(DeploymentSettingsDbo saved) {
    return new DeploymentForm(saved.onMerge(), saved.enabled(), saved.cron(), !saved.cronAlways(),
        saved.manualOnlyNew(), Integer.toString(saved.timeoutMinutes()), saved.command());
  }

  static DeploymentForm submitted(Map<String, String> fields, DeploymentSettingsDbo saved) {
    final boolean scheduled = checked(fields, "deploymentOnCron");
    return new DeploymentForm(checked(fields, "deploymentOnMerge"), scheduled,
        scheduled ? fields.getOrDefault("deploymentCron", "") : saved.cron(),
        scheduled ? checked(fields, "cronOnlyNew") : !saved.cronAlways(),
        checked(fields, "showDeployNow") ? checked(fields, "manualOnlyNew") : saved.manualOnlyNew(),
        fields.getOrDefault("deploymentTimeout", Integer.toString(saved.timeoutMinutes())),
        fields.getOrDefault("deploymentCommand", saved.command()));
  }

  private static boolean checked(Map<String, String> fields, String name) {
    return "true".equals(fields.get(name));
  }

  DeploymentSettingsDbo settings(DeploymentSettingsDbo saved) {
    final int minutes;
    try {
      minutes = Integer.parseInt(timeout);
    } catch (final NumberFormatException e) {
      throw new InvalidSetting("deploymentTimeout", "Use whole minutes for the timeout.", e);
    }
    return saved.toBuilder().onMerge(onMerge).mode(mode(saved)).cron(cron)
        .cronAlways(!cronOnlyNew).manualOnlyNew(manualOnlyNew)
        .timeoutMinutes(minutes).command(command).build();
  }

  private Mode mode(DeploymentSettingsDbo saved) {
    if (!onCron) {
      return Mode.OFF;
    }
    // Preserve elapsed intervals and daily DST handling when editing unrelated settings.
    if (cron.strip().equals(saved.cron())) {
      if (saved.enabled()) {
        return saved.mode();
      }
      if (cron.equals("@every " + saved.intervalMinutes() + "m")) {
        return Mode.INTERVAL;
      }
    }
    return Mode.CRON;
  }
}
