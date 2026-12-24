package org.tubalabs.canai.app.settings;

import java.util.Set;
import org.tubalabs.canai.board.InvalidSetting;
import org.tubalabs.canai.board.ticket.health.HealthCheck;

public record HealthSettingsDbo(String repository, boolean enabled, String start, String end,
                                int budget, Set<HealthCheck> checks) {
  public HealthSettingsDbo {
    new DreamSettingsDbo(repository, enabled, start, end, false);
    checks = Set.copyOf(checks);
    if (checks.isEmpty()) {
      throw new InvalidSetting("checks", "Select at least one Code health check.");
    }
    if (budget < 1) {
      throw new InvalidSetting("budget", "Allow at least one investigation run.");
    }
  }

  public DreamSettingsDbo schedule() {
    return new DreamSettingsDbo(repository, enabled, start, end, false);
  }
}
