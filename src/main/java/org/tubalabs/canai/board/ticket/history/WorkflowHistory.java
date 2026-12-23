package org.tubalabs.canai.board.ticket.history;

import java.time.OffsetDateTime;
import java.util.List;
import java.util.NavigableMap;
import java.util.Optional;
import java.util.TreeMap;
import org.tubalabs.canai.board.ticket.boardstate.TicketStatus;

/** Version order disambiguates transitions recorded at the same clock instant. */
public final class WorkflowHistory {
  private final NavigableMap<Long, TicketTransitionDbo> transitions = new TreeMap<>();
  private final NavigableMap<Long, Integer> arrivals = new TreeMap<>();
  private final int next;

  public WorkflowHistory(int responseVersion, List<TicketTransitionDbo> changes) {
    next = responseVersion + 1;
    int iteration = responseVersion;
    for (final TicketTransitionDbo change : changes.reversed()) {
      transitions.put(change.ticketVersion(), change);
      if (change.status() == TicketStatus.TEST) {
        arrivals.put(change.ticketVersion(), iteration--);
      }
    }
  }

  public Optional<TicketStatus> status(TicketTimeDbo event) {
    return Optional.ofNullable(transitions.floorEntry(event.ticketVersion()))
        .map(entry -> entry.getValue().status());
  }

  public Optional<WorkStage> stage(TicketTimeDbo event) {
    return Optional.ofNullable(transitions.floorEntry(event.ticketVersion()))
        .flatMap(entry -> entry.getValue().step()).map(WorkStage::of);
  }

  public int iteration(TicketTimeDbo event) {
    return Optional.ofNullable(arrivals.ceilingEntry(event.ticketVersion()))
        .map(entry -> entry.getValue()).orElse(next);
  }

  public int iteration(OffsetDateTime request) {
    return arrivals.entrySet().stream()
        .filter(entry -> transitions.get(entry.getKey()).entered().isAfter(request))
        .map(entry -> entry.getValue()).findFirst().orElse(next);
  }

  public Optional<OffsetDateTime> firstTest() {
    return arrivals.entrySet().stream().filter(entry -> entry.getValue() == 1)
        .map(entry -> transitions.get(entry.getKey()).entered()).findFirst();
  }
}
