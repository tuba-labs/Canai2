package org.tubalabs.canai.board.ticket.actions;

import java.util.List;
import java.util.Map;
import java.util.function.Function;
import java.util.stream.Collectors;
import org.springframework.stereotype.Component;
import org.tubalabs.canai.board.ticket.TicketDbo;
import org.tubalabs.canai.board.ticket.TicketId;
import org.tubalabs.canai.board.ticket.TicketMetadata;
import org.tubalabs.canai.board.ticket.TicketOptimisticLockingException;
import org.tubalabs.canai.board.ticket.TicketService;

@Component
public class TicketActionManager {
  private final Map<String, TicketAction> actions;

  public TicketActionManager(List<TicketAction> actions) {
    this.actions = actions.stream()
        .collect(Collectors.toUnmodifiableMap(TicketAction::id, Function.identity()));
  }

  public boolean isEnabled(String action, TicketMetadata ticket) {
    final TicketAction command = actions.get(action);
    return command != null && command.isAvailable(ticket);
  }

  public void execute(TicketService tickets, TicketId id, String action, TicketActionState shown,
      String value) {
    final TicketAction command = actions.get(action);
    if (command == null) {
      throw new IllegalArgumentException("Unknown ticket action.");
    }
    final TicketDbo ticket = load(tickets, id);
    final TicketDbo updated = change(command, shown, ticket, value);
    try {
      save(tickets, ticket, updated);
    } catch (final TicketOptimisticLockingException race) {
      final TicketDbo refreshed = load(tickets, id);
      save(tickets, refreshed, change(command, shown, refreshed, value));
    }
  }

  private static TicketDbo load(TicketService tickets, TicketId id) {
    return tickets.find(id)
        .orElseThrow(() -> new TicketOptimisticLockingException(
            "The ticket is no longer available."));
  }

  private static TicketDbo change(TicketAction command, TicketActionState shown, TicketDbo ticket,
      String value) {
    final TicketMetadata current = ticket.metadata();
    if (!command.isAvailable(current) || !shown.matchesLifecycle(current)) {
      throw conflict();
    }
    final TicketDbo updated = command.apply(ticket, value);
    if (!ticket.equals(updated) && !command.fieldUnchanged(shown, current)) {
      throw conflict();
    }
    return updated;
  }

  private static TicketOptimisticLockingException conflict() {
    return new TicketOptimisticLockingException("The ticket changed. Review it and try again.");
  }

  private static void save(TicketService tickets, TicketDbo current, TicketDbo updated) {
    if (!current.equals(updated)) {
      tickets.saveTicket(updated);
    }
  }
}
