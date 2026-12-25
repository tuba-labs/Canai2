package org.tubalabs.canai.app.ticket.execution;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.RETURNS_SELF;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.mockConstruction;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;
import static org.mockito.Mockito.withSettings;
import static org.tubalabs.canai.board.hooks.TicketHook.BEGIN_MANUAL_TEST;

import java.io.IOException;
import java.io.OutputStream;
import java.nio.file.Path;
import java.time.Duration;
import java.time.OffsetDateTime;
import java.util.Map;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.mockito.MockedConstruction;
import org.tubalabs.canai.app.board.registration.BoardBaseDbo;
import org.tubalabs.canai.app.notification.OperationalAlerts;
import org.tubalabs.canai.app.runtime.CanaiRuntimeDirectory;
import org.tubalabs.canai.app.settings.BoardHookSettings;
import org.tubalabs.canai.app.settings.BoardSettingsManager;
import org.tubalabs.canai.app.settings.HookProblems;
import org.tubalabs.canai.app.ticket.execution.TicketStageHooks.Outcome;
import org.tubalabs.canai.board.hooks.BoardHookSettingsDbo;
import org.tubalabs.canai.board.hooks.BoardHookSettingsDbo.Hook;
import org.tubalabs.canai.board.hooks.DeploymentSettingsDbo;
import org.tubalabs.canai.board.hooks.DeploymentSettingsDbo.Mode;
import org.tubalabs.canai.board.hooks.TicketHook;
import org.tubalabs.canai.board.ticket.TicketId;
import org.tubalabs.canai.board.ticket.persistence.TicketGitRepoStorage;
import org.tubalabs.canai.board.ticket.persistence.TicketTimeLog;
import org.tubalabs.canai.integration.ai.prompts.PromptWork;

class TicketStageHooksTest {
  @TempDir
  Path directory;
  private final BoardBaseDbo board = new BoardBaseDbo("demo", "Demo", "local", null);
  private final BoardHookSettings commands = mock(BoardHookSettings.class);
  private final OperationalAlerts alerts = mock(OperationalAlerts.class);
  private final HookProblems problems = mock(HookProblems.class);
  private final TicketExecution execution = mock(TicketExecution.class);
  private final Process process = mock(Process.class);
  private TicketStageHooks hooks;

  @BeforeEach
  void prepare() throws IOException {
    final BoardSettingsManager settings = mock(BoardSettingsManager.class);
    when(settings.hookTimeout()).thenReturn(Duration.ofSeconds(5));
    final TicketGitRepoStorage store = mock(TicketGitRepoStorage.class);
    final TicketTimeLog clock = mock(TicketTimeLog.class);
    when(clock.now()).thenReturn(OffsetDateTime.parse("2026-12-20T10:00:00Z"));
    when(store.timeLog()).thenReturn(clock);
    when(execution.store()).thenReturn(store);
    when(execution.board()).thenReturn(board);
    when(execution.id()).thenReturn(new TicketId("CA-261220-ABC234"));
    when(execution.owned(any())).thenReturn(Map.of());
    when(process.getOutputStream()).thenReturn(OutputStream.nullOutputStream());
    hooks = new TicketStageHooks(commands, settings,
        new CanaiRuntimeDirectory("", directory.toString()), problems, alerts);
    when(commands.load(board)).thenReturn(new BoardHookSettingsDbo(
        Map.of(BEGIN_MANUAL_TEST, new Hook(true, "fixture"))));
  }

  @Test
  void skipsMissingAndDisabledCommandsWithoutClaimingTheInvocation() throws Exception {
    when(commands.load(board)).thenReturn(new BoardHookSettingsDbo(Map.of()),
        new BoardHookSettingsDbo(Map.of(BEGIN_MANUAL_TEST, new Hook(false, "fixture"))),
        new BoardHookSettingsDbo(Map.of(BEGIN_MANUAL_TEST, new Hook(true, "queue"))));
    when(process.waitFor(5, TimeUnit.SECONDS)).thenReturn(true);
    when(process.exitValue()).thenReturn(0);
    assertThat(run()).isEqualTo(Outcome.SKIPPED);
    assertThat(run()).isEqualTo(Outcome.SKIPPED);
    assertThat(run()).isEqualTo(Outcome.SUCCEEDED);
    assertThat(run()).isEqualTo(Outcome.SKIPPED);
    verify(alerts).hookStarted(board, execution.id(), BEGIN_MANUAL_TEST);
    verify(process).waitFor(5, TimeUnit.SECONDS);
    verifyNoInteractions(problems);
  }

