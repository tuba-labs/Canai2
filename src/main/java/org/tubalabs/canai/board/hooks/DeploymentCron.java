package org.tubalabs.canai.board.hooks;

import java.time.LocalDateTime;
import org.springframework.scheduling.support.CronExpression;
import org.tubalabs.canai.board.InvalidSetting;

public final class DeploymentCron {
  private DeploymentCron() {
  }

  public static CronExpression parse(String value) {
    try {
      final String expression = value.split("\\s+").length == 5 ? "0 " + value : value;
      final CronExpression cron = CronExpression.parse(expression);
      if (cron.next(LocalDateTime.of(2000, 1, 1, 0, 0)) != null) {
        return cron;
      }
      throw new IllegalArgumentException("Schedule has no matching dates.");
    } catch (final IllegalArgumentException e) {
      throw new InvalidSetting("deploymentCron",
          "Enter a valid cron schedule, for example */10 * * * * for every 10 minutes.", e);
    }
  }
}
