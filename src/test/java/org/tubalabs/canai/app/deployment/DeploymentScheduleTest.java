package org.tubalabs.canai.app.deployment;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import java.io.IOException;
import java.util.Optional;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.ScheduledFuture;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.tubalabs.canai.app.board.registration.BoardBaseDbo;
import org.tubalabs.canai.app.board.registration.BoardBaseService;
import org.tubalabs.canai.app.restart.RestartAdmission;
import org.tubalabs.canai.app.settings.BoardSettingsManager;
import org.tubalabs.canai.app.settings.DeploymentInterval;
import org.tubalabs.canai.board.BoardBranches;
import org.tubalabs.canai.board.BoardSettingsDbo;

class DeploymentScheduleTest {
  private final BoardBaseDbo board = new BoardBaseDbo("demo", "Demo", "origin", null);
  private final DeploymentLauncher launcher = mock(DeploymentLauncher.class);
  private final BoardBaseService boards = mock(BoardBaseService.class);
  private final BoardSettingsManager settings = mock(BoardSettingsManager.class);
  private final ScheduledExecutorService timer = mock(ScheduledExecutorService.class);
  private final RestartAdmission admission = new RestartAdmission();
  private final BoardDeploymentSchedule applications = mock(BoardDeploymentSchedule.class);
  private final TestDeployment deployment = new TestDeployment(
      applications, launcher, boards, settings, admission);
  private final DeploymentSchedule schedule =
      new DeploymentSchedule(launcher, settings, deployment, timer);
  private final Optional<String> branch = Optional.of("test");

  @BeforeEach
  void configure() throws IOException {
    when(applications.showDeployNow(board)).thenReturn(true);
    when(launcher.board()).thenReturn(Optional.of(board.id()));
    when(launcher.manages(board)).thenReturn(true);
    when(launcher.installed()).thenReturn(true);
    when(launcher.confirmed(board, "test")).thenReturn(Optional.of("a".repeat(40)));
    when(boards.find(board.id())).thenReturn(Optional.of(board));
    when(settings.loadBranches(board)).thenReturn(new BoardBranches(branch));
    when(settings.loadScheduling()).thenReturn(BoardSettingsDbo.builder().build());
  }

  @Test
  void oneOwnerTimerReschedulesAndIgnoresCancelledTicks() throws IOException {
    schedule.configure(new DeploymentInterval(10));
    verifyNoInteractions(timer);
    schedule.open();
    verifyNoInteractions(timer);
    final ScheduledFuture<?> first = mock(ScheduledFuture.class);
    final ScheduledFuture<?> second = mock(ScheduledFuture.class);
    when(timer.scheduleWithFixedDelay(any(), eq(10L), eq(10L), eq(TimeUnit.MINUTES)))
        .thenAnswer(invocation -> first);
    when(timer.scheduleWithFixedDelay(any(), eq(3L), eq(3L), eq(TimeUnit.MINUTES)))
        .thenAnswer(invocation -> second);
    when(launcher.start()).thenAnswer(invocation -> CompletableFuture.completedFuture(0));
    schedule.configure(DeploymentInterval.from(BoardSettingsDbo.builder()
        .automaticDeployment(true).build()));
    schedule.configure(new DeploymentInterval(10));
    final Runnable old = tick(10);
    old.run();
    old.run();
    verify(launcher, times(2)).start();
    schedule.configure(new DeploymentInterval(3));
    verify(first).cancel(false);
    old.run();
    final Runnable current = tick(3);
    current.run();
    schedule.configure(new DeploymentInterval(0));
    verify(second).cancel(false);
    current.run();
    verify(launcher, times(3)).start();
    verify(boards, times(3)).find("demo");
  }

