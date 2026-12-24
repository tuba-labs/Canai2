package org.tubalabs.canai.http.dashboard;

import java.math.BigDecimal;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import org.tubalabs.canai.app.metrics.history.ResourceReport;
import org.tubalabs.canai.app.usage.Dimensions;
import org.tubalabs.canai.app.usage.DreamUsage;
import org.tubalabs.canai.app.usage.UsageDbo;
import org.tubalabs.canai.app.usage.UsageReport;
import org.tubalabs.canai.app.usage.UsageTotals;
import org.tubalabs.canai.app.usage.tests.TestRanking;

/** Distinct identities stay on the server. Only the requested hour exposes execution links. */
record DashboardSnapshot(long from, long to, long at, Long started, boolean incomplete,
                         Map<String, Set<String>> choices, Metrics totals, Map<Long, Long> trend,
                         Set<Long> executions, Map<String, Map<String, Metrics>> groups,
                         Map<String, Long> tools, Map<String, Long> internal,
                         Map<String, Long> skills, long toolFailures, List<DreamUsage> dreaming,
                         ResourceReport resources, InterviewReport recommendations,
                         List<TestRanking.Row> slowestTests, boolean partialTestTimings) {
  static DashboardSnapshot of(long from, long to, long at, Long started, UsageReport report,
      ResourceReport resources, InterviewReport recommendations) {
    final Map<String, Map<String, Metrics>> groups = new LinkedHashMap<>();
    report.groups.forEach((name, rows) -> {
      final Map<String, Metrics> values = new LinkedHashMap<>();
      rows.forEach((key, value) -> values.put(key, Metrics.of(value)));
      groups.put(name, values);
    });
    final UsageTotals total = report.totals;
    return new DashboardSnapshot(from, to, at, started, report.incomplete, report.choices,
        Metrics.of(total), report.trend, report.executions, groups, total.tools, total.internal,
        total.skills, total.toolFailures, report.dreaming(), resources, recommendations,
        report.tests.rows(), report.tests.partial || report.incomplete);
  }

  record Metrics(long attempts, long failed, long input, long cached, long output, long samples,
                 long knownCache, long missingTokens, long completionOnly, BigDecimal usd,
                 long priced, long sessions, long sessionReports, long elapsed, long timed,
                 long resource, long resourceReports, long merge, long merges, long tickets,
                 long queue, long tools, long skills, long interrupted) {
    static Metrics of(UsageTotals t) {
      return new Metrics(t.attempts, t.failed, t.input, t.cached, t.output, t.samples,
          t.knownCache, t.missingTokens, t.completionOnly, t.usd, t.priced, t.sessions.size(),
          t.sessionReports, t.elapsed, t.timed, t.resource, t.resourceReports, t.merge, t.merges,
          t.worker.size(), sum(t.worker), sum(t.tools), sum(t.skills), t.interrupted);
    }

    private static long sum(Map<String, Long> counts) {
      return counts.values().stream().mapToLong(Long::longValue).sum();
    }
  }

  record Execution(UUID id, String ticket, long start, long end, Dimensions dimensions,
                   boolean failed, Long tokens, Long elapsed, boolean incremental,
                   boolean interrupted) {
    static Execution of(UsageDbo item) {
      final Long tokens = item.usage().samples().isEmpty() ? null : item.usage().samples().stream()
          .mapToLong(sample -> sample.tokens().inputTokens() + sample.tokens().outputTokens())
          .sum();
      return new Execution(item.id(), item.ticket(), item.start(), item.end(), item.dimensions(),
          item.failed(), tokens, item.elapsed(), item.incremental(), item.interrupted());
    }
  }
}
