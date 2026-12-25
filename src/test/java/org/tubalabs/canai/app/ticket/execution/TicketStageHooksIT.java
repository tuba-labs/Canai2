package org.tubalabs.canai.app.ticket.execution;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.tubalabs.canai.app.board.registration.BoardRegistrationFixture.registrations;
import static org.tubalabs.canai.app.settings.BoardSettingsFixture.createHookSettings;
import static org.tubalabs.canai.app.settings.BoardSettingsFixture.createSettings;
import static org.tubalabs.canai.app.settings.BoardSettingsFixture.hookProblems;

import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledOnOs;
import org.junit.jupiter.api.condition.OS;
import org.junit.jupiter.api.io.TempDir;
import org.tubalabs.canai.app.board.registration.BoardBaseDbo;
import org.tubalabs.canai.app.board.registration.BoardBaseService;
import org.tubalabs.canai.app.notification.OperationalAlerts;
import org.tubalabs.canai.app.runtime.CanaiRuntimeDirectory;
import org.tubalabs.canai.app.settings.BoardHookSettings;
import org.tubalabs.canai.app.settings.BoardSettingsManager;
import org.tubalabs.canai.board.BoardSettingsDbo;
import org.tubalabs.canai.board.hooks.BoardHookSettingsDbo;
import org.tubalabs.canai.board.hooks.BoardHookSettingsDbo.Hook;
import org.tubalabs.canai.board.hooks.TicketHook;
import org.tubalabs.canai.board.ticket.TicketDbo;
import org.tubalabs.canai.board.ticket.TicketDraft;
import org.tubalabs.canai.board.ticket.TicketPriority;
import org.tubalabs.canai.board.ticket.boardstate.TicketStatus;
import org.tubalabs.canai.board.ticket.history.ManualHookDbo;
import org.tubalabs.canai.board.ticket.persistence.TicketGitRepoStorage;
import org.tubalabs.canai.board.ticket.work.TicketLeaseDbo;
import org.tubalabs.canai.integration.ai.EngineChoice;
import org.tubalabs.canai.integration.ai.HarnessRegistry;
import org.tubalabs.canai.integration.ai.preparation.Preparation.Phase;
import org.tubalabs.canai.integration.ai.prompts.PromptWork;
import org.tubalabs.canai.tools.IdGenerator;

@Tag("manual-integration")
@EnabledOnOs(OS.WINDOWS)
class TicketStageHooksIT {
  @TempDir
  Path directory;

  @Test
  void repairBuildMustPassTheConfiguredLocalCheck() throws Exception {
    final CanaiRuntimeDirectory runtime = new CanaiRuntimeDirectory(directory.toString(), "");
    final BoardBaseService boards = registrations(runtime);
    final BoardBaseDbo board = new BoardBaseDbo("fixture", "Fixture", "local", null);
    final Path checkout = Files.createDirectories(boards.checkoutDirectory(board));
    final EngineChoice engine = new EngineChoice("fixture", null, null);
    final TicketGitRepoStorage tickets = new TicketGitRepoStorage(checkout, new IdGenerator(),
        Clock.systemUTC(), () -> BoardSettingsDbo.builder().build());
    final BoardHookSettings commands = createHookSettings(boards);
    final OperationalAlerts alerts = mock(OperationalAlerts.class);
    final TicketStageHooks hooks = new TicketStageHooks(commands,
        createSettings(runtime, boards, new HarnessRegistry(List.of())), runtime,
        hookProblems(runtime), alerts);
    final Hook verifier = new Hook(true, "cmd.exe /c if not exist checked.txt exit 19");
    commands.save(board, new BoardHookSettingsDbo(Map.of(TicketHook.VERIFY_REPAIR, verifier)));
    for (final boolean passes : List.of(false, true)) {
      final TicketDbo ticket = tickets.tickets().createTicket(new TicketDraft("Repair", "",
          TicketPriority.MEDIUM, true, engine, engine));
      final TicketLeaseDbo lease = tickets.leases()
          .claim(ticket.metadata(), UUID.randomUUID(), Instant.now()).orElseThrow();
      final TicketExecution execution = new TicketExecution(board, tickets, lease);
      if (passes) {
        Files.writeString(checkout.resolve("checked.txt"), "valid");
        hooks.verifyRepair(execution, verifier, PromptWork.empty(), checkout);
      } else {
        assertThatThrownBy(() ->
            hooks.verifyRepair(execution, verifier, PromptWork.empty(), checkout))
            .isInstanceOf(RepairStopped.class).hasMessageContaining("status 19");
      }
      verify(alerts).hookStarted(board, ticket.id(), TicketHook.VERIFY_REPAIR);
      tickets.leases().release(lease);
    }
    assertThat(hookProblems(runtime).list(board)).hasSize(1);
  }

