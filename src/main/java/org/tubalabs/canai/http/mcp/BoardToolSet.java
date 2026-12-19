package org.tubalabs.canai.http.mcp;

import io.modelcontextprotocol.server.McpServer.StatelessSyncSpecification;
import org.tubalabs.canai.app.board.registration.BoardBaseDbo;

interface BoardToolSet {
  void register(StatelessSyncSpecification server, BoardBaseDbo board);
}
