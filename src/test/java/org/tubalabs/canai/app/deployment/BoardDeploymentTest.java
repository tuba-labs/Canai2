package org.tubalabs.canai.app.deployment;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;
import static org.tubalabs.canai.app.settings.BoardSettingsFixture.createHookSettings;

import com.fasterxml.jackson.databind.ObjectMapper;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Clock;
import java.time.Instant;
import java.util.Map;
import java.util.Optional;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.tubalabs.canai.app.board.registration.BoardBaseDbo;
import org.tubalabs.canai.app.board.registration.BoardBaseService;
import org.tubalabs.canai.app.deployment.BoardDeployment.Result;
import org.tubalabs.canai.app.restart.RestartAdmission;
import org.tubalabs.canai.app.runtime.CanaiRuntimeDirectory;
import org.tubalabs.canai.app.settings.BoardHookSettings;
import org.tubalabs.canai.app.settings.BoardSettingsManager;
import org.tubalabs.canai.app.settings.DeploymentSuccessDbo;
import org.tubalabs.canai.app.settings.ManualTestHookSuccessDbo;
import org.tubalabs.canai.app.settings.ManualTestHookSuccesses;
import org.tubalabs.canai.app.settings.YamlSettingsStore;
import org.tubalabs.canai.board.BoardBranches;
import org.tubalabs.canai.board.hooks.BoardHookSettingsDbo;
import org.tubalabs.canai.board.hooks.DeploymentSettingsDbo;
import org.tubalabs.canai.board.hooks.DeploymentSettingsDbo.Mode;
import org.tubalabs.canai.integration.git.GitDeployment;
import org.tubalabs.canai.integration.git.GitMerges;
import org.tubalabs.canai.integration.git.GitRemote;
import org.tubalabs.canai.tools.RepositoryYaml;

class BoardDeploymentTest {
  private final BoardBaseDbo board = new BoardBaseDbo("one", "One", "local", null);
  private final DeploymentSettingsDbo plan = DeploymentSettingsDbo.OFF.toBuilder()
      .mode(Mode.INTERVAL).intervalMinutes(1).command("build").build();
  private final BoardBaseService boards = mock(BoardBaseService.class);
  private final BoardSettingsManager settings = mock(BoardSettingsManager.class);
  private final GitMerges git = mock(GitMerges.class);
  private final GitDeployment checkout = mock(GitDeployment.class);
  private final DeploymentCommand command = mock(DeploymentCommand.class);
  private final BoardHookSettings hooks = createHookSettings(boards);
  private final Clock clock = mock(Clock.class);
  private final String first = "a".repeat(40);
  private final String later = "b".repeat(40);
  private final GitRemote remote = new GitRemote("local", Optional.empty(), Optional.empty());
  private final YamlSettingsStore yaml = new YamlSettingsStore(RepositoryYaml.builder().build());
  private Instant now = Instant.parse("2026-12-01T10:00:00Z");
  private String tip = first;
  private DeploymentLogs logs;
  private Path source;

  @BeforeEach
  void setup(@TempDir Path root) throws IOException {
    source = Files.createDirectory(root.resolve("source"));
    when(boards.sourceCheckoutDirectory(board)).thenReturn(source);
    when(boards.remote(board)).thenReturn(remote);
    when(settings.loadBranches(board)).thenReturn(
        new BoardBranches(Optional.of("test")));
    when(git.fetch(source, remote, "test")).thenAnswer(call -> tip);
    when(git.includes(source, later, first)).thenReturn(true);
    when(checkout.hasMerge(source, first, later)).thenReturn(true);
    hooks.save(board, new BoardHookSettingsDbo(Map.of(), plan));
    when(clock.instant()).thenAnswer(call -> now);
    logs = new DeploymentLogs(new CanaiRuntimeDirectory("", root.toString()), yaml);
  }

  @Test
  void rejectsTheInstalledLauncherOnOtherBoardsIncludingPreexistingCommands() throws IOException {
    final DeploymentSettingsDbo launcher = plan.toBuilder().command(
        "powershell.exe -File \"" + source.resolve("restart-test.ps1") + "\"").build();
    final BoardHookSettingsDbo earlier = hooks.load(board).toBuilder().deployment(launcher).build();
    hooks.save(board, earlier);
    final BoardHookSettings managed = new BoardHookSettings(boards, yaml,
        new DeploymentLauncher("other", source.toString(), new ObjectMapper(),
            new RestartAdmission()), event -> {});
    assertThatThrownBy(() -> managed.save(board, earlier))
        .isInstanceOf(IllegalArgumentException.class).hasMessageContaining("App settings");
    new BoardDeployment(boards, managed, settings, git, checkout, receipts(), command, logs)
        .run(board, launcher, clock, DeploymentTrigger.CRON);
    verifyNoInteractions(git, checkout, command);
    assertThat(logs.latestFailure(board).orElseThrow().reason()).contains("Canai launcher");
  }

