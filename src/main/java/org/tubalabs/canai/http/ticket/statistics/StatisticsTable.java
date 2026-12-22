package org.tubalabs.canai.http.ticket.statistics;

import java.util.ArrayList;
import java.util.List;
import java.util.function.Predicate;
import org.tubalabs.canai.board.ticket.history.WorkStage;
import org.tubalabs.canai.http.ticket.statistics.StatisticsHierarchy.Row;

/** Share run details across views. Only group totals need separate rows for each filter. */
record StatisticsTable(List<Entry> rows, List<Entry> totals) {
  static StatisticsTable from(List<Row> rows, Row total) {
    final List<Entry> entries = new ArrayList<>();
    for (int i = 0; i < rows.size(); i++) {
      final Row row = rows.get(i);
      final Statistic item = row.item();
      if (!item.run() && !item.children().isEmpty()) {
        groups(row).stream().filter(entry -> !entry.row().item().children().isEmpty())
            .forEach(entries::add);
      } else {
        final String views = implementation(item) ? "all implementation without"
            : withoutManualTest(item) ? "all without" : "all";
        entries.add(new Entry(views, row));
        for (int child = 0; child < item.children().size(); child++) {
          entries.add(new Entry(views, rows.get(++i)));
        }
      }
    }
    return new StatisticsTable(List.copyOf(entries), groups(total));
  }

  private static List<Entry> groups(Row row) {
    return List.of(new Entry("all", row),
        filtered(row, "implementation", StatisticsTable::implementation),
        filtered(row, "without", StatisticsTable::withoutManualTest));
  }

  private static Entry filtered(Row row, String view, Predicate<Statistic> include) {
    final Statistic group = filter(row.item(), include);
    return new Entry(view, new Row(group, row.depth(), row.open(), row.total(),
        UsageCells.from(group.runs())));
  }

  private static Statistic filter(Statistic group, Predicate<Statistic> include) {
    final List<Statistic> children = new ArrayList<>();
    for (final Statistic child : group.children()) {
      if (!child.run() && !child.children().isEmpty()) {
        final Statistic nested = filter(child, include);
        if (!nested.children().isEmpty()) {
          children.add(nested);
        }
      } else if (include.test(child)) {
        children.add(child);
      }
    }
    return Statistic.group(group.key(), group.label(), children);
  }

  private static boolean implementation(Statistic item) {
    return item.run() && item.runs().getFirst().attempt().stage() == WorkStage.IMPLEMENTATION;
  }

  private static boolean withoutManualTest(Statistic item) {
    return !item.label().equals(WorkflowWindow.MANUAL_TESTING);
  }

  record Entry(String views, Row row) {
  }
}
