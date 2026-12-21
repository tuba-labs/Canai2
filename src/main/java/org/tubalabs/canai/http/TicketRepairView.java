package org.tubalabs.canai.http;

import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.tubalabs.canai.board.ticket.TicketBlocker;
import org.tubalabs.canai.board.ticket.TicketMetadata;
import org.tubalabs.canai.board.ticket.persistence.TicketDataException;
import org.tubalabs.canai.board.ticket.persistence.TicketGitRepoStorage;
import org.tubalabs.canai.board.ticket.work.TicketRepairDbo;

public record TicketRepairView(UUID exchange, List<TicketRepairDbo> history) {
  public static TicketRepairView read(TicketGitRepoStorage store, TicketMetadata ticket) {
    try {
      final Optional<UUID> exchange = store.blocker(ticket.id())
          .filter(item -> item.kind() == TicketBlocker.Kind.EXECUTION_ERROR)
          .map(TicketBlocker::reference)
          .filter(id -> store.repairs().available(ticket, id));
      return new TicketRepairView(exchange.orElse(null),
          store.repairs().history(ticket.id()).reversed());
    } catch (final TicketDataException unavailable) {
      return new TicketRepairView(null, List.of());
    }
  }

  public String label(TicketRepairDbo attempt) {
    return switch (attempt.state()) {
      case QUEUED -> "Repair queued";
      case RUNNING -> "Repair running";
      case FAILED -> "Repair unsuccessful";
      case VERIFIED -> "Repair verified";
    };
  }

  public boolean pending() {
    return !history.isEmpty() && history.getFirst().pending();
  }
}
