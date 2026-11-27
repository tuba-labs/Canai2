package org.tubalabs.canai.integration.ai.codex;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.io.BufferedReader;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Optional;
import java.util.OptionalLong;
import org.tubalabs.canai.integration.ai.TokenUsage;

final class CodexUsage {
  private CodexUsage() {
  }

  static Optional<TokenUsage> read(Path stdout, ObjectMapper json) {
    Optional<TokenUsage> usage = Optional.empty();
    try (final BufferedReader reader = Files.newBufferedReader(stdout)) {
      for (String line; (line = reader.readLine()) != null; ) {
        if (!line.contains("turn.completed")) {
          continue;
        }
        final Optional<TokenUsage> reported = fromEvent(line, json);
        if (reported.isPresent()) {
          usage = reported;
        }
      }
    } catch (final IOException ignored) {
      // Usage is optional when the output log cannot be read.
    }
    return usage;
  }

  private static Optional<TokenUsage> fromEvent(String line, ObjectMapper json) {
    try {
      final JsonNode event = json.readTree(line);
      if (event == null || !"turn.completed".equals(event.path("type").asText())) {
        return Optional.empty();
      }
      final JsonNode usage = event.path("usage");
      final long input = count(usage.path("input_tokens"));
      final long output = count(usage.path("output_tokens"));
      if (input < 0 || output < 0) {
        return Optional.empty();
      }
      final long cached = count(usage.path("cached_input_tokens"));
      return Optional.of(new TokenUsage(input,
          cached >= 0 && cached <= input ? OptionalLong.of(cached) : OptionalLong.empty(), output));
    } catch (final JsonProcessingException ignored) {
      return Optional.empty();
    }
  }

  private static long count(JsonNode node) {
    return node.isIntegralNumber() && node.canConvertToLong() ? node.longValue() : -1;
  }
}
