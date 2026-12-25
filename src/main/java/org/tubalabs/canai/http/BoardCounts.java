package org.tubalabs.canai.http;

import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.TreeMap;
import java.util.UUID;
import org.tubalabs.canai.board.ticket.TicketId;
import org.tubalabs.canai.board.ticket.TicketMetadata;

record BoardCounts(int ready, int unready, int running, int input, int outside, int included,
                   UUID tickets, Optional<UUID> investigations) {
  static BoardCounts from(BoardPlacement placement, List<BoardCard> cards,
      Optional<UUID> investigations) {
    final Optional<TicketMetadata> release = placement.store().releases().active();
    final Set<TicketId> members = release.map(rc -> BoardPlacement.members(
        placement.store().releases().members(rc.id()))).orElseGet(Set::of);
    int ready = 0;
    int todo = 0;
    int running = 0;
    int input = 0;
    int tests = 0;
    int included = 0;
    // Display cache IDs change on restart. Compare persisted activity in stable ticket order.
    final TreeMap<String, String> activity = new TreeMap<>();
    for (final BoardCard card : cards) {
      final TicketMetadata ticket = card.ticket();
      final boolean attention = BoardPlacement.attention(card, placement.blocked(card)).isPresent();
      final String lane = BoardPlacement.lane(ticket, attention);
      activity.put(ticket.id().value(), ticket.version() + "/" + card.activity() + "/" + lane
          + "/" + members.contains(ticket.id()));
      if (release.filter(rc -> rc.id().equals(ticket.id())).isPresent()) {
        continue;
      }
      switch (lane) {
        case "TODO" -> {
          todo++;
          if (ticket.ready()) {
            ready++;
          }
        }
        case "RUNNING" -> running++;
        case "NEEDS_INPUT" -> input++;
        case "TEST" -> {
          tests++;
          if (members.contains(ticket.id())) {
            included++;
          }
        }
        default -> {
          // Completed tickets have no lane.
        }
      }
    }
    final UUID tickets = UUID.nameUUIDFromBytes(
        activity.toString().getBytes(StandardCharsets.UTF_8));
    return new BoardCounts(ready, todo - ready, running, input, tests - included, included,
        tickets, investigations);
  }
}
