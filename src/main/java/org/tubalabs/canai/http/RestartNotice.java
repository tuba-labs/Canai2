package org.tubalabs.canai.http;

import java.util.Comparator;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;
import org.tubalabs.canai.app.restart.RestartAdmission.PendingOperation;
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
          "Finishing " + describe(status.pendingOperations()) + ". " + restrictions(status));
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

  private static String describe(Map<PendingOperation, Integer> operations) {
    final Comparator<PendingOperation> order = Comparator.comparing(PendingOperation::operation)
        .thenComparing(PendingOperation::boardName).thenComparing(PendingOperation::boardId);
    return operations.entrySet().stream().sorted(Map.Entry.comparingByKey(order))
        .map(entry -> describe(entry.getKey(), entry.getValue(), operations.keySet()))
        .collect(Collectors.joining(", "));
  }

  private static String describe(PendingOperation pending, int count, Set<PendingOperation> all) {
    final String label = switch (pending.operation()) {
      case INVESTIGATION -> "investigation message";
      case RETRY -> "investigation retry request";
      case SUGGESTION -> "ticket suggestion request";
      case REWRITE -> "ticket rewrite";
      case DREAM_UPDATE -> "Dreaming knowledge update";
      case FACT_REWRITE -> "fact rewrite";
      case SUMMARY_REWRITE -> "summary rewrite";
      case KNOWLEDGE_AUDIT -> "knowledge audit";
      case CATEGORY_DISCOVERY -> "category scan";
      case INSTRUCTION_DRAFT -> "instruction draft";
      case PRICING -> "pricing suggestion";
      case ADVICE -> "advice request";
    };
    final String work = count + " " + (count == 1 ? label : label + "s");
    if (pending.boardId().isEmpty()) {
      return work;
    }
    final boolean ambiguous = all.stream().anyMatch(other ->
        other.boardName().equals(pending.boardName())
            && !other.boardId().equals(pending.boardId()));
    return work + " on " + pending.boardName() + (ambiguous ? " (" + pending.boardId() + ")" : "");
  }
}
