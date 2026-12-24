package org.tubalabs.canai.app.ai;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.nio.file.Path;
import java.time.Duration;
import java.time.Instant;
import org.junit.jupiter.api.Test;
import org.tubalabs.canai.integration.ai.AgentException;
import org.tubalabs.canai.integration.ai.ControlledHarness;
import org.tubalabs.canai.integration.ai.EngineChoice;
import org.tubalabs.canai.integration.ai.HarnessRequest;
import org.tubalabs.canai.integration.ai.HarnessRun;
import org.tubalabs.canai.tools.ManualClock;
import org.tubalabs.canai.tools.ManualExecutor;

class ControlledHarnessTest {
  private final EngineChoice engine = new EngineChoice("fixture", null, null);
  private final HarnessRequest request = new HarnessRequest(engine, "Example", Path.of("work"),
      Path.of("run"));

  @Test
  void lateReplyAfterTimeoutAndCancellationEndsActivityOnlyOnCompletion() {
    final ManualClock clock = new ManualClock(Instant.EPOCH);
    final HarnessActivity activity = new HarnessActivity(clock);
    final ControlledHarness agent = new ControlledHarness(engine);
    final ControlledHarness.Run late = agent.expectRun();
    final HarnessRun started = agent.start(request);
    activity.observe(started);
    final ManualExecutor replies = new ManualExecutor();
    replies.execute(() -> late.reply("Late reply"));
    clock.advance(Duration.ofHours(1));
    assertThatThrownBy(() -> HarnessRun.await(started, Duration.ZERO))
        .isInstanceOf(AgentException.class).hasMessageContaining("timed out");
    started.cancel();
    assertThat(late.cancellationRequested()).isTrue();
    assertThat(activity.running()).isOne();
    assertThat(started.completion().toCompletableFuture()).isNotDone();
    replies.runNext();
    assertThat(HarnessRun.await(started, Duration.ZERO).response()).isEqualTo("Late reply");
    assertThat(activity.running()).isZero();
    assertThat(agent.calls()).containsExactly(request);
  }

  @Test
  void unplannedLaunchCannotConsumeAnotherFixturesReply() {
    final ControlledHarness one = new ControlledHarness(engine);
    final ControlledHarness two = new ControlledHarness(engine);
    one.expectRun().fail(new AgentException("Offline"));
    assertThatThrownBy(() -> two.start(request)).isInstanceOf(AssertionError.class)
        .hasMessageContaining("Unexpected harness start");
    assertThat(one.calls()).isEmpty();
    assertThatThrownBy(() -> HarnessRun.await(one.start(request), Duration.ZERO))
        .isInstanceOf(AgentException.class).hasRootCauseMessage("Offline");
  }
}
