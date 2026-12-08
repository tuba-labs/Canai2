package org.tubalabs.canai.http;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.containsString;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.redirectedUrl;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.tubalabs.canai.app.board.data.BoardMemoryManager;
import org.tubalabs.canai.app.board.registration.BoardBaseDbo;
import org.tubalabs.canai.app.board.registration.BoardBaseService;
import org.tubalabs.canai.app.startup.StartupChecks;
import org.tubalabs.canai.board.memories.MemoryDbo;
import org.tubalabs.canai.board.memories.MemoryProposal;
import org.tubalabs.canai.board.memories.MemoryService;

@SpringBootTest
@AutoConfigureMockMvc
class MemoryControllerTest {
  private static final String MEMORIES = "/r/team/memories";
  @TempDir
  static Path runtime;
  @MockitoBean
  StartupChecks startup;

  @DynamicPropertySource
  static void properties(DynamicPropertyRegistry properties) {
    properties.add("CANAI_RUNTIME_DIR", runtime::toString);
  }

  @Test
  void warnsAboutOverwritingAndKeepsSavedCategoriesForAConflictingProposal(
      @Autowired MockMvc mvc, @Autowired BoardBaseService boards,
      @Autowired BoardMemoryManager memories) throws Exception {
    when(startup.ready()).thenReturn(true);
    final Path checkout = Files.createDirectories(runtime.resolve("boards/team/checkout"));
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

    mvc.perform(get("/r/team/")).andExpect(status().isOk())
        .andExpect(content().string(containsString("href=\"" + MEMORIES + "\"")));
    mvc.perform(get(MEMORIES)).andExpect(status().isOk())
        .andExpect(content().string(containsString("✓ Fact")));
    final MvcResult review = mvc.perform(get(MEMORIES + "/proposals")).andExpect(status().isOk())
        .andExpect(content().string(containsString("Replace and Merge overwrite")))
        .andExpect(content().string(containsString("X, Y, Z")))
        .andExpect(content().string(containsString("Saving the text uses the saved categories.")))
        .andExpect(content().string(containsString("Summary visible to the AI.")))
        .andReturn();
    final MockHttpSession session = (MockHttpSession) review.getRequest().getSession(false);
    mvc.perform(post(MEMORIES + "/proposals/" + id + "/accept").session(session)
        .param("token", FormToken.forSession(session)).param("mode", "REPLACE")
        .param("revision", saved.revision()))
        .andExpect(redirectedUrl(MEMORIES + "/proposals"));
    assertThat(catalog.find("setup.md")).contains(MemoryDbo.draft("setup.md", saved.category(),
        proposed));
    mvc.perform(get(MEMORIES + "/proposals")).andExpect(status().isOk())
        .andExpect(content().string(containsString("No pending proposals.")));
  }

  @Test
  void createsTheFirstMemoryAndPreservesADraftOnAFilenameConflict(@Autowired MockMvc mvc)
      throws Exception {
    final String library = "/r/empty/memories";
    final String newMemory = library + "/new";
    final Path checkout = Files.createDirectories(runtime.resolve("boards/empty/checkout"));
    Files.writeString(checkout.getParent().resolve("settings.yml"), """
        id: empty
        name: Empty board
        gitPath: fixture
        """);
    mvc.perform(get(library)).andExpect(status().isOk())
        .andExpect(content().string(containsString("href=\"" + newMemory + "\"")));
    final MvcResult form = mvc.perform(get(newMemory)).andExpect(status().isOk())
        .andExpect(content().string(containsString("Create memory"))).andReturn();
    final String html = form.getResponse().getContentAsString();
    assertThat(html).contains("class=\"board-back-link\" href=\"/r/empty/\"");
    assertThat(html.indexOf("class=\"board-back-link\"")).isLessThan(html.indexOf("<h1>Memories"));
    final MockHttpSession session = (MockHttpSession) form.getRequest().getSession(false);
    final String token = FormToken.forSession(session);
    mvc.perform(post(newMemory).session(session).param("token", token)
        .param("memory", "field-notes.md").param("categories", " Tools, Build ")
        .param("body", "Run verification before publishing."))
        .andExpect(redirectedUrl(library + "?memory=field-notes.md"));
    final Path saved = checkout.resolve(".canai/memories/field-notes.md");
    assertThat(saved).hasContent("Tools, Build\nRun verification before publishing.");
    mvc.perform(get(library).param("memory", "field-notes.md")).andExpect(status().isOk())
        .andExpect(content().string(containsString("Run verification before publishing.")))
        .andExpect(content().string(containsString("✓ Fact")));
    mvc.perform(post(newMemory).session(session).param("token", token)
        .param("memory", "field-notes.md").param("body", "Second draft."))
        .andExpect(status().isConflict())
        .andExpect(content().string(containsString("A memory with that filename is already saved.")))
        .andExpect(content().string(containsString("Second draft.")));
    assertThat(saved).hasContent("Tools, Build\nRun verification before publishing.");
  }
}
