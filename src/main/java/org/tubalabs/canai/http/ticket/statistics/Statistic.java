package org.tubalabs.canai.http.ticket.statistics;

import java.util.List;
import lombok.Builder;
import org.tubalabs.canai.http.ticket.TimingBreakdown;

@Builder(toBuilder = true)
record Statistic(String key, String label, String hint, long ms, boolean live,
                 boolean inRunningColumn, List<StatisticsRun> runs, List<Statistic> children,
                 TimingBreakdown timing) {
  static Statistic leaf(String label, String hint, long ms, boolean live, boolean inRunningColumn) {
    return new Statistic("", label, hint, ms, live, inRunningColumn, List.of(), List.of(), null);
  }

  static Statistic group(String key, String label, List<Statistic> children) {
    return new Statistic(key, label, "", children.stream().mapToLong(Statistic::ms).sum(),
        children.stream().anyMatch(Statistic::live),
        children.stream().anyMatch(Statistic::inRunningColumn),
        children.stream().flatMap(child -> child.runs().stream()).toList(),
        List.copyOf(children), null);
  }

  public boolean run() {
    return key.startsWith("run-");
  }
}
