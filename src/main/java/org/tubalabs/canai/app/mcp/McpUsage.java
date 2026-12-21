package org.tubalabs.canai.app.mcp;

import java.io.IOException;
import java.time.Clock;
import java.time.Instant;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;
import lombok.AccessLevel;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.event.EventListener;
import org.springframework.stereotype.Service;
import org.tubalabs.canai.app.board.data.BoardMcpAccess.Origin;
import org.tubalabs.canai.app.restart.OwnershipAcquired;
import org.tubalabs.canai.app.usage.UsageHistory;

@Service
@Slf4j
@RequiredArgsConstructor(access = AccessLevel.PACKAGE)
public final class McpUsage {
  private final McpUsageStore store;
  private final Clock clock;
  private final Optional<UsageHistory> history;
  private final Map<McpToolId, McpToolHistory> histories = new ConcurrentHashMap<>();
  private volatile Optional<Instant> started = Optional.empty();
  private boolean retryStart;

  McpUsage(McpUsageStore store, Clock clock) {
    this(store, clock, Optional.empty());
  }

  @Autowired
  McpUsage(McpUsageStore store, UsageHistory history) {
    this(store, Clock.systemUTC(), Optional.of(history));
  }

  @EventListener(OwnershipAcquired.class)
  synchronized void start() {
    // A previous owner may have updated the totals while this instance was parked.
    histories.clear();
    try {
      started = Optional.of(store.start(clock.instant()));
      retryStart = false;
    } catch (final IOException | RuntimeException e) {
      started = Optional.empty();
      retryStart = true;
      log.warn("Could not open MCP usage tracking.");
    }
  }

  private synchronized void retryFailedStart() {
    if (retryStart) {
      start();
    }
  }

  public Optional<Instant> trackingStarted() {
    return started;
  }

  public void record(String board, String name, Origin origin, Instant invocation,
      boolean success) {
    try {
      if (origin == Origin.INDEPENDENT) {
        history.ifPresent(data -> data.independent(board, name, invocation, success));
      }
      if (started.isEmpty()) {
        retryFailedStart();
      }
      if (started.isPresent()) {
        history(board, name).record(invocation, origin, success);
      }
    } catch (final IOException | RuntimeException e) {
      log.warn("Could not save MCP usage for board {} and tool {}.", board, name);
    }
  }

  public Optional<McpToolUsage> read(String board, String name) {
    if (started.isEmpty()) {
      return Optional.empty();
    }
    try {
      return Optional.of(history(board, name).snapshot(clock.instant()));
    } catch (final IOException | RuntimeException e) {
      log.warn("Could not read MCP usage for board {} and tool {}.", board, name);
      return Optional.empty();
    }
  }

  private McpToolHistory history(String board, String name) {
    return histories.computeIfAbsent(new McpToolId(board, name),
        key -> new McpToolHistory(key, store));
  }
}
