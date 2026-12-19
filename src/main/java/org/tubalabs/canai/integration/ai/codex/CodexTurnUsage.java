package org.tubalabs.canai.integration.ai.codex;

import com.fasterxml.jackson.databind.JsonNode;
import java.util.Optional;
import java.util.OptionalLong;
import org.tubalabs.canai.integration.ai.TokenUsage;

/** Totals include earlier turns. "last" counts only the latest model call within a turn. */
final class CodexTurnUsage {
  private TokenUsage baseline;
  private TokenUsage usage;

  CodexTurnUsage(boolean resumed) {
    if (!resumed) {
      baseline = new TokenUsage(0, OptionalLong.of(0), 0);
    }
  }

  void resume(JsonNode counters) {
    baseline = read(counters.path("total")).orElse(null);
  }

  void update(JsonNode counters) {
    final Optional<TokenUsage> total = read(counters.path("total"));
    if (total.isEmpty()) {
      return;
    }
    if (baseline == null) {
      // Some servers omit the historical usage notification on resume.
      baseline = read(counters.path("last")).flatMap(last -> difference(total.get(), last))
          .orElse(null);
    }
    if (baseline != null) {
      difference(total.get(), baseline).ifPresent(value -> usage = value);
    }
  }

  Optional<TokenUsage> usage() {
    return Optional.ofNullable(usage);
  }

  private static Optional<TokenUsage> difference(TokenUsage end, TokenUsage start) {
    final long input = end.inputTokens() - start.inputTokens();
    final long output = end.outputTokens() - start.outputTokens();
    final long cached = end.cachedInputTokens().isPresent() && start.cachedInputTokens().isPresent()
        ? end.cachedInputTokens().getAsLong() - start.cachedInputTokens().getAsLong() : -1;
    return counts(input, output, cached);
  }

  private static Optional<TokenUsage> read(JsonNode node) {
    return counts(count(node.path("inputTokens")), count(node.path("outputTokens")),
        count(node.path("cachedInputTokens")));
  }

  private static long count(JsonNode node) {
    return node.isIntegralNumber() && node.canConvertToLong() ? node.longValue() : -1;
  }

  private static Optional<TokenUsage> counts(long input, long output, long cached) {
    if (input < 0 || output < 0) {
      return Optional.empty();
    }
    return Optional.of(new TokenUsage(input,
        cached >= 0 && cached <= input ? OptionalLong.of(cached) : OptionalLong.empty(), output));
  }
}
