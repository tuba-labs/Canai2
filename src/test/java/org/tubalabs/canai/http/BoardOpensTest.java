package org.tubalabs.canai.http;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.awaitility.Awaitility.await;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.io.IOException;
import java.time.Duration;
import java.time.Instant;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.FutureTask;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.tubalabs.canai.app.board.activity.BoardActivity;
import org.tubalabs.canai.app.board.data.BoardDisplayRefresh;
import org.tubalabs.canai.app.board.registration.BoardBaseDbo;
import org.tubalabs.canai.http.BoardOverviewCache.Overview;
import org.tubalabs.canai.tools.ManualClock;

@Timeout(10)
class BoardOpensTest {
  private final ManualClock clock = new ManualClock(Instant.EPOCH);
  private final BoardActivity activity = new BoardActivity(clock);
  private final BoardDisplayRefresh sync = mock(BoardDisplayRefresh.class);
  private final BoardOverviewCache overviews = mock(BoardOverviewCache.class);
  private final BoardOpens opens = new BoardOpens(activity, sync, overviews);
  private final BoardBaseDbo board = new BoardBaseDbo("team", "Team", "git", null);

  @Test
  void overlappingOpenAndReconnectShareTheRefreshAndStartBothTimersOnCompletion()
      throws Exception {
    final CountDownLatch started = new CountDownLatch(1);
    final CountDownLatch release = new CountDownLatch(1);
    doAnswer(call -> {
      started.countDown();
      release.await();
      return null;
    }).when(sync).reconnect(board);
    final Overview current = ready();
    activity.pause("team");
    final FutureTask<Overview> open = new FutureTask<>(() -> opens.resume(board));
    final FutureTask<Overview> retry = new FutureTask<>(() -> opens.resume(board));
    Thread.startVirtualThread(open);
    started.await();
    try {
      final Thread waiter = Thread.startVirtualThread(retry);
      await().until(() -> waiter.getState() == Thread.State.WAITING);
      clock.advance(Duration.ofMinutes(31));
      assertThat(activity.paused("team")).isTrue();
      assertThat(open.isDone() || retry.isDone()).isFalse();
    } finally {
      release.countDown();
    }
    assertThat(open.get()).isSameAs(current);
    assertThat(retry.get()).isSameAs(current);
    verify(sync).reconnect(board);
    verify(overviews).open(board);
    clock.advance(Duration.ofSeconds(599));
    when(overviews.live(board)).thenReturn(current);
    assertThat(opens.resume(board)).isSameAs(current);
    verify(sync).reconnect(board);
    assertThat(activity.paused("team")).isFalse();
    clock.advance(Duration.ofSeconds(1));
    assertThat(activity.paused("team")).isTrue();
  }

  @Test
  void failuresStayPausedUntilASuccessfulRetry() throws Exception {
    final Overview current = ready();
    doThrow(new IOException("Offline")).doNothing().when(sync).reconnect(board);
    activity.pause(board.id());
    assertThatThrownBy(() -> opens.resume(board)).isInstanceOf(IOException.class);
    assertThat(activity.paused("team")).isTrue();
    assertThat(opens.resume(board)).isSameAs(current);
    assertThat(activity.paused("team")).isFalse();
  }

  private Overview ready() throws IOException {
    final Overview overview = mock(Overview.class);
    when(overviews.open(board)).thenReturn(overview);
    return overview;
  }
}
