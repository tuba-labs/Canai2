package org.tubalabs.canai.app.ticket.execution;

import java.time.Instant;
import java.util.Comparator;
import java.util.List;
import java.util.Optional;
import org.tubalabs.canai.app.ticket.execution.TicketWorkCandidate.Tier;
import org.tubalabs.canai.board.ticket.TicketPriority;

final class TicketWorkOrder {
  private static final Comparator<TicketWorkCandidate> BY_CREATION =
      Comparator.comparing((TicketWorkCandidate item) -> item.ticket().created().toInstant())
          .thenComparing(item -> item.ticket().id().value()).thenComparing(item -> item.board().id());

  private TicketWorkOrder() {
  }

  static Optional<TicketWorkCandidate> next(List<TicketWorkCandidate> candidates,
      String afterBoard) {
    return candidates.stream().min(Comparator.comparingInt(TicketWorkOrder::rank)
        .thenComparing(TicketWorkOrder::order)
        .thenComparing(item -> rotatesAcrossBoards(item)
            && item.board().id().compareTo(afterBoard) <= 0)
        .thenComparing(item -> rotatesAcrossBoards(item) ? item.board().id() : "")
        .thenComparing(item -> item.ticket().priority(), Comparator.reverseOrder())
        .thenComparing(BY_CREATION));
  }

  static boolean rotatesAcrossBoards(TicketWorkCandidate candidate) {
    return rank(candidate) >= 3;
  }

  private static int rank(TicketWorkCandidate candidate) {
    if (candidate.tier() == Tier.RECOVERY) {
      return 0;
    }
    if (candidate.ticket().priority() == TicketPriority.EMERGENCY) {
      return candidate.tier() == Tier.NEEDS_INPUT ? 1 : 2;
    }
    return candidate.tier() == Tier.NEEDS_INPUT ? 3 : 4;
  }

  private static Instant order(TicketWorkCandidate candidate) {
    return candidate.tier() == Tier.RECOVERY ? candidate.heartbeat() : Instant.MAX;
  }
}
