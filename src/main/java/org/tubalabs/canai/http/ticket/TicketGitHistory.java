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
record TicketGitHistory(Map<Long, MergeView> tests, Optional<TicketMergeDbo> current) {
  static TicketGitHistory read(TicketGitRepoStorage store, TicketMetadata ticket,
      WorkflowHistory workflow) {
    if (!ticket.type().implementation() || ticket.status() == TicketStatus.TODO) {
      return new TicketGitHistory(Map.of(), Optional.empty());
    }
    final TicketId id = ticket.id();
    final Map<Long, Integer> iterations = workflow.testIterations();
    final Map<Integer, TicketMergeDbo> tested = new HashMap<>();
    iterations.values().forEach(iteration ->
        store.tested(id, iteration).ifPresent(merge -> tested.put(iteration, merge)));
    final Map<Long, MergeView> tests = new HashMap<>();
    iterations.forEach((version, iteration) -> {
      final TicketMergeDbo merge = tested.get(iteration);
      if (merge != null) {
        final Optional<String> previous = Optional.ofNullable(tested.get(iteration - 1))
            .flatMap(TicketMergeDbo::verified);
        tests.put(version, new MergeView(merge, previous));
      }
    });
    final Optional<TicketMergeDbo> current = store.merges().find(id, TicketMergeDbo.key(id))
        .filter(merge -> !merge.reviewOnly());
    return new TicketGitHistory(Map.copyOf(tests), current);
  }

  /** An in-progress merge or revert can have its own checkpoint outside the test iterations. */
  public Optional<MergeView> separate() {
    return current.filter(merge -> tests.values().stream().map(MergeView::checkpoint)
        .noneMatch(test -> test.inputs().equals(merge.inputs())
            && test.verified().equals(merge.verified()))).map(MergeView::new);
  }

  Map<UUID, MergeView> exchanges() {
    final Map<UUID, MergeView> exchanges = new HashMap<>();
    current.map(MergeView::new).ifPresent(merge -> index(exchanges, merge));
    tests.values().forEach(merge -> index(exchanges, merge));
    return Map.copyOf(exchanges);
  }

  private static void index(Map<UUID, MergeView> exchanges, MergeView view) {
    final TicketMergeDbo merge = view.checkpoint();
    merge.implementation().filter(revision -> revision.source().equals(merge.source()))
        .ifPresent(revision -> exchanges.put(revision.exchange(), view));
    merge.reportExchange().ifPresent(id -> exchanges.put(id, view));
  }
}
