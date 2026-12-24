package org.tubalabs.canai.integration.ai.codex;

import static org.assertj.core.api.Assertions.assertThat;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.OptionalLong;
import org.junit.jupiter.api.Test;
import org.tubalabs.canai.integration.ai.TokenUsage;

class CodexTurnUsageTest {
  private final ObjectMapper json = new ObjectMapper();
  private final CodexTurnUsage turn = new CodexTurnUsage(true);

  @Test
  void repeatedHistoryAndCallsDoNotContributeAgain() throws IOException {
    turn.resume(update(100, 50, 5));
    turn.update(update(100, 50, 5));
    turn.update(update(110, 55, 6));
    turn.update(update(110, 55, 6));
    turn.update(update(120, 60, 7));
    assertThat(turn.usage()).contains(new TokenUsage(20, OptionalLong.of(10), 2));
  }

  @Test
  void aCacheResetAboveTheBaselineDoesNotBecomeAKnownSplitAgain() throws IOException {
    turn.resume(update(100, 50, 5));
    turn.update(update(150, 80, 10));
    turn.update(update(170, 70, 12));
    assertThat(turn.usage()).contains(new TokenUsage(70, OptionalLong.empty(), 7));
    turn.update(update(190, 85, 14));
    assertThat(turn.usage()).contains(new TokenUsage(90, OptionalLong.empty(), 9));
  }

  @Test
  void replayCanAddTheMissingSplitWithoutRepeatingTheLastCall() throws IOException {
    final JsonNode partial = json.readTree("""
        {"total":{"inputTokens":150,"outputTokens":10},
         "last":{"inputTokens":10,"cachedInputTokens":5,"outputTokens":1}}
        """);
    turn.resume(update(100, 50, 5));
    turn.update(partial);
    turn.update(update(150, 80, 10));
    turn.update(partial);
    assertThat(turn.usage()).contains(new TokenUsage(50, OptionalLong.of(30), 5));
  }

  @Test
  void missingIntermediateSplitCannotHideACacheReset() throws IOException {
    turn.resume(update(100, 50, 5));
    turn.update(update(150, 80, 10));
    turn.update(json.readTree("""
        {"total":{"inputTokens":170,"outputTokens":12}}
        """));
    turn.update(update(190, 75, 14));
    assertThat(turn.usage()).contains(new TokenUsage(90, OptionalLong.empty(), 9));
    assertThat(turn.reconcile(new TokenUsage(90, OptionalLong.of(25), 9)))
        .contains(new TokenUsage(90, OptionalLong.empty(), 9));
  }

  @Test
  void completionCannotOverrideAnEarlierConfirmedCacheCount() throws IOException {
    turn.resume(update(100, 50, 5));
    turn.update(update(150, 80, 10));
    turn.update(json.readTree("""
        {"total":{"inputTokens":170,"outputTokens":12}}
        """));
    final TokenUsage unknown = new TokenUsage(70, OptionalLong.empty(), 7);
    assertThat(turn.reconcile(new TokenUsage(170, OptionalLong.of(75), 12))).contains(unknown);
    assertThat(turn.reconcile(new TokenUsage(70, OptionalLong.of(25), 7))).contains(unknown);
  }

  @Test
  void resetAfterAValidSampleCannotBeHiddenByALaterIncrease() throws IOException {
    final List<TokenUsage> observed = new ArrayList<>();
    turn.observe(observed::add);
    turn.resume(update(100, 50, 5));
    turn.update(update(150, 70, 10));
    turn.update(update(150, 70, 10));
    turn.update(update(120, 60, 8));
    turn.update(update(200, 90, 15));
    assertThat(observed).containsExactly(new TokenUsage(50, OptionalLong.of(20), 5));
    assertThat(turn.usage()).isEmpty();
  }

  @Test
  void missingFirstCallCannotBeReplacedByALaterLastCall() throws IOException {
    turn.update(json.readTree("""
        {"total":{"inputTokens":150,"cachedInputTokens":70,"outputTokens":10}}
        """));
    turn.update(update(200, 90, 15));
    assertThat(turn.usage()).isEmpty();
  }

  @Test
  void conflictingHistoricalNotificationsNeverBecomeUsage() throws IOException {
    turn.resume(update(100, 50, 5));
    turn.resume(update(110, 53, 6));
    turn.update(update(150, 70, 10));
    assertThat(turn.usage()).isEmpty();
  }

  @Test
  void historicalTotalSmallerThanItsLastCallCannotEstablishTheBaseline() throws IOException {
    turn.resume(update(9, 5, 1));
    turn.update(update(150, 70, 10));
    assertThat(turn.usage()).isEmpty();
  }

  @Test
  void historicalCacheConflictOnlyInvalidatesTheSplit() throws IOException {
    turn.resume(update(100, 3, 5));
    turn.update(update(150, 25, 10));
    assertThat(turn.usage()).contains(new TokenUsage(50, OptionalLong.empty(), 5));
  }

  @Test
  void aModelCallLargerThanTheEntireAdvanceIsInconsistent() throws IOException {
    turn.resume(update(145, 70, 8));
    turn.update(update(150, 70, 10));
    assertThat(turn.usage()).isEmpty();
  }

  private JsonNode update(long input, long cached, long output) throws IOException {
    return json.readTree("""
        {"total":{"inputTokens":%d,"cachedInputTokens":%d,"outputTokens":%d},
         "last":{"inputTokens":10,"cachedInputTokens":5,"outputTokens":1}}
        """.formatted(input, cached, output));
  }
}
