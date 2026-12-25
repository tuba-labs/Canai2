package org.tubalabs.canai.http;

import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.tubalabs.canai.app.ticket.execution.DependencyGate.Decision;
import org.tubalabs.canai.board.ticket.TicketId;
import org.tubalabs.canai.board.ticket.TicketMetadata;
import org.tubalabs.canai.board.ticket.boardstate.TicketSubState;

/** A single board refresh, after separating tickets that need attention and the release. */
record RunningTickets(List<TicketMetadata> tickets, Map<TicketId, String> queued,
                      int paused) {
  static RunningTickets forLane(List<TicketMetadata> running, Set<TicketId> workers,
      Map<TicketId, Decision> dependencies, Set<TicketId> paused) {
    final Map<TicketId, String> queued = new HashMap<>();
    int held = 0;
    for (final TicketMetadata ticket : running) {
      if (workers.contains(ticket.id())) {
        continue;
      }
      if (paused.contains(ticket.id())) {
        held++;
      } else {
        queued.put(ticket.id(), waitingLabel(ticket, dependencies.get(ticket.id())));
      }
    }
    // Stable sort retains the board's newest-first order within each group.
    final List<TicketMetadata> ordered = running.stream()
        .sorted(Comparator.comparingInt(ticket -> workers.contains(ticket.id()) ? 0
            : paused.contains(ticket.id()) ? 2 : 1)).toList();
    return new RunningTickets(ordered, Map.copyOf(queued), held);
  }

  public int activeCount() {
    return tickets.size() - queued.size() - paused;
  }

  private static String waitingLabel(TicketMetadata ticket, Decision decision) {
    if (decision != null) {
      return decision.automatic() ? "Waiting for checkout refresh" : "Waiting for prerequisite";
    }
    return switch (ticket.ticketSubState().map(TicketSubState::name).orElse("")) {
      case "CODE_HEALTH" -> ticket.health().orElseThrow().paused()
          ? "Code health paused · Continue in Dreaming settings" : "Waiting for Code health";
      case "DREAMING" -> "Waiting for Dreaming";
      case "YOLO_PLAN" -> "Waiting for read-only planning";
      case "YOLO_EXECUTE" -> "Waiting for YOLO execution";
      case "MAINTENANCE_PLAN" -> "Waiting for maintenance plan";
      case "MAINTENANCE_EXECUTE" -> "Waiting to perform maintenance";
      case "MAINTENANCE_VERIFY" -> "Waiting for verification";
      case "DESIGNING" -> "Waiting for design";
      case "IMPLEMENTING" -> "Waiting for implementation";
      case "MERGING" -> "Merge recovery";
      case "REVERTING" -> "Waiting for revert";
      case "CANCELING" -> "Waiting for cleanup";
      default -> "Waiting for worker";
    };
  }
}
