package org.tubalabs.canai.app;

import static org.assertj.core.api.Assertions.assertThat;

import com.fasterxml.jackson.dataformat.yaml.YAMLMapper;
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
import org.tubalabs.canai.board.BoardSettingsDbo;
import org.tubalabs.canai.board.hooks.BoardHookSettingsDbo;
import org.tubalabs.canai.board.hooks.BoardHookSettingsDbo.Hook;
import org.tubalabs.canai.board.hooks.TicketHook;
import org.tubalabs.canai.board.ticket.TicketDbo;
import org.tubalabs.canai.board.ticket.TicketDraft;
import org.tubalabs.canai.board.ticket.TicketPriority;
import org.tubalabs.canai.board.ticket.persistence.TicketGitRepoStorage;
import org.tubalabs.canai.board.ticket.work.TicketLeaseDbo;
import org.tubalabs.canai.integration.ai.EngineChoice;
import org.tubalabs.canai.integration.ai.HarnessRegistry;
import org.tubalabs.canai.integration.ai.prompts.PromptWork;
import org.tubalabs.canai.tools.IdGenerator;

@Tag("manual-integration")
@EnabledOnOs(OS.WINDOWS)
class TicketStageHooksIT {
  @TempDir
  Path directory;

  @Test
  void timesOutAStageCommandAndReturnsToTheWorker() throws Exception {
    final CanaiRuntimeDirectory runtime = new CanaiRuntimeDirectory(directory.toString(), "");
    final YAMLMapper yaml = new YamlConfiguration().yamlMapper();
    final BoardBaseStore boards = new BoardBaseStore(runtime, yaml);
    final YamlSettingsStore yamlSettings = new YamlSettingsStore(yaml);
    final BoardBaseDbo board = new BoardBaseDbo("fixture", "Fixture", "local", null);
    final Path checkout = Files.createDirectories(boards.checkoutDirectory(board));
    final EngineChoice engine = new EngineChoice("fixture", null, null);
    final TicketGitRepoStorage tickets = new TicketGitRepoStorage(checkout, new IdGenerator(),
        Clock.systemUTC(), () -> BoardSettingsDbo.builder().build());
    final TicketDbo ticket = tickets.tickets().createTicket(new TicketDraft("Ticket", "",
        TicketPriority.MEDIUM, true, engine, engine));
    final TicketLeaseDbo lease =
        tickets.leases().claim(ticket.metadata(), UUID.randomUUID(), Instant.now()).orElseThrow();
    yamlSettings.save(runtime.path().resolve("board-settings.yml"),
        BoardSettingsDbo.builder().hookTimeoutSeconds(Optional.of(1)).build());
    final BoardSettingsManager settings = new BoardSettingsManager(runtime, boards, yamlSettings,
        new BoardEngineSettings(new HarnessRegistry(List.of())));
    final BoardHookSettings commands = new BoardHookSettings(boards, yamlSettings);
    commands.save(board, new BoardHookSettingsDbo(Map.of(TicketHook.BEGIN_DESIGN,
        new Hook(true, "powershell.exe -NoProfile -NonInteractive -Command "
            + "\"Start-Sleep -Seconds 15\""))));
    final TicketStageHooks hooks = new TicketStageHooks(commands, settings, runtime);
    final Instant started = Instant.now();

    hooks.run(new TicketExecution(board, tickets, lease), TicketHook.BEGIN_DESIGN,
        ticket.version(), checkout, PromptWork.empty());

    assertThat(Duration.between(started, Instant.now())).isGreaterThanOrEqualTo(Duration.ofSeconds(1))
        .isLessThan(Duration.ofSeconds(8));
    final Path log = runtime.path().resolve("runs/fixture").resolve(ticket.id().value())
        .resolve("hooks/1-BEGIN_DESIGN.log");
    assertThat(log).exists();
    assertThat(tickets.leases().current(ticket.id()).orElseThrow().child())
        .hasValueSatisfying(process -> assertThat(process.alive()).isFalse());
  }
}
