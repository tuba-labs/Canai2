package org.tubalabs.canai.http.ticket.statistics;

import java.time.Instant;
import java.util.Deque;
import java.util.List;
import lombok.Getter;
import lombok.experimental.Accessors;
import org.tubalabs.canai.board.ticket.history.WorkStage;
import org.tubalabs.canai.http.ticket.statistics.StatisticsHierarchy.Row;

/** A monotonic cursor partitions each workflow interval, even with overlapping requests. */
final class ElapsedLedger {
  private final StatisticsHierarchy hierarchy = new StatisticsHierarchy();
  private final Deque<StatisticsRun> runs;
  private long cursor;
  @Getter
  @Accessors(fluent = true)
  private long active;

  private ElapsedLedger(Deque<StatisticsRun> runs, long start) {
    this.runs = runs;
    cursor = start;
  }

  static ElapsedLedger measure(List<WorkflowWindow> windows, Deque<StatisticsRun> runs,
      long end, boolean live) {
    final ElapsedLedger ledger = new ElapsedLedger(runs, windows.getFirst().start());
    for (int i = 0; i < windows.size(); i++) {
      final boolean last = i == windows.size() - 1;
      ledger.accept(windows.get(i), last ? end : Math.min(end, windows.get(i + 1).start()),
          last, last && live);
    }
    return ledger;
  }

  private void accept(WorkflowWindow window, long boundary, boolean last, boolean live) {
    final long end = Math.max(cursor, boundary);
    if (window.active()) {
      active += end - cursor;
    }
    boolean pending = false;
    final String label = window.label().equals("Merge execution") && !runs.isEmpty()
        && runs.getFirst().start() < end && runs.getFirst().attempt().stage() == WorkStage.MERGE
        ? "Workflow overhead" : window.label();
    while (!runs.isEmpty() && (last || runs.getFirst().start() < end)) {
      final StatisticsRun run = runs.removeFirst();
      final long start = Math.clamp(run.start(), cursor, end);
      gap(window, label, start, false);
      final long until = runs.isEmpty() ? end : Math.clamp(runs.getFirst().start(), start, end);
      final long before = Math.max(0, start - run.start());
      final long ms = Math.clamp(run.duration(end) - before, 0, until - start);
      final Statistic item = RunActivities.row(run, ms, window.inRunningColumn());
      pending = run.pending();
      hierarchy.add(window.iteration() == 0 ? 0 : run.attempt().iteration(), item);
      cursor += ms;
    }
    gap(window, label, end, live && !pending);
  }

  private void gap(WorkflowWindow window, String label, long end, boolean live) {
    if (end > cursor || live) {
      hierarchy.add(window.iteration(), Statistic.leaf(label,
          "From " + Instant.ofEpochMilli(cursor), end - cursor, live, window.inRunningColumn()));
    }
    cursor = end;
  }

  List<Row> rows() {
    return hierarchy.rows();
  }
}
