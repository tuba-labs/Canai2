package org.tubalabs.canai.http.ticket.statistics;

import java.util.ArrayList;
import java.util.List;
import org.tubalabs.canai.http.ticket.TimingBreakdown;

/** Keep interruptions between attempts in place, even within a retried stage. */
final class StatisticsHierarchy {
  private final List<Statistic> root = new ArrayList<>();
  private final List<Statistic> iteration = new ArrayList<>();
  private final List<Statistic> stage = new ArrayList<>();
  private final List<Statistic> gap = new ArrayList<>();
  private int number;

  void add(int next, Statistic item) {
    if (next != number) {
      finishIteration();
      number = next;
    }
    if (item.run()) {
      if (!stage.isEmpty() && !run(stage.getFirst()).stage().equals(run(item).stage())) {
        finishStage();
      }
      if (stage.isEmpty()) {
        iteration.addAll(gap);
      } else {
        stage.addAll(gap);
      }
      gap.clear();
      stage.add(item);
    } else if (item.ms() > 0 || item.live()) {
      gap.add(item);
    }
  }

  private static StatisticsRun run(Statistic item) {
    return item.runs().getFirst();
  }

  private void finishStage() {
    if (stage.size() == 1) {
      iteration.add(stage.getFirst());
    } else if (!stage.isEmpty()) {
      final List<Statistic> children = stage.stream().map(item -> item.run()
          ? item.toBuilder().label("Run " + run(item).attempt().number() + run(item).suffix())
              .build() : item).toList();
      iteration.add(Statistic.group("stage-" + stage.getFirst().key(),
          run(stage.getFirst()).stage(), children));
    }
    stage.clear();
  }

  private void finishIteration() {
    finishStage();
    iteration.addAll(gap);
    gap.clear();
    if (number == 0) {
      root.addAll(iteration);
    } else if (!iteration.isEmpty()) {
      root.add(Statistic.group("iteration-" + number, "Iteration " + number, iteration));
    }
    iteration.clear();
  }

  List<Row> rows() {
    finishIteration();
    final List<Statistic> groups = root.stream().filter(StatisticsHierarchy::iteration).toList();
    final Statistic total = Statistic.group("total", "Total", root);
    final List<Row> rows = new ArrayList<>();
    for (final Statistic item : root) {
      if (groups.size() == 1 && iteration(item)) {
        item.children().forEach(child -> append(rows, child, 0, false, total.ms()));
      } else {
        append(rows, item, 0, !groups.isEmpty() && item == groups.getLast(), total.ms());
      }
    }
    rows.add(new Row(total, 0, false, total.ms(), UsageCells.from(total.runs())));
    return List.copyOf(rows);
  }

  private static boolean iteration(Statistic item) {
    return item.key().startsWith("iteration-");
  }

  private static void append(List<Row> rows, Statistic item, int depth, boolean open, long total) {
    if (item.run() && run(item).empty()) {
      return;
    }
    rows.add(new Row(item, depth, open, total, UsageCells.from(item.runs())));
    item.children().forEach(child -> append(rows, child, depth + 1, false, total));
  }

  record Row(Statistic item, int depth, boolean open, long total, UsageCells usage) {
    public String duration() {
      if (unknown()) {
        return "N/A";
      }
      return TimingBreakdown.duration(item.ms());
    }

    public boolean unknown() {
      return item.run() && item.timing() == null && item.ms() == 0 && !item.live();
    }

    public double percent() {
      return total == 0 ? 0 : item.ms() * 100.0 / total;
    }

    public String share() {
      if (unknown()) {
        return "N/A";
      }
      return percent() > 0 && percent() < 1 ? "<1%" : Math.round(percent()) + "%";
    }
  }
}
