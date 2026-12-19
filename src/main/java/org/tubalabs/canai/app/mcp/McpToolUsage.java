package org.tubalabs.canai.app.mcp;

import java.time.Instant;
import java.util.Optional;

public record McpToolUsage(long calls, long successes, long failures, long managed,
                           long independent, long lastSevenDays, long lastThirtyDays,
                           Optional<Instant> firstInvocation, Optional<Instant> lastInvocation,
                           Optional<Instant> lastSuccess) {
  public static McpToolUsage unused() {
    return new McpToolUsage(0, 0, 0, 0, 0, 0, 0, Optional.empty(), Optional.empty(),
        Optional.empty());
  }
}
