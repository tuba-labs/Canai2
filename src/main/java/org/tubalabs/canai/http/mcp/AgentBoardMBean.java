package org.tubalabs.canai.http.mcp;

import java.time.Instant;
import java.util.Map;
import java.util.Optional;
import org.tubalabs.canai.app.board.registration.BoardBaseDbo;

public interface AgentBoardMBean {
  String NAME = "org.tubalabs.canai:type=AgentBoardV1";

  String read(String request);

  /** An empty reply guarantees no Git operation started. Only that reply permits redispatch. */
  String integrate(String request);

  boolean report(String observation);

  record Request(BoardBaseDbo board, Optional<String> revision, String tool,
                 Map<String, Object> arguments) {
  }

  record Observation(String board, String tool, Instant at, boolean success) {
  }
}
