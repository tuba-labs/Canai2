package org.tubalabs.canai.app.mcp;

import java.io.IOException;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.HashMap;
import java.util.Map;
import java.util.Optional;
import lombok.RequiredArgsConstructor;
import org.tubalabs.canai.app.board.data.BoardMcpAccess.Origin;

/** Serialize only the short aggregate update, never execution of a tool or a lease wait. */
@RequiredArgsConstructor
final class McpToolHistory {
  private final McpToolId tool;
  private final McpUsageStore store;
  private final Map<Long, Long> days = new HashMap<>();
  private McpUsageDayDbo latest;

  synchronized void record(Instant invocation, Origin origin, boolean success) throws IOException {
    load();
    final long time = invocation.toEpochMilli();
    final long day = utcDay(invocation);
    final McpUsageDayDbo totals = latest == null
        ? McpUsageDayDbo.builder().tool(tool).first(time).last(time).lastSuccess(Optional.empty())
            .build()
        : latest;
    final long lastDay = utcDay(Instant.ofEpochMilli(Math.max(time, totals.last())));
    // A long call can finish after another call has already advanced the window.
    final boolean expired = day <= lastDay - McpUsageStore.DAYS;
    final long bucket = expired ? lastDay : day;
    final long count = days.getOrDefault(bucket, 0L) + (expired ? 0 : 1);
    final McpUsageDayDbo next = totals.toBuilder()
        .day(bucket).dailyCalls(count).calls(totals.calls() + 1)
        .successes(totals.successes() + (success ? 1 : 0))
        .managed(totals.managed() + (origin == Origin.MANAGED ? 1 : 0))
        .first(Math.min(time, totals.first())).last(Math.max(time, totals.last()))
        .lastSuccess(success ? Optional.of(Math.max(time, totals.lastSuccess().orElse(time)))
            : totals.lastSuccess()).build();
    store.save(next);
    latest = next;
    days.put(bucket, count);
    days.keySet().removeIf(date -> date <= lastDay - McpUsageStore.DAYS);
  }

  synchronized McpToolUsage snapshot(Instant now) throws IOException {
    load();
    if (latest == null) {
      return McpToolUsage.unused();
    }
    final long today = utcDay(now);
    return new McpToolUsage(latest.calls(), latest.successes(), latest.calls() - latest.successes(),
        latest.managed(), latest.calls() - latest.managed(), recent(today, 7),
        recent(today, McpUsageStore.DAYS), Optional.of(Instant.ofEpochMilli(latest.first())),
        Optional.of(Instant.ofEpochMilli(latest.last())),
        latest.lastSuccess().map(Instant::ofEpochMilli));
  }

  private void load() throws IOException {
    if (latest == null) {
      // The largest lifetime count identifies the last write, even for out-of-order completions.
      for (final McpUsageDayDbo day : store.load(tool)) {
        days.put(day.day(), day.dailyCalls());
        if (latest == null || day.calls() > latest.calls()) {
          latest = day;
        }
      }
    }
  }

  private long recent(long today, int period) {
    return days.entrySet().stream()
        .filter(day -> day.getKey() > today - period && day.getKey() <= today)
        .mapToLong(Map.Entry::getValue).sum();
  }

  private static long utcDay(Instant time) {
    return time.atZone(ZoneOffset.UTC).toLocalDate().toEpochDay();
  }
}