  @Test
  void replacementReloadsTheSavedIntervalOnlyAfterAdmission() throws IOException {
    final BoardSettingsDbo saved = BoardSettingsDbo.builder().automaticDeployment(true)
        .deploymentMinutes(Optional.of(4)).build();
    when(settings.loadScheduling()).thenReturn(saved);
    when(timer.scheduleWithFixedDelay(any(), eq(4L), eq(4L), eq(TimeUnit.MINUTES)))
        .thenAnswer(invocation -> mock(ScheduledFuture.class));
    when(launcher.start()).thenAnswer(invocation -> CompletableFuture.completedFuture(0));
    schedule.open();
    final Runnable stale = tick(4);
    schedule.save();
    schedule.configure(new DeploymentInterval(2));
    verify(timer).scheduleWithFixedDelay(any(), eq(4L), eq(4L), eq(TimeUnit.MINUTES));
    schedule.open();
    stale.run();
    verifyNoInteractions(boards);
    final ArgumentCaptor<Runnable> callbacks = ArgumentCaptor.forClass(Runnable.class);
    verify(timer, times(2)).scheduleWithFixedDelay(callbacks.capture(), eq(4L), eq(4L),
        eq(TimeUnit.MINUTES));
    callbacks.getValue().run();
    verify(launcher).start();
  }

  @Test
  void manualAndScheduledRequestsShareOneAttemptAndRecoverAfterFailure() throws IOException {
    schedule.open();
    final CompletableFuture<Integer> pending = new CompletableFuture<>();
    when(launcher.start()).thenReturn(pending).thenReturn(CompletableFuture.completedFuture(0));
    assertThat(deployment.request("other").available()).isFalse();
    final TestDeployment.Status requested = deployment.request("demo");
    assertThat(requested.message()).contains("requested");
    assertThat(requested.managedOwner()).contains(admission.status().instance());
    assertThat(requested.manualCompletion()).isEmpty();
    assertThat(deployment.running("demo")).isTrue();
    assertThat(deployment.running("other")).isFalse();
    assertThat(deployment.display(board, branch).orElseThrow().running()).isTrue();
    assertThat(deployment.display(board, branch).orElseThrow().managedOwner())
        .isEqualTo(requested.managedOwner());
    assertThat(deployment.request("demo").message()).contains("underway");
    assertThat(deployment.reserveUpgrade()).isEmpty();
    when(timer.scheduleWithFixedDelay(any(), eq(1L), eq(1L), eq(TimeUnit.MINUTES)))
        .thenAnswer(invocation -> mock(ScheduledFuture.class));
    schedule.configure(new DeploymentInterval(1));
    final Runnable check = tick(1);
    check.run();
    verify(launcher).start();
    pending.complete(1);
    assertThat(deployment.running("demo")).isFalse();
    assertThat(deployment.display(board, branch).orElseThrow().message()).contains("failed");
    assertThat(deployment.display(board, branch).orElseThrow().manualCompletion()).isEmpty();
    deployment.request("demo");
    assertThat(deployment.display(board, branch).orElseThrow().message()).contains("up to date");
    assertThat(deployment.display(board, branch).orElseThrow().manualCompletion()).isPresent();
    try (final RestartAdmission.Permit upgrade = deployment.reserveUpgrade().orElseThrow()) {
      check.run();
      assertThat(deployment.request("demo").available()).isFalse();
      verify(launcher, times(2)).start();
    }
    admission.beginPreparation();
    check.run();
    final TestDeployment.Status rejected = deployment.request("demo");
    assertThat(rejected.available()).isFalse();
    assertThat(rejected.running()).isFalse();
    schedule.save();
    check.run();
    verify(launcher, times(2)).start();
  }

  @Test
  void automaticChecksNeverSignalAManualRequestOrCompletion() throws IOException {
    final CompletableFuture<Integer> pending = new CompletableFuture<>();
    when(launcher.start()).thenReturn(pending);
    deployment.requestManaged("demo", false);
    final TestDeployment.Status running = deployment.display(board, branch).orElseThrow();
    assertThat(running.running()).isTrue();
    assertThat(running.managedOwner()).isEmpty();
    pending.complete(0);
    final TestDeployment.Status confirmed = deployment.display(board, branch).orElseThrow();
    assertThat(confirmed.managedOwner()).contains(admission.status().instance());
    assertThat(confirmed.manualCompletion()).isEmpty();
    when(launcher.confirmed(board, "test")).thenReturn(Optional.empty());
    assertThat(deployment.display(board, branch).orElseThrow().managedOwner()).isEmpty();
  }

  private Runnable tick(long minutes) {
    final ArgumentCaptor<Runnable> callback = ArgumentCaptor.forClass(Runnable.class);
    verify(timer).scheduleWithFixedDelay(callback.capture(), eq(minutes), eq(minutes),
        eq(TimeUnit.MINUTES));
    return callback.getValue();
  }
}
