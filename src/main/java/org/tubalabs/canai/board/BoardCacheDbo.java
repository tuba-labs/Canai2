package org.tubalabs.canai.board;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;

/** Only the Problems mode remains in the board's legacy cacheSeconds mapping. */
@JsonIgnoreProperties({"active", "archive", "dependencies", "hooks", "overview", "mcp", "stale"})
public record BoardCacheDbo(boolean manualProblems) {
}
