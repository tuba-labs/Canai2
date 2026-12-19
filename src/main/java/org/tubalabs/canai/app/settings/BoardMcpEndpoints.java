package org.tubalabs.canai.app.settings;

import java.net.URI;
import lombok.RequiredArgsConstructor;
import org.springframework.core.env.Environment;
import org.springframework.stereotype.Component;
import org.tubalabs.canai.app.board.registration.BoardBaseDbo;
import org.tubalabs.canai.integration.McpConfigException;
import org.tubalabs.canai.integration.ai.McpEndpoint;

/** Address of the board listener, independent of any issued token or managed invocation. */
@Component
@RequiredArgsConstructor
public class BoardMcpEndpoints {
  private final Environment environment;

  public McpEndpoint forBoard(BoardBaseDbo board) {
    try {
      final String origin = environment.getProperty("canai.mcp.public-origin", "");
      if (!origin.isBlank()) {
        return new McpEndpoint(URI.create(origin), board.id());
      }
      final int configured = environment.getProperty("server.port", Integer.class, 8080);
      final int listener = environment.getProperty("local.server.port", Integer.class, configured);
      if (configured <= 0 || listener != configured) {
        throw new IllegalArgumentException("The listener port is transient.");
      }
      return new McpEndpoint(URI.create("http://127.0.0.1:" + listener), board.id());
    } catch (final IllegalArgumentException e) {
      throw new McpConfigException("Configure a fixed Canai port or a trusted HTTPS origin.", e);
    }
  }
}
