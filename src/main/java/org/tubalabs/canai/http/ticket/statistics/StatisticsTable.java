package org.tubalabs.canai.http.ticket.statistics;

import java.util.ArrayList;
import java.util.List;
import java.util.function.Predicate;
import java.util.stream.Collectors;
import org.tubalabs.canai.board.ticket.history.WorkStage;
import org.tubalabs.canai.http.ticket.statistics.StatisticsHierarchy.Row;

/** Share run details across views. Only group totals need separate rows for each filter. */
record StatisticsTable(List<Entry> rows, List<Entry> totals) {
  private static final List<View> VIEWS = List.of(
      new View("all", item -> true),
      new View("implementation", StatisticsTable::implementation),
      new View("without", item -> !item.label().equals(WorkflowWindow.MANUAL_TESTING)),
      new View("running", Statistic::inRunningColumn),
      new View("running-implementation", item -> item.inRunningColumn() && implementation(item)));

  static StatisticsTable from(List<Row> rows, Row total) {
    final List<Entry> entries = new ArrayList<>();
    for (int i = 0; i < rows.size(); i++) {
      final Row row = rows.get(i);
      final Statistic item = row.item();
      if (!item.run() && !item.children().isEmpty()) {
        groups(row).stream().filter(entry -> !entry.row().item().children().isEmpty())
            .forEach(entries::add);
      } else {
        final String views = VIEWS.stream().filter(view -> view.include().test(item))
            .map(View::name).collect(Collectors.joining(" "));
        entries.add(new Entry(views, row));
        for (int child = 0; child < item.children().size(); child++) {
          entries.add(new Entry(views, rows.get(++i)));
        }
      }
    }
    return new StatisticsTable(List.copyOf(entries), groups(total));
  }

  private static List<Entry> groups(Row row) {
    return VIEWS.stream().map(view -> view.group(row)).toList();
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

  private record View(String name, Predicate<Statistic> include) {
    Entry group(Row row) {
      if (name.equals("all")) {
        return new Entry(name, row);
      }
      final Statistic group = filter(row.item(), include);
      return new Entry(name, new Row(group, row.depth(), row.open(), row.total(),
          UsageCells.from(group.runs())));
    }
  }

  record Entry(String views, Row row) {
  }
}
