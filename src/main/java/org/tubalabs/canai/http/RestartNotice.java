package org.tubalabs.canai.http;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import org.tubalabs.canai.app.restart.RestartAdmission.Operation;
import org.tubalabs.canai.app.restart.RestartAdmission.Phase;
import org.tubalabs.canai.app.restart.RestartAdmission.Status;

record RestartNotice(Status status, String heading, String detail) {
  static RestartNotice from(Status status) {
    if (status.handover()) {
      return status.paused()
          ? new RestartNotice(status, "Ticket work paused", reason(status))
          : new RestartNotice(status, "", "");
    }
    if (status.upgrading() && status.phase() != Phase.RESTARTING) {
      return new RestartNotice(status, "Agent upgrade",
          "New ticket starts are paused across all boards. "
              + (status.paused() ? reason(status) : "See App settings for progress."));
    }
    return switch (status.phase()) {
      case NORMAL -> status.acceptingWork() ? new RestartNotice(status, "", "") : waiting(status);
      case TICKETS -> waiting(status);
      case AI -> new RestartNotice(status, "Restart pending",
          "Finishing " + describe(status.operations()) + ". " + restrictions(status));
      case RESTARTING -> new RestartNotice(status, "Canai is restarting",
          "Changes are temporarily disabled. We’ll reconnect automatically.");
    };
  }

  private static RestartNotice waiting(Status status) {
    final String heading = status.paused() && status.phase() == Phase.NORMAL && !status.aiPaused()
        ? "Ticket work paused" : "Restart pending";
    final String waiting = status.workers() == 0 ? ""
        : "Waiting for " + status.workers() + " running ticket"
            + (status.workers() == 1 ? "" : "s") + " to finish. ";
    return new RestartNotice(status, heading, waiting + restrictions(status));
  }

  private static String restrictions(Status status) {
    return (status.aiPaused() ? "New AI requests are paused. " : "") + reason(status);
  }

  private static String reason(Status status) {
    if (!status.reason().isBlank()) {
      return status.reason();
    }
    return status.resumesOnStart() ? "New tickets will start after restart."
        : "Resume work in App settings to start new tickets.";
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
          case DREAM_UPDATE -> "Dreaming knowledge update";
          case FACT_REWRITE -> "fact rewrite";
          case CATEGORY_DISCOVERY -> "category scan";
          case INSTRUCTION_DRAFT -> "instruction draft";
          case PRICING -> "pricing suggestion";
          case ADVICE -> "advice request";
        };
        parts.add(count + " " + (count == 1 ? label : label + "s"));
      }
    }
    return String.join(", ", parts);
  }
}
