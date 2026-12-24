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
  private TokenUsage lastWithCache;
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
      return;
    }
    baseline = historical.get();
    uncertain |= !includesLast(baseline, CodexUsage.server(counters.path("last")));
  }

  synchronized void observe(Consumer<TokenUsage> observer) {
    this.observer = observer;
    usage().ifPresent(observer);
  }

  void update(JsonNode counters) {
    update(CodexUsage.server(counters.path("total")), CodexUsage.server(counters.path("last")));
  }

  synchronized void update(Optional<TokenUsage> total, Optional<TokenUsage> last) {
    if (uncertain) {
      return;
    }
    if (total.isEmpty()) {
      uncertain = true;
      return;
    }
    final TokenUsage current = total.orElseThrow();
    if (previous != null && matches(current, previous)
        && (previous.cachedInputTokens().isPresent() || current.cachedInputTokens().isEmpty())) {
      return;
    }
    if (previous == null && baseline != null && matches(current, baseline) && last.isPresent()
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
    final Optional<TokenUsage> advance = current.since(earlier);
    if (current.cachedInputTokens().isPresent()) {
      cacheReset |= contradictsCache(current, lastWithCache == null ? baseline : lastWithCache);
      lastWithCache = current;
    }
    if (advance.isEmpty()) {
      return false;
    }
    final TokenUsage delta = advance.get();
    // A repeated report can fill in a split without a second model call.
    if (delta.inputTokens() == 0 && delta.outputTokens() == 0) {
      return true;
    }
    return includesLast(delta, last);
  }

  private boolean includesLast(TokenUsage total, Optional<TokenUsage> last) {
    if (last.isEmpty()) {
      return true;
    }
    cacheReset |= contradictsCache(total, last.get());
    return total.since(last.get()).isPresent();
  }

  // An omitted split is harmless. Compare against the last known count across any gaps.
  private static boolean contradictsCache(TokenUsage total, TokenUsage part) {
    return total.cachedInputTokens().isPresent() && part.cachedInputTokens().isPresent()
        && total.since(part).filter(delta -> delta.cachedInputTokens().isEmpty()).isPresent();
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
    final Optional<TokenUsage> measured = usage();
    if (measured.isEmpty()) {
      return measured;
    }
    final boolean cumulative = sameCounts(completion, previous);
    if (!cumulative && !sameCounts(completion, measured.get())) {
      return Optional.empty();
    }
    if (!matches(completion, cumulative ? previous : measured.get())) {
      final TokenUsage delta = measured.get();
      return Optional.of(new TokenUsage(delta.inputTokens(), OptionalLong.empty(),
          delta.outputTokens()));
    }
    if (cacheReset || measured.get().cachedInputTokens().isPresent()
        || completion.cachedInputTokens().isEmpty()) {
      return measured;
    }
    if (lastWithCache != null) {
      final TokenUsage earlier = cumulative ? lastWithCache
          : lastWithCache.since(baseline).orElseThrow();
      if (contradictsCache(completion, earlier)) {
        return measured;
      }
    }
    return cumulative ? completion.since(baseline) : Optional.of(completion);
  }

  private static boolean matches(TokenUsage reported, TokenUsage expected) {
    return sameCounts(reported, expected)
        && (reported.cachedInputTokens().isEmpty() || expected.cachedInputTokens().isEmpty()
        || reported.cachedInputTokens().equals(expected.cachedInputTokens()));
  }

  private static boolean sameCounts(TokenUsage reported, TokenUsage expected) {
    return reported.inputTokens() == expected.inputTokens()
        && reported.outputTokens() == expected.outputTokens();
  }
}
