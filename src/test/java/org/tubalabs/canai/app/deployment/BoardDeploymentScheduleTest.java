package org.tubalabs.canai.app.deployment;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import java.io.IOException;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneId;
import java.util.ArrayDeque;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Queue;
import java.util.UUID;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.ScheduledFuture;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.tubalabs.canai.app.board.registration.BoardBaseDbo;
import org.tubalabs.canai.app.board.registration.BoardBaseService;
import org.tubalabs.canai.app.deployment.BoardDeployment.Result;
import org.tubalabs.canai.app.restart.RestartAdmission;
import org.tubalabs.canai.app.settings.BoardDeploymentChanged;
import org.tubalabs.canai.app.settings.BoardHookSettings;
import org.tubalabs.canai.app.settings.BoardSettingsManager;
import org.tubalabs.canai.board.BoardBranches;
import org.tubalabs.canai.board.hooks.BoardHookSettingsDbo;
import org.tubalabs.canai.board.hooks.DeploymentSettingsDbo;
import org.tubalabs.canai.board.hooks.DeploymentSettingsDbo.Mode;

class BoardDeploymentScheduleTest {
  private final BoardBaseDbo board = new BoardBaseDbo("one", "One", "local", null);
  private final BoardBaseDbo other = new BoardBaseDbo("two", "Two", "other", null);
  private final DeploymentSettingsDbo interval =
      new DeploymentSettingsDbo(Mode.INTERVAL, 1, "02:02", 60, "build");
  private final DeploymentSettingsDbo daily = interval.toBuilder()
      .mode(Mode.DAILY).command("publish").build();
  private final BoardBaseService boards = mock(BoardBaseService.class);
  private final BoardHookSettings hooks = mock(BoardHookSettings.class);
  private final BoardDeployment deployment = mock(BoardDeployment.class);
  private final RestartAdmission admission = new RestartAdmission();
  private final ScheduledExecutorService timer = mock(ScheduledExecutorService.class);
  private final Clock clock = mock(Clock.class);
  private final Queue<Runnable> work = new ArrayDeque<>();
  private final ArrayDeque<Runnable> callbacks = new ArrayDeque<>();
  private final BoardDeploymentSchedule schedule =
      new BoardDeploymentSchedule(boards, hooks, admission, deployment, clock, timer, work::add);
  private Instant now = Instant.parse("2026-12-01T01:01:00Z");

  @BeforeEach
  void setup() throws IOException {
    when(clock.instant()).thenAnswer(call -> now);
    when(clock.getZone()).thenReturn(ZoneId.of("Europe/Oslo"));
    when(timer.schedule(any(Runnable.class), anyLong(), eq(TimeUnit.NANOSECONDS)))
        .thenAnswer(call -> {
          callbacks.add(call.getArgument(0));
          return mock(ScheduledFuture.class);
        });
    when(boards.list()).thenReturn(List.of(board));
    when(hooks.load(board)).thenReturn(new BoardHookSettingsDbo(Map.of(), interval));
    when(hooks.load(other)).thenReturn(new BoardHookSettingsDbo(Map.of(), daily));
  }

  @Test
  void shortcutNeedsAValidUrlAndOptInButNoDeployment() throws IOException {
    final String url = "http://localhost:8080/app?a=1&b=2#home";
    final BoardHookSettingsDbo saved = new BoardHookSettingsDbo(Map.of()).toBuilder()
        .hideDeployNow(true).testUrl(url).showOpenTest(true).build();
    when(hooks.load(board)).thenReturn(saved.toBuilder().showOpenTest(false).build(), saved,
        saved.toBuilder().testUrl("").build(), saved.toBuilder().testUrl("javascript:x").build());
    schedule.open();
    assertThat(schedule.openTestUrl(board)).isEmpty();
    schedule.changed(new BoardDeploymentChanged(board));
    assertThat(schedule.showDeployNow(board)).isFalse();
    assertThat(schedule.openTestUrl(board)).contains(url);
    schedule.changed(new BoardDeploymentChanged(board));
    assertThat(schedule.openTestUrl(board)).isEmpty();
    schedule.changed(new BoardDeploymentChanged(board));
    assertThat(schedule.openTestUrl(board)).isEmpty();
    verifyNoInteractions(deployment);
  }

