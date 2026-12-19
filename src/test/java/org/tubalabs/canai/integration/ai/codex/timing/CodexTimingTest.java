package org.tubalabs.canai.integration.ai.codex.timing;

import static org.assertj.core.api.Assertions.assertThat;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.OptionalLong;
import org.junit.jupiter.api.Test;
import org.tubalabs.canai.integration.ai.McpConnection.ResourceWait;
import org.tubalabs.canai.integration.ai.RunTiming;

class CodexTimingTest {
  private final ObjectMapper json = new ObjectMapper();
  private final CodexTiming timing = new CodexTiming();

  @Test
  void limitsResourceWaitsToTheAttemptAndDoesNotAccumulateLiveSnapshots() {
    final ResourceWait wait = new ResourceWait(Instant.EPOCH, Instant.now().plusSeconds(3600));
    final CodexTiming managed = new CodexTiming(Optional.of(() -> List.of(wait)));
    managed.command(event("started", "1", "./mvnw test"), 10);
    managed.command(event("completed", "1", "./mvnw test"), 20);
    assertThat(managed.snapshot(30).resourceWaitMs()).hasValue(20);
    assertThat(managed.snapshot(50).resourceWaitMs()).hasValue(40);
    assertThat(managed.completed(50)).isEqualTo(managed.snapshot(50));
  }

  @Test
  void countsOpenCommandsUntilTimeoutAndRetainsTheFirstStart() {
    timing.command(event("started", "1", "git status"), 10);
    timing.command(event("started", "2", "./mvnw test"), 15);
    timing.command(event("started", "2", "./mvnw test"), 18);
    timing.command(event("completed", "3", "pytest"), 19);
    timing.command(event("completed", "1", "git status"), 20);

    assertThat(timing.snapshot(30)).isEqualTo(
        new RunTiming(30, 15, 5, OptionalLong.empty(), OptionalLong.empty()));
    timing.command(event("completed", "2", "./mvnw test"), 35);
    timing.command(event("completed", "2", "./mvnw test"), 42);
    assertThat(timing.snapshot(60)).isEqualTo(
        new RunTiming(60, 20, 5, OptionalLong.empty(), OptionalLong.empty()));
  }

  @Test
  void aMissingEndDoesNotTurnTheRestOfASuccessfulRunIntoTestTime() {
    timing.command(event("started", "1", "pytest"), 10);
    timing.command(event("started", "2", "git diff"), 40);
    timing.command(event("completed", "2", "git diff"), 50);
    final RunTiming result = new RunTiming(100, 0, 10, OptionalLong.empty(), OptionalLong.empty());
    assertThat(timing.completed(100)).isEqualTo(result);
    timing.command(json.valueToTree(Map.of("type", "turn.completed")), 100);
    assertThat(timing.snapshot(100)).isEqualTo(result);
  }

  private JsonNode event(String state, String id, String command) {
    return json.valueToTree(Map.of("type", "item." + state, "item",
        Map.of("id", id, "type", "command_execution", "command", command)));
  }
}
