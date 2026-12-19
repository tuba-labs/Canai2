package org.tubalabs.canai.integration.ai;

import java.util.Optional;
import java.util.OptionalLong;
import lombok.NonNull;

public record TokenUsage(
    long inputTokens,
    @NonNull OptionalLong cachedInputTokens,
    long outputTokens) {
  public static final TokenUsage ZERO = new TokenUsage(0, OptionalLong.of(0), 0);

  public Optional<TokenUsage> since(TokenUsage earlier) {
    final long input = inputTokens - earlier.inputTokens;
    final long output = outputTokens - earlier.outputTokens;
    if (input < 0 || output < 0) {
      return Optional.empty();
    }
    final long cached = cachedInputTokens.isPresent() && earlier.cachedInputTokens.isPresent()
        ? cachedInputTokens.getAsLong() - earlier.cachedInputTokens.getAsLong() : -1;
    return Optional.of(new TokenUsage(input,
        cached >= 0 && cached <= input ? OptionalLong.of(cached) : OptionalLong.empty(), output));
  }

  public long uncachedInputTokens() {
    return inputTokens - cachedInputTokens.orElse(0);
  }
}
