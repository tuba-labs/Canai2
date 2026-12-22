package org.tubalabs.canai.app.dream;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.time.Instant;
import java.time.ZonedDateTime;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.Test;
import org.tubalabs.canai.app.board.registration.BoardBaseDbo;
import org.tubalabs.canai.app.board.registration.BoardBaseService;
import org.tubalabs.canai.app.health.HealthReviews;
import org.tubalabs.canai.app.restart.RestartAdmission;
import org.tubalabs.canai.app.settings.DreamSettingsDbo;

class DreamScheduleTest {
  @Test
  void overnightWindowHasOneLocalStartEvenAcrossMidnight() {
    final DreamSettingsDbo policy = new DreamSettingsDbo("git", true, "22:00", "05:00", false);
    final ZonedDateTime start = ZonedDateTime.parse("2026-12-21T22:00:00+01:00[Europe/Oslo]");
    assertThat(policy.open(start.minusNanos(1))).isFalse();
    assertThat(policy.open(start)).isTrue();
    assertThat(policy.open(start.plusHours(7))).isFalse();
    assertThat(DreamMaintenance.windowStart(policy, start.plusHours(5))).isEqualTo(start);
  }

  @Test
  void incomingWorkInterruptsAndOwnershipLastsThroughActualExit() throws Exception {
    final BoardBaseService boards = mock(BoardBaseService.class);
    final DreamMaintenance maintenance = mock(DreamMaintenance.class);
    final RestartAdmission admission = new RestartAdmission();
    final DreamWorker worker = new DreamWorker(boards, admission, maintenance,
        mock(HealthReviews.class));
    final CountDownLatch started = new CountDownLatch(1);
    final CountDownLatch stopping = new CountDownLatch(1);
    final CountDownLatch release = new CountDownLatch(1);
    when(boards.list()).thenReturn(List.of(new BoardBaseDbo("team", "Team", "git", null)));
    doAnswer(call -> {
      started.countDown();
      try {
        release.await(10, TimeUnit.SECONDS);
      } catch (final InterruptedException e) {
        stopping.countDown();
        release.await(10, TimeUnit.SECONDS);
      }
      return null;
    }).when(maintenance).maintain(any(), any());
    worker.idle(Instant.EPOCH);
    try {
      assertThat(started.await(5, TimeUnit.SECONDS)).isTrue();
      worker.yieldToTickets();
      assertThat(stopping.await(5, TimeUnit.SECONDS)).isTrue();
      worker.idle(Instant.EPOCH.plusSeconds(180));
    } finally {
      release.countDown();
    }
    admission.prepare();
    worker.idle(Instant.EPOCH.plusSeconds(360));
    verify(boards, times(1)).list();
  }
}
