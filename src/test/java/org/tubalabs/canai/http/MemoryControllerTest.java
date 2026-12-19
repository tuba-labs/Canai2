package org.tubalabs.canai.http;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.redirectedUrl;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.tubalabs.canai.app.board.data.BoardMemoryManager;
import org.tubalabs.canai.app.board.registration.BoardBaseDbo;
import org.tubalabs.canai.app.board.registration.BoardBaseService;
import org.tubalabs.canai.app.restart.RestartAdmission;
import org.tubalabs.canai.app.startup.StartupChecks;
import org.tubalabs.canai.board.memories.MemoryDbo;
import org.tubalabs.canai.board.memories.MemoryProposal;
import org.tubalabs.canai.board.memories.MemoryService;
import org.tubalabs.canai.integration.git.GitCheckout;

@Tag("automated-integration")
@SpringBootTest
@AutoConfigureMockMvc
class MemoryControllerTest {
  private static final String PROPOSALS = "/r/team/knowledge/proposals";
  @TempDir
  static Path runtime;
  @MockitoBean
  StartupChecks startup;
  @MockitoBean
  GitCheckout git;

  @DynamicPropertySource
  static void properties(DynamicPropertyRegistry properties) {
    properties.add("CANAI_RUNTIME_DIR", runtime::toString);
  }

  @Test
  @DirtiesContext
  void acceptsMemoryProposalWhileRestartWaitsForTickets(
      @Autowired MockMvc mvc, @Autowired BoardBaseService boards,
      @Autowired BoardMemoryManager memories, @Autowired RestartAdmission admission)
      throws Exception {
    when(startup.ready()).thenReturn(true);
    final Path checkout = Files.createDirectories(runtime.resolve("boards/team/checkout"));
    Files.createDirectories(checkout.resolveSibling("board"));
    Files.writeString(checkout.getParent().resolve("settings.yml"), """
        id: team
        name: Team
        gitPath: fixture
        """);
    final BoardBaseDbo board = boards.find("team").orElseThrow();
    final MemoryService catalog = memories.forBoard(board);
    final MemoryDbo saved = MemoryDbo.draft("setup.md", List.of("X", "Y", "Z"), "Original text.");
    catalog.saveMemory(saved);
    final String proposed = "Summary visible to the AI.\n" + "details ".repeat(26);
    final UUID id = memories.suggestionsForBoard(board).submit(
        new MemoryProposal.Create("setup.md", List.of("X"), proposed), Optional.empty());

    final MockHttpSession session = new MockHttpSession();
    try (final RestartAdmission.Permit worker = admission.worker().orElseThrow()) {
      admission.request();
      mvc.perform(post(PROPOSALS + "/" + id + "/accept").session(session)
          .param("token", FormToken.forSession(session)).param("mode", "REPLACE")
          .param("revision", saved.revision()))
          .andExpect(redirectedUrl(PROPOSALS));
    }
    assertThat(catalog.find("setup.md")).contains(MemoryDbo.draft("setup.md", saved.category(),
        proposed));
  }
}
