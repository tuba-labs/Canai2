package org.tubalabs.canai.integration.notification;

import java.util.Optional;
import java.util.UUID;
import org.springframework.stereotype.Component;

/** A local dry run. No network calls or storage of message contents. */
@Component
final class SimulationProvider implements NotificationProvider {
  @Override
  public String id() {
    return "Simulation";
  }

  @Override
  public boolean replies() {
    return true;
  }

  @Override
  public boolean idempotent() {
    return true;
  }

  @Override
  public Result send(Access access, UUID key, Notification message, Optional<String> parent) {
    return Result.delivered(key.toString());
  }
}
