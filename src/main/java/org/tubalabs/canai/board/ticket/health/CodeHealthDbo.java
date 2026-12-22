package org.tubalabs.canai.board.ticket.health;

import java.time.Instant;
import java.util.Set;
import lombok.Builder;

@Builder(toBuilder = true)
public record CodeHealthDbo(String testing, String knowledge, Set<HealthCheck> checks,
                            int allowance, int consumed, int completed, int total,
                            Instant window, Phase phase) {
  public enum Phase {
    REVIEW, PAUSED, SELECT, IMPLEMENT, NO_CHANGES
  }

  public CodeHealthDbo {
    checks = Set.copyOf(checks);
    if (checks.isEmpty() || allowance < 1 || completed < 0 || consumed < completed
        || total < completed || phase == null || window == null
        || !testing.matches("[0-9a-f]{40}([0-9a-f]{24})?")) {
      throw new IllegalArgumentException("Invalid Code health review.");
    }
  }

  public boolean investigating() {
    return phase == Phase.REVIEW || phase == Phase.SELECT || paused();
  }

  public boolean noChanges() {
    return phase == Phase.NO_CHANGES;
  }

  public CodeHealthDbo pause(Instant exhaustedAt) {
    return toBuilder().phase(Phase.PAUSED)
        .window(exhaustedAt.isAfter(window) ? exhaustedAt : window).build();
  }

  public boolean paused() {
    return phase == Phase.PAUSED;
  }

  public String progress() {
    return consumed + " of " + allowance + " runs used. " + (total == 0
        ? "Discovery pending." : completed + " of " + total + " batches complete. "
            + (total - completed) + " remaining.");
  }
}
