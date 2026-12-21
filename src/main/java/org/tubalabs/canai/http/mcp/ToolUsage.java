package org.tubalabs.canai.http.mcp;

import java.time.Instant;
import org.tubalabs.canai.app.board.data.BoardMcpAccess.Origin;

@FunctionalInterface
interface ToolUsage {
  void record(String board, String name, Origin origin, Instant invocation, boolean success);
}