  @Test
  void acceptsAQueuedRequestOnceWithoutWaitingForDownstreamWork() throws Exception {
    final CanaiRuntimeDirectory runtime = new CanaiRuntimeDirectory(directory.toString(), "");
    final BoardBaseService boards = registrations(runtime);
    final BoardBaseDbo board = new BoardBaseDbo("fixture", "Fixture", "local", null);
    final Path checkout = Files.createDirectories(boards.sourceCheckoutDirectory(board));
    final EngineChoice engine = new EngineChoice("fixture", null, null);
    final TicketGitRepoStorage tickets = new TicketGitRepoStorage(checkout, new IdGenerator(),
        Clock.systemUTC(), () -> BoardSettingsDbo.builder().build());
    final TicketDbo ticket = tickets.tickets().createTicket(new TicketDraft("Queue", "",
        TicketPriority.MEDIUM, true, engine, engine));
    final TicketLeaseDbo lease = tickets.leases()
        .claim(ticket.metadata(), UUID.randomUUID(), Instant.now()).orElseThrow();
    final TicketExecution execution = new TicketExecution(board, tickets, lease);
    final BoardHookSettings commands = createHookSettings(boards);
    commands.save(board, new BoardHookSettingsDbo(Map.of(TicketHook.BEGIN_MANUAL_TEST,
        new Hook(true, "cmd.exe /c echo queued>>requests.txt"))));
    final OperationalAlerts alerts = mock(OperationalAlerts.class);
    final TicketStageHooks hooks = new TicketStageHooks(commands,
        createSettings(runtime, boards, new HarnessRegistry(List.of())), runtime,
        hookProblems(runtime), alerts);

    final TicketDbo arrived = tickets.tickets().saveTicket(
        ticket.toBuilder().status(TicketStatus.TEST).ready(false).build());
    assertThat(hooks.run(execution, TicketHook.BEGIN_MANUAL_TEST, arrived.version(), checkout,
        PromptWork.empty())).isEqualTo(TicketStageHooks.Outcome.SUCCEEDED);
    assertThat(hooks.run(execution, TicketHook.BEGIN_MANUAL_TEST, arrived.version(), checkout,
        PromptWork.empty())).isEqualTo(TicketStageHooks.Outcome.SKIPPED);
    verify(alerts).hookStarted(board, ticket.id(), TicketHook.BEGIN_MANUAL_TEST);
    assertThat(tickets.manualHooks().list(ticket.id())).singleElement().satisfies(timing -> {
      assertThat(timing.id()).isEqualTo(tickets.timeLog().history(ticket.id()).getLast().id());
      assertThat(timing.outcome()).isEqualTo(ManualHookDbo.Outcome.SUCCEEDED);
      assertThat(timing.started().orElseThrow()).isBeforeOrEqualTo(timing.finished().orElseThrow());
    });
    assertThat(Files.readAllLines(checkout.resolve("requests.txt"))).containsExactly("queued");
    assertThat(hookProblems(runtime).list(board)).isEmpty();
  }

