package org.tubalabs.canai.app.mcp;

import jakarta.annotation.PostConstruct;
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
import org.springframework.stereotype.Service;
import org.tubalabs.canai.app.board.data.BoardMcpAccess.Origin;

@Service
@Slf4j
@RequiredArgsConstructor(access = AccessLevel.PACKAGE)
public final class McpUsage {
  private final McpUsageStore store;
  private final Clock clock;
  private final Map<McpToolId, McpToolHistory> histories = new ConcurrentHashMap<>();
  private volatile Optional<Instant> started = Optional.empty();

  @Autowired
  McpUsage(McpUsageStore store) {
    this(store, Clock.systemUTC());
  }

  @PostConstruct
  synchronized void start() {
    if (started.isEmpty()) {
      try {
        started = Optional.of(store.start(clock.instant()));
      } catch (final IOException | RuntimeException e) {
        log.warn("Could not open MCP usage tracking.");
      }
    }
  }

  public Optional<Instant> trackingStarted() {
    return started;
  }

  public void record(String board, String name, Origin origin, Instant invocation,
      boolean success) {
    try {
      if (started.isEmpty()) {
        start();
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
