package org.tubalabs.canai.http;

import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import org.tubalabs.canai.app.ticket.execution.DependencyGate.Decision;
import org.tubalabs.canai.app.ticket.execution.TicketPauses;
import org.tubalabs.canai.app.ticket.execution.TicketProgress.Estimate;
import org.tubalabs.canai.board.CardTint;
import org.tubalabs.canai.board.memories.MemorySuggestionService.Counts;
import org.tubalabs.canai.board.ticket.TicketId;
import org.tubalabs.canai.board.ticket.TicketType;

/** All inputs to the ticket fragments, including changes that do not write to the ticket. */
record BoardRows(Map<TicketId, Row> tickets) {
  static BoardRows from(List<BoardCard> cards, RunningTickets running,
      Map<String, Estimate> estimates, Map<TicketId, TicketPauses.Control> controls,
      Map<TicketId, Counts> reviews,
      Map<TicketId, Decision> waiting, Map<TicketId, String> titles, List<TicketId> promoting,
      Set<TicketId> hookSucceeded, Set<TicketId> included, Map<String, CardTint> colors,
      Map<TicketId, String> retries, Map<TicketId, TicketRecoveryView> recoveries,
      Set<TicketId> busy, boolean aiOnlyTesting) {
    final Map<TicketId, Row> rows = new HashMap<>();
    for (final BoardCard card : cards) {
      final TicketId id = card.ticket().id();
      final Decision decision = waiting.get(id);
      final List<String> prerequisites = decision == null ? List.of() : decision.blockers().stream()
          .map(blocker -> titles.get(blocker.id())).toList();
      rows.put(id, new Row(card, running.queued().get(id), estimates.get(id.value()),
          reviews.get(id), decision, prerequisites, promoting.contains(id),
          hookSucceeded.contains(id), included.contains(id), card.color(colors), retries.get(id),
          aiOnlyTesting && card.manual().filter(ManualTestCard::eligible).isPresent(),
          recoveries.get(id), busy.contains(id), controls.get(id)));
    }
    return new BoardRows(Map.copyOf(rows));
  }

  Set<TicketId> reusable(BoardRows previous) {
    final Set<TicketId> unchanged = new HashSet<>();
    tickets.forEach((key, row) -> {
      // Release buttons also depend on board-wide checks and the active release.
      if (row.card().ticket().type() != TicketType.RELEASE_CANDIDATE
          && row.equals(previous.tickets().get(key))) {
        unchanged.add(key);
      }
    });
    return Set.copyOf(unchanged);
  }

  record Row(BoardCard card, String queue, Estimate progress, Counts reviews, Decision waiting,
             List<String> prerequisiteTitles, boolean promoting, boolean hookSucceeded,
             boolean inCandidate, Optional<CardTint> color, String retry, boolean aiOnly,
             TicketRecoveryView recovery, boolean busy, TicketPauses.Control control) {
    public String tintStyle() {
      return color.map(value -> "--card-color: " + value.rgb()).orElse(null);
    }
  }
}
