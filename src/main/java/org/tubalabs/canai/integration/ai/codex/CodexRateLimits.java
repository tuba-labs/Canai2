package org.tubalabs.canai.integration.ai.codex;

import com.fasterxml.jackson.databind.JsonNode;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import org.tubalabs.canai.integration.ai.quota.HarnessQuota;
import org.tubalabs.canai.integration.ai.quota.QuotaAccount;

final class CodexRateLimits {
  private static final BigDecimal HUNDRED = BigDecimal.valueOf(100);

  private CodexRateLimits() {
  }

  static List<HarnessQuota> remaining(JsonNode result, JsonNode account) {
    final JsonNode codex = result.at("/rateLimitsByLimitId/codex");
    final JsonNode limits = codex.isObject() ? codex : result.path("rateLimits");
    final QuotaAccount details = CodexAccount.details(account, limits, result.path("rateLimits"));
    final List<HarnessQuota> balances = new ArrayList<>();
    for (final String period : List.of("primary", "secondary")) {
      final JsonNode window = limits.path(period);
      percent(window.path("usedPercent")).ifPresent(used -> balances.add(new HarnessQuota.Percent(
          duration(window.path("windowDurationMins"), period), HUNDRED.subtract(used),
          reset(window), details)));
    }
    final JsonNode individual = limits.path("individualLimit");
    if (!"unlimited".equals(individual.path("limit").textValue())) {
      percent(individual.path("remainingPercent")).ifPresent(remaining -> balances.add(
          new HarnessQuota.Percent("Individual", remaining, reset(individual), details)));
    }
    return List.copyOf(balances);
  }

  private static Optional<Instant> reset(JsonNode window) {
    final JsonNode value = window.path("resetsAt");
    if (!value.isIntegralNumber() || !value.canConvertToLong()) {
      return Optional.empty();
    }
    final long seconds = value.longValue();
    return seconds > 0 && seconds <= Instant.MAX.getEpochSecond()
        ? Optional.of(Instant.ofEpochSecond(seconds)) : Optional.empty();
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
