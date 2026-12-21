package org.tubalabs.canai.app.settings;

import org.tubalabs.canai.board.BoardSettingsDbo;

/** A disabled schedule has no timer. */
public record DeploymentInterval(int minutes) {
  public static DeploymentInterval from(BoardSettingsDbo settings) {
    return new DeploymentInterval(settings.automaticDeployment()
        ? settings.deploymentMinutes().orElse(BoardSettingsDbo.DEFAULT_DEPLOYMENT_MINUTES) : 0);
  }
}
