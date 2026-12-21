package org.tubalabs.canai.app.settings;

import java.time.Instant;
import java.util.Objects;

/** UTC completion is stored as ISO text, preserving the precision of the deployment clock. */
public record DeploymentSuccessDbo(ManualTestHookSuccessDbo revision, String completedAt) {
  public DeploymentSuccessDbo {
    Objects.requireNonNull(revision);
    Instant.parse(Objects.requireNonNull(completedAt));
  }
}
