package org.tubalabs.canai.http.dashboard;

import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.time.temporal.ChronoUnit;
import java.util.Map;
import org.springframework.http.HttpStatus;
import org.springframework.web.server.ResponseStatusException;

record DashboardPeriod(long from, long to, long at) {
  static DashboardPeriod parse(Map<String, String> params) {
    final Instant now = Instant.now();
    final long end = now.toEpochMilli() + 1;
    final String range = params.getOrDefault("range", "7d");
    final long to = "custom".equals(range) ? Math.min(end, number(params, "to")) : end;
    final long from = switch (range) {
      case "custom" -> number(params, "from");
      case "15m" -> end - Duration.ofMinutes(15).toMillis();
      case "current" -> now.truncatedTo(ChronoUnit.HOURS).toEpochMilli();
      case "1h" -> end - Duration.ofHours(1).toMillis();
      case "6h" -> end - Duration.ofHours(6).toMillis();
      case "24h" -> end - Duration.ofDays(1).toMillis();
      case "7d" -> end - Duration.ofDays(7).toMillis();
      case "30d" -> end - Duration.ofDays(30).toMillis();
      case "90d" -> end - Duration.ofDays(90).toMillis();
      case "1y" -> now.atZone(ZoneOffset.UTC).minusYears(1).toInstant().toEpochMilli() + 1;
      default -> throw invalid();
    };
    if (from < 0 || from >= to || to - from > Duration.ofDays(366).toMillis()) {
      throw invalid();
    }
    return new DashboardPeriod(from, to, now.toEpochMilli());
  }

  static long number(Map<String, String> params, String key) {
    try {
      return Long.parseLong(params.get(key));
    } catch (final NumberFormatException invalid) {
      throw invalid();
    }
  }

  static ResponseStatusException invalid() {
    return new ResponseStatusException(HttpStatus.BAD_REQUEST, "Invalid dashboard range");
  }
}
