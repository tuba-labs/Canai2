package org.tubalabs.canai.http.ticket.statistics;

import static org.tubalabs.canai.http.ticket.TimingBreakdown.duration;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.time.temporal.ChronoUnit;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.TreeMap;
import org.tubalabs.canai.app.board.data.TicketCostEstimator;
import org.tubalabs.canai.app.board.data.TicketRunEstimate;
import org.tubalabs.canai.app.board.data.TicketUsage;
import org.tubalabs.canai.board.memories.MemoryCategoryName;
import org.tubalabs.canai.board.ticket.TicketId;
import org.tubalabs.canai.board.ticket.persistence.TicketGitRepoStorage;
import org.tubalabs.canai.http.TokenBreakdown;
import org.tubalabs.canai.http.ticket.statistics.SelectedTest.Snapshot;
import org.tubalabs.canai.integration.ai.TokenCharges;

record ManualTestStatistics(List<Row> tickets, Totals total, List<Row> highest, List<Row> lowest,
                            Map<String, Integer> categories, long uncategorized, long unranked,
                            OffsetDateTime asOf, Period period) {
  static ManualTestStatistics from(List<SelectedTest> checks, TicketGitRepoStorage store,
      TicketCostEstimator estimator) {
    final OffsetDateTime asOf = store.timeLog().now();
    final long now = StatisticsRun.millis(asOf);
    final List<Snapshot> selection = checks.stream()
        .map(check -> check.read(store, estimator, now)).toList();
    final List<Row> rows = selection.stream().map(Row::from).toList();
    final List<Row> priced = rows.stream().filter(row -> row.price().isPresent()).toList();
    final Comparator<Row> cost = Comparator.comparing(row -> row.price().orElseThrow());
    final List<TicketRunEstimate> runs = selection.stream().flatMap(item -> item.runs().stream())
        .toList();
    final Totals total = Totals.from(selection, TicketUsage.summarize(runs));
    final long uncategorized = selection.stream()
        .filter(item -> item.categories().isEmpty()).count();
    return new ManualTestStatistics(rows, total,
        priced.stream().sorted(cost.reversed()).limit(3).toList(),
        priced.stream().sorted(cost).limit(3).toList(),
        categories(selection), uncategorized, rows.size() - priced.size(),
        asOf.truncatedTo(ChronoUnit.SECONDS), Period.from(selection));
  }

  record Period(LocalDate firstCreated, Optional<LocalDate> lastManualTest) {
    static Period from(List<Snapshot> selection) {
      final LocalDate first = selection.stream().map(Snapshot::created)
          .min(OffsetDateTime::compareTo).map(Period::utcDate).orElseThrow();
      if (selection.stream().anyMatch(item -> item.manualTest().isEmpty())) {
        return new Period(first, Optional.empty());
      }
      return new Period(first, selection.stream().map(item -> item.manualTest().orElseThrow())
          .max(OffsetDateTime::compareTo).map(Period::utcDate));
    }

    private static LocalDate utcDate(OffsetDateTime timestamp) {
      return timestamp.withOffsetSameInstant(ZoneOffset.UTC).toLocalDate();
    }
  }

  private static Map<String, Integer> categories(List<Snapshot> selection) {
    final Map<String, Integer> counts =
        new TreeMap<>(Comparator.comparing(MemoryCategoryName::key));
    for (final Snapshot item : selection) {
      final Set<String> seen = new HashSet<>();
      for (final String name : item.categories()) {
        if (seen.add(MemoryCategoryName.key(name))) {
          counts.merge(name, 1, Integer::sum);
        }
      }
    }
    return counts;
  }

  record Row(TicketId id, String title, Totals totals, Optional<BigDecimal> price,
             List<TicketRunEstimate> estimates) {
    static Row from(Snapshot item) {
      final TicketUsage usage = TicketUsage.summarize(item.runs());
      return new Row(item.id(), item.title(), Totals.from(List.of(item), usage),
          usage.partial() ? Optional.empty() : usage.usd().map(TokenCharges::total), item.runs());
    }

    public List<ReportRun> runs() {
      return estimates.stream().map(ReportRun::from)
          .sorted(Comparator.comparing(ReportRun::started)).toList();
    }
  }

  record Totals(String elapsed, String active, TokenBreakdown usage, String tokens, String cost) {
    static Totals from(List<Snapshot> items, TicketUsage usage) {
      final long elapsed = items.stream().mapToLong(Snapshot::elapsed).sum();
      final long active = items.stream().mapToLong(Snapshot::active).filter(ms -> ms >= 0).sum();
      final long unknown = items.stream().filter(item -> item.active() < 0).count();
      final String time = unknown == items.size() ? "N/A"
          : duration(active) + (unknown > 0 ? " partial" : "");
      final boolean missing = items.stream().anyMatch(item -> item.runs().isEmpty());
      final TokenBreakdown breakdown = TokenBreakdown.from(usage);
      final boolean partialTokens = usage.tokens().isPresent()
          && (missing || usage.reported() < usage.attempts());
      // TokenBreakdown already labels partially priced runs. Include tickets with no runs too.
      final boolean partialCost = missing && usage.usd().isPresent() && !usage.partial();
      return new Totals(duration(elapsed), time, breakdown,
          breakdown.totalTokens() + (partialTokens ? " partial" : ""),
          breakdown.totalCost() + (partialCost ? " partial" : ""));
    }
  }
}
