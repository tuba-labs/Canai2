package org.tubalabs.canai.app.jobs;

import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.time.Instant;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.Test;
import org.tubalabs.canai.app.board.registration.BoardBaseDbo;
import org.tubalabs.canai.app.board.registration.BoardBaseService;
import org.tubalabs.canai.app.compatibility.Assessment;
import org.tubalabs.canai.app.compatibility.InstructionReview;
import org.tubalabs.canai.app.compatibility.InstructionReview.Result;
import org.tubalabs.canai.app.jobs.JobHistory.History;
import org.tubalabs.canai.app.restart.RestartAdmission;
import org.tubalabs.canai.app.settings.BoardSettingsManager;
import org.tubalabs.canai.board.CacheLifetimesDbo;

class BoardJobsTest {
  @Test
  void scheduledReuseRetainsWarningAndRespectsBoardInterval() throws Exception {
    final BoardBaseDbo board = new BoardBaseDbo("shop", "Shop", "git", null);
    final BoardSettingsManager settings = mock(BoardSettingsManager.class);
    final InstructionReview review = mock(InstructionReview.class);
    final JobHistory log = new JobHistory();
    final BoardJobs jobs = new BoardJobs(log, new RestartAdmission(), review, settings,
        null, null, null, null, null, null, null);
    final History history = log.forJob(board, BoardJob.COMPATIBILITY);
    final Instant earlier = Instant.now().minusSeconds(100);
    history.start(earlier, 0);
    history.finish(earlier, "Warning", "Earlier finding");
    when(settings.cacheLifetimes(board)).thenReturn(
        CacheLifetimesDbo.builder().backgroundStatus(200).build(),
        CacheLifetimesDbo.builder().backgroundStatus(50).build());
    when(review.inspect(board, false)).thenReturn(Result.builder().reused(true)
        .assessment(new Assessment(true, false, "Unclear", List.of(), List.of(), List.of()))
        .build());
    jobs.start(board, BoardJob.COMPATIBILITY, false);
    verify(review, never()).inspect(board, false);
    jobs.start(board, BoardJob.COMPATIBILITY, false);
    await().until(() -> !history.running());
    assertThat(history.list().getFirst().status()).isEqualTo("Warning");
    assertThat(history.list().getFirst().message()).isEqualTo("Reused assessment. Unclear");
  }

  @Test
  void scheduleSharesAdmissionWithManualRequestsWithoutNotifications() throws Exception {
    final BoardBaseDbo board = new BoardBaseDbo("shop", "Shop", "git", null);
    final BoardBaseService boards = mock(BoardBaseService.class);
    final BoardSettingsManager settings = mock(BoardSettingsManager.class);
    final InstructionReview review = mock(InstructionReview.class);
    final JobHistory log = new JobHistory();
    final RestartAdmission admission = new RestartAdmission();
    final BoardJobs jobs = new BoardJobs(log, admission, review, settings,
        null, null, null, null, null, null, null);
    final CompatibilitySchedule schedule = new CompatibilitySchedule(boards, jobs, admission);
    final History history = log.forJob(board, BoardJob.COMPATIBILITY);
    final CountDownLatch entered = new CountDownLatch(1);
    final CountDownLatch release = new CountDownLatch(1);
    when(boards.list()).thenReturn(List.of(board));
    when(settings.cacheLifetimes(board)).thenReturn(CacheLifetimesDbo.DEFAULTS);
    when(review.inspect(board, false)).thenAnswer(call -> {
      entered.countDown();
      release.await(5, TimeUnit.SECONDS);
      throw new IllegalStateException();
    });
    schedule.dispatch();
    assertThat(entered.await(5, TimeUnit.SECONDS)).isTrue();
    assertThat(history.running()).isTrue();
    jobs.start(board, BoardJob.COMPATIBILITY, true);
    schedule.dispatch();
    release.countDown();
    await().until(() -> !history.running());
    schedule.dispatch();
    assertThat(history.list()).hasSize(1);
    assertThat(history.list().getFirst().status()).isEqualTo("Failed");
    verify(review).inspect(board, false);
    verify(review, never()).inspect(board, true);
    when(settings.knowledgeDisabled(board)).thenReturn(true);
    log.clear();
    schedule.dispatch();
    verify(review).inspect(board, false);
  }
}
