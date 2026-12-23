package org.tubalabs.canai.http.statistics;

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
import org.tubalabs.canai.app.board.data.TicketUsage;
import org.tubalabs.canai.board.memories.MemoryCategoryName;
import org.tubalabs.canai.http.TokenBreakdown;
import org.tubalabs.canai.integration.ai.TokenCharges;

public record SelectionReport(List<Row> items, Totals total, List<Row> highest, List<Row> lowest,
                              Map<String, Integer> categories, long uncategorized, long unranked,
                              OffsetDateTime asOf, Period period) {
  public static SelectionReport from(List<ReportItem> selection, OffsetDateTime asOf) {
    final List<Row> rows = selection.stream().map(Row::from).toList();
    final List<Row> priced = rows.stream().filter(row -> row.price().isPresent()).toList();
    final Comparator<Row> cost = Comparator.comparing(row -> row.price().orElseThrow());
    final List<ReportRun> runs = selection.stream().flatMap(item -> item.runs().stream())
        .toList();
    final Totals total = Totals.from(selection, TicketUsage.summarize(runs));
    final long uncategorized = selection.stream()
        .filter(item -> item.categories().isEmpty()).count();
    return new SelectionReport(rows, total,
        priced.stream().sorted(cost.reversed()).limit(3).toList(),
        priced.stream().sorted(cost).limit(3).toList(),
        categories(selection), uncategorized, rows.size() - priced.size(),
        asOf.truncatedTo(ChronoUnit.SECONDS), Period.from(selection));
  }

  public record Period(LocalDate firstCreated, Optional<LocalDate> lastActivity) {
    public static Period from(List<ReportItem> selection) {
      final LocalDate first = selection.stream().map(ReportItem::created)
          .min(OffsetDateTime::compareTo).map(Period::utcDate).orElseThrow();
      if (selection.stream().anyMatch(item -> item.end().isEmpty())) {
        return new Period(first, Optional.empty());
      }
      return new Period(first, selection.stream().map(item -> item.end().orElseThrow())
          .max(OffsetDateTime::compareTo).map(Period::utcDate));
    }

    private static LocalDate utcDate(OffsetDateTime timestamp) {
      return timestamp.withOffsetSameInstant(ZoneOffset.UTC).toLocalDate();
    }
  }

  private static Map<String, Integer> categories(List<ReportItem> selection) {
    final Map<String, Integer> counts =
        new TreeMap<>(Comparator.comparing(MemoryCategoryName::key));
    for (final ReportItem item : selection) {
      final Set<String> seen = new HashSet<>();
      for (final String name : item.categories()) {
        if (seen.add(MemoryCategoryName.key(name))) {
          counts.merge(name, 1, Integer::sum);
        }
      }
    }
    return counts;
  }

  public record Row(String id, String title, Totals totals, Optional<BigDecimal> price,
                    List<ReportRun> runs) {
    static Row from(ReportItem item) {
      final TicketUsage usage = TicketUsage.summarize(item.runs());
      return new Row(item.id(), item.title(), Totals.from(List.of(item), usage),
          usage.partial() ? Optional.empty() : usage.usd().map(TokenCharges::total), item.runs());
    }
  }

  public record Totals(String elapsed, String active, TokenBreakdown usage, String tokens,
                       String cost) {
    static Totals from(List<ReportItem> items, TicketUsage usage) {
      final long elapsed = items.stream().mapToLong(ReportItem::elapsed).sum();
      final long active = items.stream().mapToLong(ReportItem::active).filter(ms -> ms >= 0).sum();
      final long unknown = items.stream().filter(item -> item.active() < 0).count();
      final String time = unknown == items.size() ? "N/A"
          : duration(active) + (unknown > 0 ? " partial" : "");
      final boolean missing = items.stream().anyMatch(item -> item.runs().isEmpty());
      final TokenBreakdown breakdown = TokenBreakdown.from(usage);
      final boolean partialTokens = usage.tokens().isPresent()
          && (missing || usage.reported() < usage.attempts());
      // TokenBreakdown already labels partially priced runs. Include items with no runs too.
      final boolean partialCost = missing && usage.usd().isPresent() && !usage.partial();
      return new Totals(duration(elapsed), time, breakdown,
          breakdown.totalTokens() + (partialTokens ? " partial" : ""),
          breakdown.totalCost() + (partialCost ? " partial" : ""));
    }
  }
}