  @Test
  void manualRequestsUseTheBoardCommandWithoutATicketOrLauncher() throws IOException {
    final DeploymentSettingsDbo manual = interval.toBuilder().mode(Mode.OFF).build();
    when(hooks.load(board)).thenReturn(new BoardHookSettingsDbo(Map.of(), manual));
    when(boards.find(board.id())).thenReturn(Optional.of(board));
    final BoardSettingsManager settings = mock(BoardSettingsManager.class);
    final Optional<String> branch = Optional.of("qa");
    when(settings.loadBranches(board)).thenReturn(new BoardBranches(branch));
    final DeploymentLauncher launcher = mock(DeploymentLauncher.class);
    final TestDeployment action = new TestDeployment(schedule, launcher, boards, settings, admission);
    when(deployment.run(board, manual, clock, DeploymentTrigger.MANUAL))
        .thenReturn(Optional.of(new Result("Deployed qa.", true)));
    schedule.open();
    assertThat(callbacks).isEmpty();
    assertThat(action.display(board, Optional.empty()).orElseThrow().available()).isFalse();
    assertThat(action.display(board, Optional.empty()).orElseThrow().running()).isFalse();
    assertThat(action.display(board, branch).orElseThrow().available()).isTrue();
    assertThat(action.request(board.id()).message()).contains("in progress");
    assertThat(action.running(board.id())).isTrue();
    assertThat(action.running(other.id())).isFalse();
    assertThat(action.display(board, branch).orElseThrow().running()).isTrue();
    assertThat(action.request(board.id()).available()).isFalse();
    assertThat(work).hasSize(1);
    work.remove().run();
    assertThat(action.display(board, branch).orElseThrow().message()).isEqualTo("Deployed qa.");
    assertThat(action.running(board.id())).isFalse();
    verifyNoInteractions(launcher);
    when(hooks.load(board)).thenReturn(new BoardHookSettingsDbo(Map.of()));
    schedule.changed(new BoardDeploymentChanged(board));
    assertThat(schedule.display(board, branch)).isEmpty();
    assertThat(schedule.deploy(board).available()).isFalse();
    assertThat(work).isEmpty();
  }

  @Test
  void onlySuccessfulManualChecksAdvanceTheCompletionEvenOnTheSameRevision() {
    final Optional<String> branch = Optional.of("qa");
    final Result completed = new Result("Same revision", true);
    when(deployment.run(board, interval, clock, DeploymentTrigger.MANUAL))
        .thenReturn(Optional.of(completed))
        .thenReturn(Optional.of(new Result("Failed", false)))
        .thenReturn(Optional.of(completed));
    when(deployment.run(board, interval, clock, DeploymentTrigger.CRON))
        .thenReturn(Optional.of(completed));
    schedule.open();
    assertThat(schedule.deploy(board).manualCompletion()).isEmpty();
    assertThat(schedule.display(board, branch).orElseThrow().manualCompletion()).isEmpty();
    work.remove().run();
    final UUID first = schedule.display(board, branch).orElseThrow().manualCompletion()
        .orElseThrow();
    minute();
    assertThat(schedule.display(board, branch).orElseThrow().manualCompletion()).contains(first);
    work.remove().run();
    assertThat(schedule.display(board, branch).orElseThrow().manualCompletion()).contains(first);
    schedule.deploy(board);
    work.remove().run();
    assertThat(schedule.display(board, branch).orElseThrow().manualCompletion()).contains(first);
    schedule.deploy(board);
    work.remove().run();
    assertThat(schedule.display(board, branch).orElseThrow().manualCompletion().orElseThrow())
        .isNotEqualTo(first);
  }

  @Test
  void hidingDeployNowKeepsTheScheduledCheckAndOtherBoardsUnchanged() throws IOException {
    schedule.open();
    when(hooks.load(board)).thenReturn(new BoardHookSettingsDbo(Map.of(), interval, true));
    schedule.changed(new BoardDeploymentChanged(board));
    assertThat(schedule.showDeployNow(board)).isFalse();
    assertThat(schedule.showDeployNow(other)).isTrue();
    assertThat(callbacks).hasSize(1);
    minute();
    work.remove().run();
    verify(deployment).run(board, interval, clock, DeploymentTrigger.CRON);
  }

  @Test
  void mergeOnlyRunsImmediatelyWithoutATimerAndStopsWhenDisabled() throws IOException {
    final DeploymentSettingsDbo plan = DeploymentSettingsDbo.OFF.toBuilder()
        .onMerge(true).command("publish").build();
    final DeploymentTrigger merge = DeploymentTrigger.merged("test", "a".repeat(40));
    when(hooks.load(board)).thenReturn(new BoardHookSettingsDbo(Map.of(), plan, true),
        new BoardHookSettingsDbo(Map.of(), plan.toBuilder().onMerge(false).build(), true));
    schedule.open();
    assertThat(callbacks).isEmpty();
    schedule.merged(board, merge);
    work.remove().run();
    verify(deployment).run(board, plan, clock, merge);
    schedule.changed(new BoardDeploymentChanged(board));
    schedule.merged(board, merge);
    assertThat(work).isEmpty();
  }

