package org.tubalabs.canai.integration.ai.codex;

import com.fasterxml.jackson.databind.JsonNode;
import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import org.tubalabs.canai.integration.ai.quota.HarnessQuota;

final class CodexRateLimits {
  private static final BigDecimal HUNDRED = BigDecimal.valueOf(100);

  private CodexRateLimits() {
  }

  static List<HarnessQuota> remaining(JsonNode result) {
    final JsonNode codex = result.at("/rateLimitsByLimitId/codex");
    final JsonNode limits = codex.isObject() ? codex : result.path("rateLimits");
    final List<HarnessQuota> balances = new ArrayList<>();
    for (final String period : List.of("primary", "secondary")) {
      final JsonNode window = limits.path(period);
      percent(window.path("usedPercent")).ifPresent(used -> balances.add(new HarnessQuota.Percent(
          duration(window.path("windowDurationMins"), period), HUNDRED.subtract(used))));
    }
    percent(limits.at("/individualLimit/remainingPercent")).ifPresent(remaining ->
        balances.add(new HarnessQuota.Percent("Individual", remaining)));
    return List.copyOf(balances);
  }

  private static Optional<BigDecimal> percent(JsonNode value) {
    if (!value.isNumber()) {
      return Optional.empty();
    }
    final BigDecimal percent = value.decimalValue();
    return percent.signum() >= 0 && percent.compareTo(HUNDRED) <= 0
        ? Optional.of(percent) : Optional.empty();
  }

  private static String duration(JsonNode value, String fallback) {
    if (!value.isIntegralNumber() || !value.canConvertToLong() || value.longValue() <= 0) {
      return fallback;
    }
    final long minutes = value.longValue();
    if (minutes % 1440 == 0) {
      return minutes / 1440 + "d";
    }
    return minutes % 60 == 0 ? minutes / 60 + "h" : minutes + "m";
  }
}
