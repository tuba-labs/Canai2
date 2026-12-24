package org.tubalabs.canai.integration.ai.codex;

import com.fasterxml.jackson.databind.JsonNode;
import java.util.Optional;
import java.util.OptionalLong;
import java.util.function.Consumer;
import org.tubalabs.canai.integration.ai.TokenUsage;

/** Keep a fixed starting point. "last" counts just one model call, even on repeated updates. */
final class CodexTurnUsage {
  private TokenUsage baseline;
  private TokenUsage previous;
  private boolean uncertain;
  private boolean cacheReset;
  private Consumer<TokenUsage> observer = ignored -> {};

  CodexTurnUsage(boolean resumed) {
    this(resumed ? null : TokenUsage.ZERO);
  }

  CodexTurnUsage(TokenUsage baseline) {
    this.baseline = baseline;
  }

  void resume(JsonNode counters) {
    final Optional<TokenUsage> historical = CodexUsage.server(counters.path("total"));
    if (historical.isEmpty() || baseline != null && !historical.get().equals(baseline)) {
      uncertain = true;
    } else {
      baseline = historical.get();
    }
  }

  synchronized void observe(Consumer<TokenUsage> observer) {
    this.observer = observer;
    usage().ifPresent(observer);
  }

  void update(JsonNode counters) {
    update(CodexUsage.server(counters.path("total")), CodexUsage.server(counters.path("last")));
  }

  synchronized void update(Optional<TokenUsage> total, Optional<TokenUsage> last) {
    if (uncertain || total.isPresent() && total.get().equals(previous)) {
      return;
    }
    if (total.isEmpty()) {
      uncertain = true;
      return;
    }
    final TokenUsage current = total.orElseThrow();
    if (previous == null && current.equals(baseline) && last.isPresent()
        && (last.get().inputTokens() > 0 || last.get().outputTokens() > 0)) {
      // A replay of the last historical call has not advanced any counters.
      return;
    }
    if (baseline == null) {
      // Only the first scoped update can identify the start when resume telemetry is absent.
      baseline = last.filter(value -> value.inputTokens() > 0 || value.outputTokens() > 0)
          .flatMap(current::since).orElse(null);
    }
    if (baseline == null || !consistent(current, last)) {
      uncertain = true;
      return;
    }
    previous = current;
    usage().ifPresent(observer);
  }

  private boolean consistent(TokenUsage current, Optional<TokenUsage> last) {
    final TokenUsage earlier = previous == null ? baseline : previous;
    final Optional<TokenUsage> advance = difference(current, earlier);
    return advance.isPresent()
        && (last.isEmpty() || difference(advance.get(), last.get()).isPresent());
  }

  private Optional<TokenUsage> difference(TokenUsage total, TokenUsage part) {
    final Optional<TokenUsage> delta = total.since(part);
    // A cache regression can still be above the original baseline. Do not recover a split
    // from later totals after a contradiction. A merely omitted intermediate split is harmless.
    if (total.cachedInputTokens().isPresent() && part.cachedInputTokens().isPresent()
        && delta.isPresent() && delta.get().cachedInputTokens().isEmpty()) {
      cacheReset = true;
    }
    return delta;
  }

  Optional<TokenUsage> usage() {
    if (uncertain || previous == null) {
      return Optional.empty();
    }
    return previous.since(baseline).map(delta -> cacheReset
        ? new TokenUsage(delta.inputTokens(), OptionalLong.empty(), delta.outputTokens()) : delta);
  }

  // An exec completion may echo the session total or already be scoped to this turn.
  Optional<TokenUsage> reconcile(TokenUsage completion) {
    return usage().filter(delta -> matches(completion, previous) || matches(completion, delta));
  }

  private static boolean matches(TokenUsage reported, TokenUsage expected) {
    return reported.inputTokens() == expected.inputTokens()
        && reported.outputTokens() == expected.outputTokens()
        && (reported.cachedInputTokens().isEmpty() || expected.cachedInputTokens().isEmpty()
        || reported.cachedInputTokens().equals(expected.cachedInputTokens()));
  }
}
