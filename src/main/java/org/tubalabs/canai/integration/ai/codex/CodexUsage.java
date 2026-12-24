package org.tubalabs.canai.integration.ai.codex;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.nio.file.Path;
import java.util.Optional;
import java.util.OptionalLong;
import java.util.UUID;
import org.tubalabs.canai.integration.ai.HarnessThread;
import org.tubalabs.canai.integration.ai.TokenUsage;

/** One exec invocation. Capture inherited counters before the CLI can append to the session. */
final class CodexUsage {
  private final Optional<HarnessThread> inherited;
  private final Optional<CodexRollout> baseline;
  private Optional<TokenUsage> completion = Optional.empty();
  private boolean completed;
  private boolean ambiguous;

  CodexUsage() {
    inherited = Optional.empty();
    baseline = Optional.empty();
  }

  CodexUsage(Optional<HarnessThread> inherited, Path home, ObjectMapper json) {
    this.inherited = inherited;
    baseline = inherited.flatMap(thread -> CodexRollout.snapshot(home, json, thread.id()));
  }

  void complete(JsonNode usage) {
    final Optional<TokenUsage> value = read(usage);
    if (completed && !value.equals(completion)) {
      ambiguous = true;
    }
    completed = true;
    completion = value;
  }

  Optional<TokenUsage> result(Optional<UUID> thread) {
    if (ambiguous) {
      return Optional.empty();
    }
    if (completion.isEmpty() || inherited.isEmpty()) {
      return completion;
    }
    final HarnessThread saved = inherited.orElseThrow();
    return thread.filter(id -> saved.fork() != id.equals(saved.id()))
        .flatMap(id -> baseline.flatMap(start -> start.delta(id, completion.orElseThrow())));
  }

  static Optional<TokenUsage> read(JsonNode node) {
    return counts(node.path("input_tokens"), node.path("cached_input_tokens"),
        node.path("output_tokens"));
  }

  static Optional<TokenUsage> server(JsonNode node) {
    return counts(node.path("inputTokens"), node.path("cachedInputTokens"),
        node.path("outputTokens"));
  }

  private static Optional<TokenUsage> counts(JsonNode in, JsonNode cache, JsonNode out) {
    final long input = count(in);
    final long output = count(out);
    if (input < 0 || output < 0) {
      return Optional.empty();
    }
    final long cached = count(cache);
    return Optional.of(new TokenUsage(input,
        cached >= 0 && cached <= input ? OptionalLong.of(cached) : OptionalLong.empty(), output));
  }

  private static long count(JsonNode node) {
    return node.isIntegralNumber() && node.canConvertToLong() ? node.longValue() : -1;
  }
}