  @Test
  void scheduledDeploymentOnlySuspendsTheImmediateManualTestHook() throws Exception {
    final Hook hook = new Hook(true, "fixture");
    final BoardHookSettingsDbo configured = new BoardHookSettingsDbo(
        Map.of(BEGIN_MANUAL_TEST, hook, TicketHook.END_DESIGN, hook),
        new DeploymentSettingsDbo(Mode.DAILY, 1, "02:02", 60, "publish"));
    when(commands.load(board)).thenReturn(configured, configured.toBuilder()
        .deployment(DeploymentSettingsDbo.OFF.toBuilder().onMerge(true).command("publish").build())
        .build());
    assertThat(run()).isEqualTo(Outcome.SKIPPED);
    assertThat(run()).isEqualTo(Outcome.SKIPPED);
    verifyNoInteractions(process);
    when(process.waitFor(5, TimeUnit.SECONDS)).thenReturn(true);
    assertThat(run(TicketHook.END_DESIGN)).isEqualTo(Outcome.SUCCEEDED);
    when(commands.load(board)).thenReturn(configured.toBuilder()
        .deployment(DeploymentSettingsDbo.OFF).build());
    assertThat(run()).isEqualTo(Outcome.SUCCEEDED);
    verifyNoInteractions(problems);
  }

  @Test
  void skipsMigratedDeploymentBeforeStartingAnyCommand() {
    when(commands.replaced(board, "fixture")).thenReturn(true);
    assertThat(run()).isEqualTo(Outcome.SKIPPED);
    verifyNoInteractions(problems, process, alerts);
  }

  @Test
  void failedLaunchDoesNotNotify() {
    try (final MockedConstruction<ProcessBuilder> builders = mockConstruction(ProcessBuilder.class,
        withSettings().defaultAnswer(RETURNS_SELF),
        (builder, context) -> when(builder.start()).thenThrow(new IOException("missing")))) {
      assertThat(hooks.run(execution, BEGIN_MANUAL_TEST, 3, directory, PromptWork.empty()))
          .isEqualTo(Outcome.FAILED);
      assertThat(builders.constructed()).hasSize(1);
      verifyNoInteractions(alerts);
    }
  }

  @Test
  void failureLogCannotEstablishSuccessOnResume() throws Exception {
    when(process.waitFor(5, TimeUnit.SECONDS)).thenReturn(true);
    when(process.exitValue()).thenReturn(17);
    assertThat(run()).isEqualTo(Outcome.FAILED);
    assertThat(run()).isEqualTo(Outcome.SKIPPED);
    verify(alerts).hookStarted(board, execution.id(), BEGIN_MANUAL_TEST);
    verify(problems).record(eq(board), any());
  }

  @Test
  void timeoutIsNotSuccessEvenIfTheProcessExitsDuringCleanup() {
    assertThat(run()).isEqualTo(Outcome.FAILED);
    verify(problems).record(eq(board), any());
  }

  @Test
  void restoresInterruptionAndReportsFailure() throws Exception {
    when(process.waitFor(5, TimeUnit.SECONDS)).thenThrow(new InterruptedException());
    try {
      assertThat(run()).isEqualTo(Outcome.FAILED);
      assertThat(Thread.currentThread().isInterrupted()).isTrue();
    } finally {
      Thread.interrupted();
    }
    verify(problems).record(eq(board), any());
  }

  private Outcome run() {
    return run(BEGIN_MANUAL_TEST);
  }

  private Outcome run(TicketHook stage) {
    try (final MockedConstruction<ProcessBuilder> builders = mockConstruction(ProcessBuilder.class,
        withSettings().defaultAnswer(RETURNS_SELF),
        (builder, context) -> when(builder.start()).thenReturn(process))) {
      return hooks.run(execution, stage, 3, directory, PromptWork.empty());
    }
  }
}
