package org.tubalabs.canai.app.board.activity;

import static org.assertj.core.api.Assertions.assertThat;

import com.fasterxml.jackson.databind.ObjectMapper;
import java.nio.file.Path;
import java.time.Duration;
import java.time.Instant;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.tubalabs.canai.app.board.activity.BoardActivity.Subscription;
import org.tubalabs.canai.app.runtime.CanaiRuntimeDirectory;
import org.tubalabs.canai.tools.ManualClock;

class BoardActivityTest {
  private final ManualClock clock = new ManualClock(Instant.EPOCH);
  private final BoardActivity activity = new BoardActivity(clock);

  @Test
  void onlyTheLastDisconnectStartsTheGapAndLateRetriesCannotWakeIt() {
    final Subscription first = activity.subscribe("board");
    final Subscription second = activity.subscribe("board");
    first.close();
    first.close();
    clock.advance(Duration.ofMinutes(11));
    assertThat(activity.paused("board")).isFalse();
    second.close();
    clock.advance(Duration.ofMinutes(9));
    activity.subscribe("board").close();
    clock.advance(Duration.ofSeconds(599));
    activity.written("board");
    assertThat(activity.paused("board")).isFalse();
    clock.advance(Duration.ofSeconds(1));
    try (final Subscription retry = activity.subscribe("board")) {
      activity.opened("other");
      activity.written("board");
      assertThat(activity.paused("board")).isTrue();
      assertThat(activity.paused("other")).isFalse();
    }
  }

  @Test
  void writesExtendOnlyTheConnectedBoardAndOnlyUntilExpiry() {
    try (final Subscription one = activity.subscribe("one");
        final Subscription two = activity.subscribe("two")) {
      clock.advance(Duration.ofMinutes(29));
      activity.written("one");
      clock.advance(Duration.ofMinutes(1));
      activity.written("two");
      assertThat(activity.paused("two")).isTrue();
      assertThat(activity.paused("one")).isFalse();
      clock.advance(Duration.ofMinutes(29));
      assertThat(activity.paused("one")).isTrue();
      activity.opened("one");
      clock.advance(Duration.ofSeconds(1799));
      assertThat(activity.paused("one")).isFalse();
    }
  }

  @Test
  void handoverKeepsDeadlinesAndDropsOldSocketsEvenOnReacquisition(@TempDir Path home) {
    final CanaiRuntimeDirectory runtime = new CanaiRuntimeDirectory(home.toString(), "");
    final ObjectMapper json = new ObjectMapper().findAndRegisterModules();
    final BoardActivityHandoff first = new BoardActivityHandoff(activity, json, runtime);
    final BoardActivity next = new BoardActivity(clock);
    final BoardActivityHandoff second = new BoardActivityHandoff(next, json, runtime);
    final Subscription old = activity.subscribe("one");
    activity.opened("two");
    clock.advance(Duration.ofMinutes(9));
    first.save();
    second.acquire();
    clock.advance(Duration.ofMinutes(1));
    assertThat(next.paused("two")).isTrue();
    assertThat(next.paused("one")).isFalse();
    next.opened("two");
    second.save();
    first.acquire();
    clock.advance(Duration.ofMinutes(9));
    old.close();
    assertThat(activity.paused("one")).isTrue();
    assertThat(activity.paused("two")).isFalse();
    clock.advance(Duration.ofMinutes(1));
    assertThat(activity.paused("two")).isTrue();
  }
}
