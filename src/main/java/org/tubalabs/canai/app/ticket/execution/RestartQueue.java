package org.tubalabs.canai.app.ticket.execution;

import java.time.Instant;
import java.util.HashSet;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentMap;
import lombok.Getter;
import lombok.RequiredArgsConstructor;
import org.tubalabs.canai.app.ticket.execution.TicketWorkCandidate.Key;
import org.tubalabs.canai.board.ticket.TicketMetadata;
import org.tubalabs.canai.board.ticket.boardstate.TicketStatus;

/** One managed preparation. Only workers and automatic checkout refreshes can advance a pin. */
@RequiredArgsConstructor
final class RestartQueue {
  @Getter
  private final Instant cutoff;
  private final Set<String> boards = new HashSet<>();
  private final ConcurrentMap<Key, Long> versions = new ConcurrentHashMap<>();
  private boolean refreshed;

  void include(String board) {
    boards.add(board);
  }

  boolean includes(String board) {
    return boards.contains(board);
  }

  boolean hasQueue() {
    return versions.keySet().stream().anyMatch(key -> includes(key.boardId()));
  }

  void capture(TicketWorkCandidate candidate) {
    versions.putIfAbsent(candidate.key(), candidate.ticket().version());
  }

  boolean includes(String board, TicketMetadata ticket) {
    return versions.getOrDefault(new Key(board, ticket.id()), 0L) == ticket.version();
  }

  void started(TicketWorkCandidate candidate) {
    versions.remove(candidate.key(), candidate.ticket().version());
  }

  void completed(TicketWorkCandidate candidate) {
    final TicketMetadata next = candidate.store().metadata(candidate.ticket().id());
    if (next.status() == TicketStatus.RUNNING && next.ready()
        && next.version() > candidate.ticket().version()
        && next.responseVersion() == candidate.ticket().responseVersion()
        && next.releaseCandidate().isEmpty()
        && next.ticketSubState().orElseThrow() != TicketStatus.RUNNING.substate().CANCELING
        && candidate.store().blocker(next.id()).isEmpty()) {
      versions.put(candidate.key(), next.version());
    }
  }

  void refreshed(TicketWorkCandidate candidate) {
    final long version = candidate.ticket().version();
    refreshed |= versions.replace(candidate.key(), version, version + 1);
  }

  boolean rescan() {
    final boolean changed = refreshed;
    refreshed = false;
    return changed;
  }
}
