package org.tubalabs.canai.integration.ai.codex;

import com.fasterxml.jackson.databind.JsonNode;
import java.util.Optional;
import java.util.OptionalLong;
import java.util.function.Consumer;
import org.tubalabs.canai.integration.ai.TokenUsage;

/** Totals include earlier turns. "last" counts only the latest model call within a turn. */
final class CodexTurnUsage {
  private TokenUsage baseline;
  private TokenUsage usage;
  private Consumer<TokenUsage> observer = ignored -> {};

  CodexTurnUsage(boolean resumed) {
    if (!resumed) {
      baseline = TokenUsage.ZERO;
    }
  }

  void resume(JsonNode counters) {
    baseline = read(counters.path("total")).orElse(null);
  }

  synchronized void observe(Consumer<TokenUsage> observer) {
    this.observer = observer;
    usage().ifPresent(observer);
  }

  synchronized void update(JsonNode counters) {
    final Optional<TokenUsage> total = read(counters.path("total"));
    if (total.isEmpty()) {
      return;
    }
    if (baseline == null) {
      // Some servers omit the historical usage notification on resume.
      baseline = read(counters.path("last")).flatMap(total.get()::since).orElse(null);
    }
    if (baseline != null) {
      total.get().since(baseline).ifPresent(value -> {
        usage = value;
        observer.accept(value);
      });
    }
  }

  Optional<TokenUsage> usage() {
    return Optional.ofNullable(usage);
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
