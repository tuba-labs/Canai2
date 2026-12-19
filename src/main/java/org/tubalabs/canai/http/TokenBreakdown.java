package org.tubalabs.canai.http;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.StringJoiner;
import org.tubalabs.canai.app.board.data.TicketUsage;
import org.tubalabs.canai.integration.ai.TokenCharges;
import org.tubalabs.canai.integration.ai.TokenUsage;

/** Shared presentation of recorded usage and current estimates on the board and ticket. */
public record TokenBreakdown(List<Row> rows, String totalTokens, String totalCost, String note) {
  public static TokenBreakdown from(TicketUsage usage) {
    if (usage.tokens().isEmpty()) {
      return new TokenBreakdown(List.of(), "Unavailable", "Unavailable",
          "Token usage and cost unavailable.");
    }
    final TokenUsage tokens = usage.tokens().orElseThrow();
    final Optional<TokenCharges> usd = usage.usd();
    final List<Row> rows = List.of(
        new Row("Uncached input", count(tokens.uncachedInputTokens()),
            cost(usd.map(TokenCharges::uncachedInput))),
        tokens.cachedInputTokens().isPresent()
            ? new Row("Cached input", count(tokens.cachedInputTokens().getAsLong()),
                cost(usd.map(TokenCharges::cachedInput)))
            : new Row("Cached input", usage.invalidCache() ? "Invalid" : "Not reported", "—"),
        new Row("Output", count(tokens.outputTokens()), cost(usd.map(TokenCharges::output))));
    final String total = usd.map(TokenCharges::total).map(TokenBreakdown::dollars)
        .orElse("Unavailable");
    return new TokenBreakdown(rows, count(tokens.inputTokens() + tokens.outputTokens()),
        usage.partial() ? total + " partial" : total, note(usage));
  }

  private static String note(TicketUsage usage) {
    final StringJoiner notes = new StringJoiner(" ");
    if (usage.reported() < usage.attempts()) {
      notes.add("Token usage reported for " + usage.reported() + " of " + usage.attempts()
          + " runs.");
    }
    if (usage.partial()) {
      notes.add("Partial estimate covers " + usage.priced() + " of " + usage.attempts()
          + " runs.");
    }
    if (usage.invalidCache()) {
      notes.add("Cache counts exceeding input are ignored. Those runs are excluded from cost.");
    } else if (usage.priced() < usage.reported()) {
      notes.add(usage.priced() == 0 ? "Model pricing unavailable."
          : "Model pricing unavailable for some runs.");
    }
    if (usage.assumedUncached()) {
      notes.add("When cache counts are missing, all input is priced as uncached.");
    }
    return notes.toString();
  }

  private static String count(long tokens) {
    return String.format(Locale.ENGLISH, "%,d", tokens);
  }

  private static String cost(Optional<BigDecimal> amount) {
    if (amount.isEmpty()) {
      return "Unavailable";
    }
    final BigDecimal value = amount.orElseThrow();
    return value.signum() > 0 && value.compareTo(BigDecimal.ONE.movePointLeft(2)) < 0
        ? "$" + value.stripTrailingZeros().toPlainString() : dollars(value);
  }

  private static String dollars(BigDecimal amount) {
    return "$" + amount.setScale(2, RoundingMode.HALF_UP).toPlainString();
  }

  public record Row(String label, String tokens, String cost) {
  }
}
