package org.tubalabs.canai.integration.ai;

import java.net.URI;
import java.util.Set;

/** Public board address only. Credentials and revision scope belong to individual sessions. */
public record McpEndpoint(URI origin, String boardId) {
  public static final String TOKEN_ENV = "CANAI_MCP_TOKEN";

  public McpEndpoint {
    final boolean local = "http".equals(origin.getScheme())
        && origin.getHost() != null
        && Set.of("127.0.0.1", "localhost", "[::1]").contains(origin.getHost());
    if (!boardId.matches("[A-Za-z0-9][A-Za-z0-9_-]{0,63}")
        || !local && !"https".equals(origin.getScheme())
        || origin.getHost() == null || origin.getRawUserInfo() != null
        || origin.getRawQuery() != null || origin.getRawFragment() != null
        || !Set.of("", "/").contains(origin.getRawPath())
        || origin.getPort() == 0 || origin.getPort() > 65535
        || origin.getRawAuthority().endsWith(":") || origin.getHost().contains("%")) {
      throw new IllegalArgumentException("Expected a stable loopback or HTTPS board origin.");
    }
  }

  public String url() {
    return origin.resolve("/mcp/boards/" + boardId).toASCIIString();
  }
}
