package org.tubalabs.canai.app.usage;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.OptionalLong;
import org.tubalabs.canai.integration.ai.RunUsage;
import org.tubalabs.canai.integration.ai.RunUsage.Sample;
import org.tubalabs.canai.integration.ai.TokenUsage;

/** Reconcile timestamped deltas with the harness's total for this execution. */
record AttemptUsage(RunUsage measured, boolean incremental) {
  static AttemptUsage finish(RunUsage live, long end, Optional<TokenUsage> completion) {
    if (completion.isEmpty()) {
      return new AttemptUsage(live, !live.samples().isEmpty());
    }
    final List<Sample> samples = new ArrayList<>(live.samples());
    Optional<TokenUsage> remaining = completion;
    for (final Sample sample : samples) {
      remaining = remaining.flatMap(total -> total.since(sample.tokens()));
    }
    final TokenUsage total = completion.orElseThrow();
    if (remaining.isEmpty()) {
      // Contradictory input or output totals cannot establish a run measurement.
      samples.clear();
    } else if (total.cachedInputTokens().isEmpty()) {
      // Preserve the timing, but price the same unknown split as the saved execution.
      samples.replaceAll(sample -> new Sample(sample.at(), withoutCache(sample.tokens())));
    } else if (remaining.get().cachedInputTokens().isEmpty()) {
      // A late split cannot be allocated reliably among the earlier timestamps.
      remaining = Optional.of(reconcileCache(total, samples));
      samples.clear();
    }
    final boolean incremental = !samples.isEmpty();
    remaining.filter(delta -> !incremental || delta.inputTokens() > 0 || delta.outputTokens() > 0)
        .ifPresent(delta -> samples.add(new Sample(end, delta)));
    final RunUsage usage = new RunUsage(List.copyOf(samples), live.tools(), live.internal(),
        live.skills(), live.toolFailures());
    return new AttemptUsage(usage, incremental);
  }

  private static TokenUsage reconcileCache(TokenUsage total, List<Sample> samples) {
    long cached = total.cachedInputTokens().orElseThrow();
    long uncached = total.uncachedInputTokens();
    for (final Sample sample : samples) {
      final TokenUsage tokens = sample.tokens();
      if (tokens.cachedInputTokens().isPresent()) {
        cached -= tokens.cachedInputTokens().getAsLong();
        uncached -= tokens.uncachedInputTokens();
      }
    }
    return cached >= 0 && uncached >= 0 ? total : withoutCache(total);
  }

  private static TokenUsage withoutCache(TokenUsage tokens) {
    return new TokenUsage(tokens.inputTokens(), OptionalLong.empty(), tokens.outputTokens());
  }
}