  @Test
  void mergesCoalesceBehindAnActiveBuildAndDoNotEnableManualRequests() throws IOException {
    final DeploymentSettingsDbo plan = interval.toBuilder().mode(Mode.CRON).cron("2 * * * *")
        .onMerge(true).build();
    final DeploymentTrigger merge = DeploymentTrigger.merged("test", "a".repeat(40));
    final DeploymentTrigger latest = DeploymentTrigger.merged("test", "b".repeat(40));
    when(hooks.load(board)).thenReturn(new BoardHookSettingsDbo(Map.of(), plan, true));
    schedule.open();
    verify(timer).schedule(any(Runnable.class), eq(Duration.ofMinutes(1).toNanos()),
        eq(TimeUnit.NANOSECONDS));
    assertThat(schedule.deploy(board).available()).isFalse();
    minute();
    schedule.merged(board, merge);
    schedule.merged(board, latest);
    assertThat(work).hasSize(1);
    work.remove().run();
    verify(deployment).run(board, plan, clock, DeploymentTrigger.CRON);
    work.remove().run();
    verify(deployment).run(board, plan, clock, latest);
    assertThat(work).isEmpty();
  }

  @Test
  void manualAndTimedRunsExcludeEachOtherAndRespectRestart() {
    schedule.open();
    schedule.deploy(board);
    minute();
    assertThat(work).hasSize(1);
    work.remove().run();
    verify(deployment).run(board, interval, clock, DeploymentTrigger.MANUAL);
    minute();
    assertThat(schedule.deploy(board).available()).isFalse();
    assertThat(work).hasSize(1);
    work.remove().run();
    verify(deployment).run(board, interval, clock, DeploymentTrigger.CRON);
    admission.beginPreparation();
    assertThat(schedule.deploy(board).message()).contains("restart");
    assertThat(work).isEmpty();
  }

  @Test
  void skipsTenBusyMinutesWithoutBlockingAnotherBoardOrQueuingCatchUp() throws Exception {
    when(boards.list()).thenReturn(List.of(board, other));
    schedule.open();
    minute();
    callbacks.remove().run();
    assertThat(work).hasSize(2);
    final Runnable slow = work.remove();
    work.remove().run();
    verify(deployment).run(other, daily, clock, DeploymentTrigger.CRON);
    final Runnable tomorrow = callbacks.removeLast();
    for (int i = 0; i < 10; i++) {
      minute();
      assertThat(work).isEmpty();
    }
    slow.run();
    assertThat(work).isEmpty();
    verify(deployment).run(board, interval, clock, DeploymentTrigger.CRON);
    minute();
    work.remove().run();
    verify(deployment, times(2)).run(board, interval, clock, DeploymentTrigger.CRON);
    schedule.save();
    tomorrow.run();
    assertThat(work).isEmpty();
  }

  @Test
  void reopensAfterDailyTimeWithoutCatchUpOrReusingRetiredCallbacks() throws IOException {
    when(boards.list()).thenReturn(List.of(other));
    schedule.open();
    final Runnable retired = callbacks.remove();
    schedule.save();
    now = now.plusSeconds(120);
    schedule.open();
    verify(timer).schedule(any(Runnable.class), eq(Duration.ofMinutes(1439).toNanos()),
        eq(TimeUnit.NANOSECONDS));
    assertThat(work).isEmpty();
    now = now.plus(Duration.ofMinutes(1439));
    retired.run();
    assertThat(work).isEmpty();
    callbacks.remove().run();
    work.remove().run();
    verify(deployment).run(other, daily, clock, DeploymentTrigger.CRON);
  }

  @Test
  void disablingAndReenablingRetiresEarlierTicksAndPreparationStopsAdmission() throws IOException {
    schedule.open();
    when(hooks.load(board)).thenReturn(new BoardHookSettingsDbo(Map.of()),
        new BoardHookSettingsDbo(Map.of(), interval));
    schedule.changed(new BoardDeploymentChanged(board));
    schedule.changed(new BoardDeploymentChanged(board));
    minute();
    assertThat(work).isEmpty();
    admission.beginPreparation();
    callbacks.remove().run();
    assertThat(work).isEmpty();
    verifyNoInteractions(deployment);
  }

  @Test
  void dailyTimeSkipsMissingMinutesAndDoesNotRunTwiceDuringAnOverlap() {
    final DeploymentCadence cadence = new DeploymentCadence(daily, clock.getZone(), now);
    assertThat(cadence.next(Instant.parse("2026-03-28T23:00:00Z")))
        .isEqualTo("2026-03-30T00:02:00Z");
    assertThat(cadence.next(Instant.parse("2026-10-25T00:02:00Z")))
        .isEqualTo("2026-10-26T01:02:00Z");
  }

  private void minute() {
    now = now.plusSeconds(60);
    callbacks.remove().run();
  }
}
