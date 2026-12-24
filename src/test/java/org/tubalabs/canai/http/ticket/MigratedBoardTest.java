package org.tubalabs.canai.http.ticket;

import static org.hamcrest.Matchers.containsString;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.OffsetDateTime;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.tubalabs.canai.app.startup.StartupChecks;
import org.tubalabs.canai.board.ticket.TicketDbo;
import org.tubalabs.canai.board.ticket.TicketDraft;
import org.tubalabs.canai.board.ticket.TicketId;
import org.tubalabs.canai.board.ticket.TicketPriority;
import org.tubalabs.canai.board.ticket.persistence.files.TicketMigration;
import org.tubalabs.canai.board.ticket.persistence.files.TicketYaml;
import org.tubalabs.canai.integration.ai.EngineChoice;
import org.tubalabs.canai.integration.git.GitCheckout;

@Tag("automated-integration")
@SpringBootTest
@DirtiesContext
@AutoConfigureMockMvc
class MigratedBoardTest {
  private static final TicketId ID = new TicketId("CA-261224-ABC234");
  @TempDir
  static Path runtime;
  @MockitoBean
  StartupChecks startup;
  @MockitoBean
  GitCheckout git;

  @DynamicPropertySource
  static void migrateBeforeStartup(DynamicPropertyRegistry properties) throws IOException {
    properties.add("CANAI_RUNTIME_DIR", runtime::toString);
    properties.add("CODEX_HOME", () -> runtime.resolve("codex-home").toString());
    final Path registration = Files.createDirectories(runtime.resolve("boards/migrated"));
    Files.writeString(registration.resolve("settings.yml"), """
        id: migrated
        name: Migrated
        gitPath: https://example.com/migrated.git
        """);
    Files.createDirectory(registration.resolve("checkout"));
    final Path board = Files.createDirectory(registration.resolve("board"));
    final Path dir = Files.createDirectories(board.resolve(".canai/tickets").resolve(ID.value()));
    final EngineChoice engine = new EngineChoice("codex", null, null);
    final TicketDbo ticket = new TicketDraft("Migrated title", "Preserved description",
        TicketPriority.HIGH, false, engine, engine).allocate(ID,
        OffsetDateTime.parse("2026-12-24T12:00:00Z"));
    Files.write(dir.resolve("ticket.yml"), TicketYaml.bytes(ticket.metadata()));
    Files.writeString(dir.resolve("description.md"), ticket.text());
    new TicketMigration(board).run("migrate");
    Files.move(registration.resolve(".board-ticket-backup"), runtime.resolve("offline"));
  }

  @Test
  void servesMigratedTicketWithoutBackup(@Autowired MockMvc mvc) throws Exception {
    when(startup.ready()).thenReturn(true);
    mvc.perform(get("/r/migrated/tickets/" + ID)).andExpect(status().isOk())
        .andExpect(content().string(containsString("Migrated title")))
        .andExpect(content().string(containsString("Preserved description")));
  }
}
