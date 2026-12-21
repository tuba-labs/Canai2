package org.tubalabs.canai.http.ticket.statistics;

import static java.util.stream.Collectors.joining;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.function.Predicate;
import org.tubalabs.canai.app.board.data.TicketUsage;
import org.tubalabs.canai.board.ticket.prompts.TicketPromptExchange.Response;
import org.tubalabs.canai.http.TicketCost;
import org.tubalabs.canai.http.TokenBreakdown;
import org.tubalabs.canai.integration.ai.TokenCharges;
import org.tubalabs.canai.integration.ai.TokenUsage;

/** Never apportion a turn counter to activities. Its updates have no activity boundaries. */
record UsageCells(List<Cell> cells) {
  static UsageCells from(List<StatisticsRun> runs) {
    if (runs.isEmpty()) {
      final Cell none = new Cell("—", "No separate usage for this activity.");
      return new UsageCells(List.of(none, none, none, none));
    }
    final TicketUsage usage = TicketUsage.summarize(runs.stream()
        .map(StatisticsRun::estimate).toList());
    final TokenBreakdown breakdown = TokenBreakdown.from(usage);
    final List<StatisticsRun> missing = missing(runs, run -> tokens(run).isEmpty());
    final List<StatisticsRun> cache = missing(runs, run -> tokens(run)
        .filter(value -> value.cachedInputTokens().isPresent() && value.uncachedInputTokens() >= 0)
        .isEmpty());
    final List<StatisticsRun> prices = missing(runs, run -> run.estimate().usd().isEmpty());
    final TokenUsage counts = usage.tokens().orElse(TokenUsage.ZERO);
    final String note = breakdown.note();
    final String cost = usage.usd().map(TokenCharges::total).map(TicketCost::total).orElse("");
    final String details = usage.tokens().isEmpty() ? "" : tokenCount(breakdown.totalTokens())
        + breakdown.rows().stream().map(row -> row.label() + " " + row.cost())
            .collect(joining(", ")) + ". ";
    return new UsageCells(List.of(
        count(counts.uncachedInputTokens(), missing, runs.size(), note),
        count(counts.cachedInputTokens().orElse(0), cache, runs.size(), note),
        count(counts.outputTokens(), missing, runs.size(), note),
        cell(cost, prices, runs.size(), details + note)));
  }

  private static Optional<TokenUsage> tokens(StatisticsRun run) {
    return run.estimate().exchange().response().flatMap(Response::tokenUse);
  }

  private static List<StatisticsRun> missing(List<StatisticsRun> runs,
      Predicate<StatisticsRun> missing) {
    return runs.stream().filter(missing).toList();
  }

  private static Cell count(long value, List<StatisticsRun> missing, int size, String note) {
    final String exact = String.format(Locale.ENGLISH, "%,d", value);
    final int scale = value >= 1000000 ? 6 : 3;
    final String text = value < 10000 ? exact : BigDecimal.valueOf(value, scale)
        .setScale(1, RoundingMode.HALF_UP).stripTrailingZeros().toPlainString()
        + (scale == 6 ? "M" : "k");
    return cell(text, missing, size, (missing.size() == size ? "" : tokenCount(exact)) + note);
  }

  private static String tokenCount(String exact) {
    return exact + ("1".equals(exact) ? " token. " : " tokens. ");
  }

  private static Cell cell(String value, List<StatisticsRun> missing, int size, String note) {
    if (missing.isEmpty()) {
      return new Cell(value, note.strip());
    }
    final String names = missing.stream().map(StatisticsRun::name).collect(joining(", "));
    if (missing.size() == size) {
      return missing.stream().allMatch(StatisticsRun::pending)
          ? new Cell("…", "Pending for " + names)
          : new Cell("N/A", "Unavailable for " + names + ". " + note);
    }
    return new Cell(value + "+", "Partial total. Missing " + names + ". " + note);
  }

  public Cell cost() {
    return cells.getLast();
  }

  record Cell(String text, String title) {
  }
}
