package org.tubalabs.canai.integration.ai.codex;

import com.fasterxml.jackson.databind.JsonNode;
import java.util.Optional;
import org.tubalabs.canai.integration.ai.ContextUsage;

/** App Server reports the effective window. The latest call approximates retained history. */
final class CodexContext {
  private CodexContext() {
  }

  static Optional<ContextUsage> read(JsonNode counters) {
    final long tokens = count(counters.path("last").path("totalTokens"));
    final long capacity = count(counters.path("modelContextWindow"));
    if (tokens <= 0 || capacity < tokens) {
      return Optional.empty();
    }
    return Optional.of(new ContextUsage(tokens, capacity, true));
  }

  // Codex 0.177.1 sends the summary call's usage, then recomputes the retained history
  // with zero input and output. Only the latter describes the compacted context.
  static Optional<ContextUsage> recomputed(JsonNode counters) {
    final JsonNode last = counters.path("last");
    return count(last.path("inputTokens")) == 0 && count(last.path("outputTokens")) == 0
        ? read(counters) : Optional.empty();
  }

  private static long count(JsonNode node) {
    return node.isIntegralNumber() && node.canConvertToLong() ? node.longValue() : -1;
  }
}
