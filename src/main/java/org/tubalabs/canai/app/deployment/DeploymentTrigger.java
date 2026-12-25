package org.tubalabs.canai.app.deployment;

import java.util.Optional;
import org.tubalabs.canai.app.settings.ManualTestHookSuccessDbo;
import org.tubalabs.canai.board.hooks.BoardHookSettingsDbo;
import org.tubalabs.canai.board.hooks.DeploymentSettingsDbo;

record DeploymentTrigger(boolean manual, Optional<ManualTestHookSuccessDbo> merge) {
  static final DeploymentTrigger MANUAL = new DeploymentTrigger(true, Optional.empty());
  static final DeploymentTrigger CRON = new DeploymentTrigger(false, Optional.empty());

  static DeploymentTrigger merged(String branch, String commit) {
    return new DeploymentTrigger(false, Optional.of(new ManualTestHookSuccessDbo(branch, commit)));
  }

  boolean enabled(BoardHookSettingsDbo saved) {
    if (manual) {
      return !saved.hideDeployNow();
    }
    return merge.isPresent() ? saved.deployment().onMerge() : saved.deployment().enabled();
  }

  boolean onlyNew(DeploymentSettingsDbo plan) {
    return manual ? plan.manualOnlyNew() : merge.isPresent() || !plan.cronAlways();
  }
}
