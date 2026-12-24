package org.tubalabs.canai.http;

import java.util.List;
import java.util.Optional;
import java.util.Set;
import org.tubalabs.canai.board.ticket.TicketId;
import org.tubalabs.canai.board.ticket.TicketMetadata;

record BoardCounts(int ready, int unready, int running, int input, int outside, int included) {
  static BoardCounts from(BoardPlacement placement, List<BoardCard> cards) {
    final Optional<TicketMetadata> release = placement.store().releases().active();
    final Set<TicketId> members = release.map(rc -> BoardPlacement.members(
        placement.store().releases().members(rc.id()))).orElseGet(Set::of);
    int ready = 0;
    int todo = 0;
    int running = 0;
    int input = 0;
    int tests = 0;
    int included = 0;
    for (final BoardCard card : cards) {
      final TicketMetadata ticket = card.ticket();
      if (release.filter(rc -> rc.id().equals(ticket.id())).isPresent()) {
        continue;
      }
      final boolean attention = BoardPlacement.attention(card, placement.blocked(card)).isPresent();
      switch (BoardPlacement.lane(ticket, attention)) {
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
    return new BoardCounts(ready, todo - ready, running, input, tests - included, included);
  }
}
