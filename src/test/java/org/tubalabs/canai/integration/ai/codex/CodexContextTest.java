package org.tubalabs.canai.integration.ai.codex;

import static org.assertj.core.api.Assertions.assertThat;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

class CodexContextTest {
  private final ObjectMapper json = new ObjectMapper();

  @ParameterizedTest
  @ValueSource(strings = {"null", "0", "-1", "1.5", "\"10\"", "9223372036854775808"})
  void requiresValidCountersAndExplicitEffectiveCapacity(String invalid) throws Exception {
    final ObjectNode counters = json.createObjectNode();
    final ObjectNode last = counters.putObject("last").put("totalTokens", 10);
    counters.putObject("total").put("totalTokens", 5000);
    assertThat(CodexContext.read(counters)).isEmpty();
    counters.set("modelContextWindow", json.readTree(invalid));
    assertThat(CodexContext.read(counters)).isEmpty();
    counters.put("modelContextWindow", 1000);
    last.set("totalTokens", json.readTree(invalid));
    assertThat(CodexContext.read(counters)).isEmpty();
    last.put("totalTokens", 1001);
    assertThat(CodexContext.read(counters)).isEmpty();
  }

  @Test
  void doesNotInferOccupancyFromInputOutputOrCumulativeTotals() {
    final ObjectNode counters = json.createObjectNode().put("modelContextWindow", 1000);
    counters.putObject("total").put("totalTokens", 600);
    counters.putObject("last").put("inputTokens", 50).put("outputTokens", 10);
    assertThat(CodexContext.read(counters)).isEmpty();
  }
}
