package org.tubalabs.canai.http;

import java.text.NumberFormat;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Locale;
import java.util.StringJoiner;
import java.util.stream.Collectors;
import org.tubalabs.canai.integration.ai.quota.HarnessQuota;
import org.tubalabs.canai.integration.ai.quota.QuotaAccount;

record QuotaDisplay(String label, String tooltip) {
  static QuotaDisplay forHeader(String harness, List<HarnessQuota> balances, Instant now) {
    final List<HarnessQuota.Percent> percentages = balances.stream()
        .filter(HarnessQuota.Percent.class::isInstance).map(HarnessQuota.Percent.class::cast)
        .toList();
    if (percentages.isEmpty()) {
      return new QuotaDisplay(summary(balances), harness);
    }
    final HarnessQuota.Percent selected = percentages.stream()
        .filter(quota -> quota.window().equals("7d")).findFirst().orElse(percentages.getFirst());
    final QuotaAccount account = selected.account();
    final StringJoiner tooltip = new StringJoiner("\n");
    tooltip.add(account.subscription().orElse(harness));
    account.username().ifPresent(tooltip::add);
    tooltip.add(detail(selected, now));
    for (final HarnessQuota balance : balances) {
      if (balance != selected) {
        tooltip.add(detail(balance, now));
      }
    }
    return new QuotaDisplay(amount(selected), tooltip.toString());
  }

  static String summary(List<HarnessQuota> balances) {
    return balances.isEmpty() ? "Quota unavailable"
        : balances.stream().map(QuotaDisplay::label).collect(Collectors.joining(" · "));
  }

  private static String detail(HarnessQuota quota, Instant now) {
    final String label = label(quota);
    if (quota instanceof HarnessQuota.Percent percent) {
      return percent.resetsAt().filter(reset -> reset.isAfter(now))
          .map(reset -> label + " · Resets in " + countdown(Duration.between(now, reset)))
          .orElse(label);
    }
    return label;
  }

  private static String countdown(Duration remaining) {
    if (remaining.toDays() > 0) {
      return remaining.toDays() + "d " + remaining.toHoursPart() + "h";
    }
    if (remaining.toHours() > 0) {
      return remaining.toHours() + "h " + remaining.toMinutesPart() + "m";
    }
    return remaining.toMinutes() > 0 ? remaining.toMinutes() + "m" : "<1m";
  }

  private static String label(HarnessQuota quota) {
    return quota.window().isEmpty() ? amount(quota) : quota.window() + " " + amount(quota);
  }

  private static String amount(HarnessQuota quota) {
    return switch (quota) {
      case HarnessQuota.Percent percent -> percent.remaining().stripTrailingZeros().toPlainString()
          + "% left";
      case HarnessQuota.Tokens tokens -> NumberFormat.getIntegerInstance(Locale.ENGLISH)
          .format(tokens.remaining()) + (tokens.remaining() == 1 ? " token left" : " tokens left");
    };
  }
}
