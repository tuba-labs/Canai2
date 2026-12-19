package org.tubalabs.canai.http;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import org.tubalabs.canai.app.restart.RestartAdmission.Operation;
import org.tubalabs.canai.app.restart.RestartAdmission.Status;

record RestartNotice(Status status, String heading, String detail) {
  static RestartNotice from(Status status) {
    return switch (status.phase()) {
      case NORMAL -> new RestartNotice(status, "", "");
      case TICKETS -> new RestartNotice(status, "Restart pending",
          "Waiting for " + status.workers() + " running ticket"
              + (status.workers() == 1 ? "" : "s")
              + " to finish. New tickets will start after restart.");
      case AI -> new RestartNotice(status, "Restart pending",
          "Finishing " + describe(status.operations())
              + ". New AI requests are paused. Queued tickets will start after restart.");
      case RESTARTING -> new RestartNotice(status, "Canai is restarting",
          "Changes are temporarily disabled. We’ll reconnect automatically.");
    };
  }

  private static String describe(Map<Operation, Integer> operations) {
    final List<String> parts = new ArrayList<>();
    for (final Operation operation : Operation.values()) {
      final int count = operations.getOrDefault(operation, 0);
      if (count > 0) {
        final String label = switch (operation) {
          case INVESTIGATION -> "investigation message";
          case RETRY -> "investigation retry request";
          case SUGGESTION -> "ticket suggestion request";
          case REWRITE -> "ticket rewrite";
          case FACT_REWRITE -> "fact rewrite";
          case PRICING -> "pricing suggestion";
          case ADVICE -> "advice request";
        };
        parts.add(count + " " + (count == 1 ? label : label + "s"));
      }
    }
    return String.join(", ", parts);
  }
}
