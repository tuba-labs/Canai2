package org.tubalabs.canai.http.mcp;

import io.modelcontextprotocol.spec.McpSchema.CallToolRequest;
import java.time.Instant;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import org.tubalabs.canai.app.board.registration.BoardBaseDbo;

public interface AgentBoardMBean {
  String NAME = "org.tubalabs.canai:type=AgentBoardV1";

  /** A read-only lookup identified a tool that requires a live implementation grant. */
  String IMPLEMENTATION = "IMPLEMENTATION";

  String tools(String request);

  /** Pure transformation. The agent alone delivers the returned reply to the process. */
  String interact(String request);

  String read(String request);

  /** An empty reply guarantees no operation started. Only that reply permits redispatch. */
  String execute(String request);

  /** Older agents send decoded testing arguments here until their one-time upgrade. */
  String integrate(String request);

  boolean report(String observation);

  record Discovery(BoardBaseDbo board, boolean implementation) {
  }

  record Request(BoardBaseDbo board, Optional<String> revision, String tool,
                 Map<String, Object> arguments, Map<String, Object> meta) {
    CallToolRequest call() {
      return new CallToolRequest(tool, arguments, meta);
    }
  }

  record Execution(Request request, UUID exchange) {
  }

  record Observation(String board, String tool, Instant at, boolean success) {
  }
}
