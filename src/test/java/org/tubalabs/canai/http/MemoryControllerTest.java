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
import org.tubalabs.canai.app.board.data.BoardTicketManager;
import org.tubalabs.canai.app.board.registration.BoardBaseDbo;
import org.tubalabs.canai.app.board.registration.BoardBaseService;
import org.tubalabs.canai.app.startup.StartupChecks;
import org.tubalabs.canai.board.memories.MemoryDbo;
import org.tubalabs.canai.board.memories.MemoryProposal;
import org.tubalabs.canai.board.memories.MemoryService;
import org.tubalabs.canai.board.memories.MemorySuggestionService;
import org.tubalabs.canai.board.ticket.TicketDbo;
import org.tubalabs.canai.board.ticket.TicketDraft;
import org.tubalabs.canai.board.ticket.TicketId;
import org.tubalabs.canai.board.ticket.TicketPriority;
import org.tubalabs.canai.board.ticket.TicketService;
import org.tubalabs.canai.board.ticket.boardstate.TicketStatus;
import org.tubalabs.canai.integration.ai.EngineChoice;

@SpringBootTest
@AutoConfigureMockMvc
class MemoryControllerTest {
  @MockitoBean
  org.tubalabs.canai.integration.git.GitCheckout git;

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
  void reviewsIndividualProposalsInlineAndRetainsTheHistoryAfterArchive(@Autowired MockMvc mvc,
      @Autowired BoardBaseService boards, @Autowired BoardMemoryManager memories,
      @Autowired BoardTicketManager manager) throws Exception {
    when(startup.ready()).thenReturn(true);
    final Path checkout = Files.createDirectories(runtime.resolve("boards/review/checkout"));
    Files.createDirectories(checkout.resolveSibling("board"));
    Files.writeString(checkout.getParent().resolve("settings.yml"), """
        id: review
        name: Review
        gitPath: fixture
        """);
    final BoardBaseDbo board = boards.find("review").orElseThrow();
    final TicketService tickets = manager.forBoard(board).tickets();
    final EngineChoice engine = new EngineChoice("codex", null, null);
    final TicketDbo draft = tickets.createTicket(new TicketDraft("Filters", "",
        TicketPriority.MEDIUM, false, engine, engine));
    final TicketDbo test = tickets.saveTicket(draft.toBuilder().status(TicketStatus.TEST).build());
    final Optional<TicketId> origin = Optional.of(test.id());
    final MemorySuggestionService suggestions = memories.suggestionsForBoard(board);
    final MemoryDbo saved = MemoryDbo.draft("filters.md", List.of("UI"), "Existing text.");
    memories.forBoard(board).saveMemory(saved);
    final UUID reject = suggestions.submit(new MemoryProposal.Create("notes.md", List.of(),
        "One-off note."), origin);
    final UUID accept = suggestions.submit(new MemoryProposal.Update("filters.md",
        List.of("UX"), List.of(), "Proposed <filter> rule."), origin);
    final String detail = "/r/review/tickets/" + test.id();
    final String library = "/r/review/memories";
    final String actions = library + "/proposals/";
    final MockHttpSession session = new MockHttpSession();
    final String token = FormToken.forSession(session);
    final String html = mvc.perform(get(detail).session(session)).andExpect(status().isOk())
        .andReturn().getResponse().getContentAsString();
    assertThat(html).contains("Reviewed memories 0/2", "One-off note.", "Existing text.",
        "Proposed &lt;filter&gt; rule.", "memory-body-" + reject, "memory-body-" + accept,
        "action=\"" + actions + accept + "/accept\"", "name=\"ticket\"");
    mvc.perform(post(actions + accept + "/accept").session(session)
        .param("token", token).param("ticket", test.id().value()).param("mode", "MERGE")
        .param("revision", saved.revision()).param("body", "Edited rule."))
        .andExpect(redirectedUrl(detail + "#memory-proposals"));
    mvc.perform(get("/r/review/")).andExpect(status().isOk())
        .andExpect(content().string(containsString("Reviewed memories 1/2")));
    mvc.perform(post(actions + reject + "/reject").session(session)
        .param("token", token).param("ticket", test.id().value()))
        .andExpect(redirectedUrl(detail + "#memory-proposals"));
    mvc.perform(get(detail)).andExpect(content().string(containsString("Reviewed memories 2/2")));
    assertThat(memories.forBoard(board).find("notes.md")).isEmpty();
    assertThat(memories.forBoard(board).find("filters.md").orElseThrow().memory())
        .isEqualTo("Edited rule.");
    tickets.saveTicket(test.toBuilder().status(TicketStatus.DONE).build());
    final String history = mvc.perform(get(library + "/history")).andExpect(status().isOk())
        .andReturn().getResponse().getContentAsString();
    assertThat(history).contains("Accepted", "Rejected", "One-off note.", detail,
        "Proposed &lt;filter&gt; rule.", "Edited rule.", "<time", "Add categories · UX")
        .doesNotContain("data-memory-editor");
  }

  @Test
  void createsTheFirstMemoryAndPreservesADraftOnAFilenameConflict(@Autowired MockMvc mvc)
      throws Exception {
    final String library = "/r/empty/memories";
    final String newMemory = library + "/new";
    final Path checkout = Files.createDirectories(runtime.resolve("boards/empty/checkout"));
    Files.createDirectories(checkout.resolveSibling("board"));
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
    final Path saved = checkout.resolveSibling("board")
        .resolve(".canai/memories/field-notes.md");
    assertThat(Files.readString(saved))
        .endsWith("Tools, Build\nRun verification before publishing.");
    mvc.perform(get(library).param("memory", "field-notes.md")).andExpect(status().isOk())
        .andExpect(content().string(containsString("Run verification before publishing.")))
        .andExpect(content().string(containsString("✓ Fact")));
    mvc.perform(post(newMemory).session(session).param("token", token)
        .param("memory", "field-notes.md").param("body", "Second draft."))
        .andExpect(status().isConflict())
        .andExpect(content().string(containsString("A memory with that filename is already saved.")))
        .andExpect(content().string(containsString("Second draft.")));
    assertThat(Files.readString(saved))
        .endsWith("Tools, Build\nRun verification before publishing.");
  }
}
