package org.tubalabs.canai.app.mcp;

import java.util.Optional;
import lombok.Builder;

/** A daily count and the lifetime totals at the time of the same atomic write. */
@Builder(toBuilder = true)
record McpUsageDayDbo(McpToolId tool, long day, long dailyCalls, long calls, long successes,
                      long managed, long first, long last, Optional<Long> lastSuccess) {
}