  @Test
  void manualRunUsesTheLatestTipEvenWithoutNewMergesAndChecksSavedSettings() throws Exception {
    final DeploymentSettingsDbo manual = plan.toBuilder().mode(Mode.OFF).build();
    final BoardDeployment runner = new BoardDeployment(boards, hooks, settings, git, checkout,
        receipts(), command, logs);
    hooks.save(board, new BoardHookSettingsDbo(Map.of(), manual));
    assertThat(runner.run(board, manual, clock, DeploymentTrigger.CRON)).isEmpty();
    assertThat(runner.run(board, plan, clock, DeploymentTrigger.MANUAL)).isEmpty();
    verifyNoInteractions(git, command);
    assertThat(runner.run(board, manual, clock, DeploymentTrigger.MANUAL))
        .contains(new Result("Deployed test (aaaaaaaaaa.) at 2026-12-01 10:00:00 UTC", true));
    runner.run(board, manual, clock, DeploymentTrigger.MANUAL);
    tip = later;
    runner.run(board, manual, clock, DeploymentTrigger.MANUAL);
    verify(command, times(3)).run(eq(board), eq(manual), any(), any(), any());
    assertThat(saved().revision().commit()).isEqualTo(later);
  }

  @Test
  void triggersUseIndependentMergeFiltersAndShareTheSuccessfulRevision() throws Exception {
    final DeploymentSettingsDbo combined = plan.toBuilder().onMerge(true)
        .cronAlways(true).manualOnlyNew(true).build();
    final BoardDeployment runner = new BoardDeployment(boards, hooks, settings, git, checkout,
        receipts(), command, logs);
    hooks.save(board, new BoardHookSettingsDbo(Map.of(), combined));
    runner.run(board, combined, clock, DeploymentTrigger.merged("other", first));
    verifyNoInteractions(git, command);
    runner.run(board, combined, clock, DeploymentTrigger.merged("test", first));
    assertThat(saved().revision().commit()).isEqualTo(first);
    assertThat(runner.run(board, combined, clock, DeploymentTrigger.MANUAL))
        .contains(new Result("No new tickets merged since the last deployment.", true));
    runner.run(board, combined, clock, DeploymentTrigger.CRON);
    verify(command, times(2)).run(eq(board), any(), any(), any(), any());
    tip = later;
    runner.run(board, combined, clock, DeploymentTrigger.MANUAL);
    runner.run(board, combined, clock, DeploymentTrigger.merged("test", later));
    assertThat(saved().revision().commit()).isEqualTo(later);
    verify(command, times(3)).run(eq(board), any(), any(), any(), any());
  }

  @Test
  void pinsTenMinuteBuildAndPicksUpMergeOnNextCheckAfterRestart() throws Exception {
    final ManualTestHookSuccessDbo pinned = new ManualTestHookSuccessDbo("test", first);
    receipts().record(board, "test", first);
    doAnswer(call -> {
      tip = later;
      now = now.plusSeconds(600);
      return null;
    }).when(command).run(eq(board), eq(plan), eq(pinned), any(), any());
    assertThat(check())
        .contains(new Result("Deployed test (aaaaaaaaaa.) at 2026-12-01 10:10:00 UTC", true));
    assertThat(receipts().deployment(board, "test"))
        .contains(new DeploymentSuccessDbo(pinned, "2026-12-01T10:10:00Z"));
    assertThat(receipts().deployment(board, "other")).isEmpty();
    check();
    check();
    assertThat(saved().revision().commit()).isEqualTo(later);
    verify(checkout).checkout(eq(source), eq(first), any());
    verify(checkout).checkout(eq(source), eq(later), any());
    verify(command, times(2)).run(eq(board), eq(plan), any(), any(), any());
    assertThat(receipts().latest(board, "test")).contains(pinned);
    assertThat(logs.latestFailure(board)).isEmpty();
  }

  @Test
  void unchangedHeadAndDirectCommitsAreSkippedAndFailuresRetryWithoutAnotherMerge()
      throws Exception {
    check();
    final DeploymentSuccessDbo baseline = saved();
    check();
    tip = later;
    when(checkout.hasMerge(source, first, later)).thenReturn(false, true);
    check();
    verify(command).run(eq(board), any(), any(), any(), any());
    doThrow(new DeploymentFailure("Deployment exited with status 17.")).doNothing()
        .when(command).run(eq(board), any(), any(), any(), any());
    assertThat(check().orElseThrow().successful()).isFalse();
    assertThat(saved()).isEqualTo(baseline);
    final DeploymentProblemDbo problem = logs.latestFailure(board).orElseThrow();
    assertThat(problem.reason()).contains("17");
    assertThat(source.resolveSibling("runs/one/deployments").resolve(problem.logName()))
        .hasContent(now + " test " + later + System.lineSeparator());
    check();
    assertThat(saved().revision().commit()).isEqualTo(later);
    verify(command, times(3)).run(eq(board), any(), any(), any(), any());
  }

  private DeploymentSuccessDbo saved() throws IOException {
    return receipts().deployment(board, "test").orElseThrow();
  }

  private ManualTestHookSuccesses receipts() {
    return new ManualTestHookSuccesses(boards, yaml, event -> {});
  }

  private Optional<Result> check() {
    return new BoardDeployment(boards, createHookSettings(boards), settings, git, checkout,
        receipts(), command, logs).run(board, plan, clock, DeploymentTrigger.CRON);
  }
}