  @Test
  void timesOutAStageCommandAndReturnsToTheWorker() throws Exception {
    final CanaiRuntimeDirectory runtime = new CanaiRuntimeDirectory(directory.toString(), "");
    final BoardBaseService boards = registrations(runtime);
    final BoardBaseDbo board = new BoardBaseDbo("fixture", "Fixture", "local", null);
    final Path checkout = Files.createDirectories(boards.checkoutDirectory(board));
    final EngineChoice engine = new EngineChoice("fixture", null, null);
    final TicketGitRepoStorage tickets = new TicketGitRepoStorage(checkout, new IdGenerator(),
        Clock.systemUTC(), () -> BoardSettingsDbo.builder().build());
    final TicketDbo ticket = tickets.tickets().createTicket(new TicketDraft("Ticket", "",
        TicketPriority.MEDIUM, true, engine, engine));
    final TicketLeaseDbo lease =
        tickets.leases().claim(ticket.metadata(), UUID.randomUUID(), Instant.now()).orElseThrow();
    Files.writeString(runtime.path().resolve("board-settings.yml"), "hookTimeoutSeconds: 1\n");
    final BoardSettingsManager settings = createSettings(runtime, boards,
        new HarnessRegistry(List.of()));
    final BoardHookSettings commands = createHookSettings(boards);
    commands.save(board, new BoardHookSettingsDbo(Map.of(TicketHook.BEGIN_DESIGN,
        new Hook(true, "powershell.exe -NoProfile -NonInteractive -Command "
            + "\"Start-Sleep -Seconds 15\""))));
    final OperationalAlerts alerts = mock(OperationalAlerts.class);
    final TicketStageHooks hooks = new TicketStageHooks(commands, settings, runtime,
        hookProblems(runtime), alerts);
    final Instant started = Instant.now();

    final TicketExecution execution = new TicketExecution(board, tickets, lease);
    assertThat(hooks.run(execution, TicketHook.BEGIN_DESIGN,
        ticket.version(), checkout, PromptWork.empty())).isEqualTo(TicketStageHooks.Outcome.FAILED);

    verify(alerts).hookStarted(board, ticket.id(), TicketHook.BEGIN_DESIGN);
    assertThat(execution.timer().snapshot("DESIGN", Optional.empty()).milliseconds()
        .get(Phase.SETUP)).isGreaterThanOrEqualTo(1000);
    assertThat(Duration.between(started, Instant.now())).isGreaterThanOrEqualTo(Duration.ofSeconds(1))
        .isLessThan(Duration.ofSeconds(8));
    final Path log = runtime.path().resolve("runs/fixture").resolve(ticket.id().value())
        .resolve("hooks/1-BEGIN_DESIGN.log");
    assertThat(log).exists();
    assertThat(hookProblems(runtime).list(board)).singleElement().satisfies(problem -> {
      assertThat(problem.ticketId()).isEqualTo(ticket.id());
      assertThat(problem.reason()).contains("Timed out");
    });
    commands.save(board, new BoardHookSettingsDbo(Map.of(TicketHook.BEGIN_RELEASE_CANDIDATE,
        new Hook(true, "cmd.exe /c exit 17"))));
    assertThat(hooks.run(new TicketExecution(board, tickets, lease),
        TicketHook.BEGIN_RELEASE_CANDIDATE, ticket.version(), checkout, PromptWork.empty()))
        .isEqualTo(TicketStageHooks.Outcome.FAILED);
    verify(alerts).hookStarted(board, ticket.id(), TicketHook.BEGIN_RELEASE_CANDIDATE);
    assertThat(hookProblems(runtime).list(board).getFirst().reason()).contains("status 17");
    assertThat(tickets.leases().current(ticket.id()).orElseThrow().child())
        .hasValueSatisfying(process -> assertThat(process.alive()).isFalse());
  }
}
