package org.tubalabs.canai.http.ticket;

import java.util.HashMap;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import org.tubalabs.canai.board.ticket.TicketId;
import org.tubalabs.canai.board.ticket.TicketMetadata;
import org.tubalabs.canai.board.ticket.boardstate.TicketStatus;
import org.tubalabs.canai.board.ticket.history.WorkflowHistory;
import org.tubalabs.canai.board.ticket.persistence.TicketGitRepoStorage;
import org.tubalabs.canai.board.ticket.work.TicketMergeDbo;

/** Keep each handoff tied to its own saved inputs, even after rework or a revert. */
record TicketGitHistory(Map<Long, TicketMergeDbo> tests, Optional<TicketMergeDbo> current) {
  static TicketGitHistory read(TicketGitRepoStorage store, TicketMetadata ticket,
      WorkflowHistory workflow) {
    if (!ticket.type().implementation() || ticket.status() == TicketStatus.TODO) {
      return new TicketGitHistory(Map.of(), Optional.empty());
    }
    final TicketId id = ticket.id();
    final Map<Long, TicketMergeDbo> tests = new HashMap<>();
    workflow.testIterations().forEach((version, iteration) ->
        store.tested(id, iteration).ifPresent(merge -> tests.put(version, merge)));
    final Optional<TicketMergeDbo> current = store.merges().find(id, TicketMergeDbo.key(id))
        .filter(merge -> !merge.reviewOnly());
    return new TicketGitHistory(Map.copyOf(tests), current);
  }

  /** An in-progress merge or revert can have its own checkpoint outside the test iterations. */
  public Optional<TicketMergeDbo> separate() {
    return current.filter(merge -> tests.values().stream().noneMatch(test ->
        test.inputs().equals(merge.inputs()) && test.verified().equals(merge.verified())));
  }

  Map<UUID, TicketMergeDbo> exchanges() {
    final Map<UUID, TicketMergeDbo> exchanges = new HashMap<>();
    current.ifPresent(merge -> index(exchanges, merge));
    tests.values().forEach(merge -> index(exchanges, merge));
    return Map.copyOf(exchanges);
  }

  private static void index(Map<UUID, TicketMergeDbo> exchanges, TicketMergeDbo merge) {
    merge.implementation().filter(revision -> revision.source().equals(merge.source()))
        .ifPresent(revision -> exchanges.put(revision.exchange(), merge));
    merge.reportExchange().ifPresent(id -> exchanges.put(id, merge));
  }
}
