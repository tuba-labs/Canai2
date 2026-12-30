package org.tubalabs.canai.http.knowledge;

import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;
import static org.hamcrest.Matchers.containsString;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.asyncDispatch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.flash;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.model;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.redirectedUrl;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.stream.IntStream;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.mockito.ArgumentCaptor;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.tubalabs.canai.app.board.data.BoardMcpAccess;
import org.tubalabs.canai.app.board.data.BoardMemoryManager;
import org.tubalabs.canai.app.board.data.BoardTicketManager;
import org.tubalabs.canai.app.board.registration.BoardBaseDbo;
import org.tubalabs.canai.app.board.registration.BoardBaseService;
import org.tubalabs.canai.app.jobs.BoardJob;
import org.tubalabs.canai.app.jobs.JobHistory;
import org.tubalabs.canai.app.notification.problems.ProblemChecks;
import org.tubalabs.canai.app.prompts.BoardPromptManager;
import org.tubalabs.canai.app.settings.BoardSettingsManager;
import org.tubalabs.canai.app.startup.StartupChecks;
import org.tubalabs.canai.board.BoardSettingsDbo;
import org.tubalabs.canai.board.categories.CategoryReview;
import org.tubalabs.canai.board.knowledge.KnowledgeChange;
import org.tubalabs.canai.board.knowledge.KnowledgeOrigin;
import org.tubalabs.canai.board.knowledge.KnowledgeVersion;
import org.tubalabs.canai.board.knowledge.LessonDbo;
import org.tubalabs.canai.board.knowledge.attachments.KnowledgeAttachments;
import org.tubalabs.canai.board.knowledge.usage.KnowledgeStatistics;
import org.tubalabs.canai.board.memories.CategoryConsolidation;
import org.tubalabs.canai.board.memories.LessonService;
import org.tubalabs.canai.board.memories.MemoryDbo;
import org.tubalabs.canai.board.memories.MemoryProposal;
import org.tubalabs.canai.board.memories.MemoryService;
import org.tubalabs.canai.board.memories.MemorySuggestionService;
import org.tubalabs.canai.board.ticket.TicketDbo;
import org.tubalabs.canai.board.ticket.TicketDraft;
import org.tubalabs.canai.board.ticket.TicketId;
import org.tubalabs.canai.board.ticket.TicketPriority;
import org.tubalabs.canai.board.ticket.TicketService;
import org.tubalabs.canai.board.ticket.attachments.TicketAttachmentReferences;
import org.tubalabs.canai.board.ticket.boardstate.TicketStatus;
import org.tubalabs.canai.board.ticket.persistence.TicketGitRepoStorage;
import org.tubalabs.canai.board.ticket.prompts.TicketPromptRequestDbo;
import org.tubalabs.canai.board.ticket.prompts.TicketPromptResponseDbo;
import org.tubalabs.canai.http.FormToken;
import org.tubalabs.canai.integration.ai.EngineChoice;
import org.tubalabs.canai.integration.ai.HarnessRequest;
import org.tubalabs.canai.integration.ai.HarnessResult;
import org.tubalabs.canai.integration.ai.HarnessRun;
import org.tubalabs.canai.integration.ai.codex.CodexHarness;
import org.tubalabs.canai.integration.ai.prompts.PromptInput;
import org.tubalabs.canai.integration.ai.prompts.PromptType;
import org.tubalabs.canai.integration.ai.prompts.RenderedPrompt;
import org.tubalabs.canai.integration.git.GitCheckout;
import org.tubalabs.canai.tools.CanaiDirectory;

@Tag("automated-integration")
@SpringBootTest
@DirtiesContext
@AutoConfigureMockMvc
class MemoryControllerTest {
  private static final String KNOWLEDGE = "/r/team/knowledge";
  private static final String READ_ONLY_SUMMARY = "id=\"knowledge-summary\"[^>]*readonly";
  @TempDir
  static Path runtime;
  @MockitoBean
  GitCheckout git;

  @MockitoBean
  StartupChecks startup;

  @MockitoSpyBean
  CodexHarness harness;

  @DynamicPropertySource
  static void properties(DynamicPropertyRegistry properties) {
    properties.add("CANAI_RUNTIME_DIR", runtime::toString);
  }

  @Test
  void rendersTheWholeQueueByCategory(@Autowired MockMvc mvc, @Autowired BoardBaseService boards,
      @Autowired BoardMemoryManager knowledge) throws Exception {
    final BoardBaseDbo board = register(boards, "adventure");
    final MemorySuggestionService reviews = knowledge.suggestionsForBoard(board);
    final List<String> categories = List.of("Inventory", "Crafting", "Combat", "Exploration",
        "Travel", "Quests", "Trading", "Skills", "Storage", "Companions", "Rewards", "Equipment",
        "Maps", "Cooking", "Alliances", "Farming", "Fishing", "Mounts", "Magic", "Weather",
        "Housing", "Guilds", "Mining", "Pets", "Sailing", "Tools");
    final List<String> rules = List.of("Keys take no space in the backpack.",
        "Quest items cannot be sold.", "Equipped items still count toward carry weight.",
        "When a stack is split, both stacks stay in the same bag.",
        "Coins go directly into the wallet.", "Each potion stack holds up to ten bottles.",
        "Sorting the bag discards broken tools.", "Locked items cannot be dropped.",
        "Rare items require confirmation before sale.", "Empty bags weigh nothing.");
    final List<MemoryProposal> proposals = IntStream.range(0, 257).mapToObj(index -> {
      final String category = categories.get(index % categories.size());
      final String body = category.equals("Inventory") ? rules.get(index / categories.size())
          : category + " rule " + index + ".";
      return (MemoryProposal) new MemoryProposal.Create("rule-" + index + ".md",
          List.of(category), body);
    }).toList();
    reviews.submitAll(proposals, Optional.empty());
    final String html = mvc.perform(get("/r/adventure/knowledge/proposals"))
        .andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
    assertThat(html).contains("Proposed (257)", "id=\"category-count\">26", "Mining rule 256.",
        "Keys take no space in the backpack.", "Select proposal 257",
        "aria-label=\"Select all matching proposals in Inventory\"",
        "aria-label=\"Select all matching proposals in Mining\"")
        .doesNotContain(">Select all</button>", ">Select none</button>");
  }

  @Test
  void appliesIndependentReviewsAndKeepsConflictsPending(@Autowired MockMvc mvc,
      @Autowired BoardBaseService boards, @Autowired BoardMemoryManager knowledge,
      @Autowired BoardSettingsManager settings) throws Exception {
    final BoardBaseDbo board = register(boards, "bulk");
    final MemoryService catalog = knowledge.forBoard(board);
    final MemoryDbo saved = catalog.createProduct("Rules", List.of("Old"), "Existing rule");
    final MemorySuggestionService reviews = knowledge.suggestionsForBoard(board);
    final List<UUID> ids = reviews.submitAll(List.of(
        new MemoryProposal.Update(saved.memoryId(), List.of("New"), List.of("Old"), "Change"),
        new MemoryProposal.Create("skip.md", List.of("UI"), "Reject"),
        new MemoryProposal.Create("keep.md", List.of("UI"), "Original")), Optional.empty());
    final MockHttpSession session = new MockHttpSession();
    final String path = "/r/bulk/knowledge/proposals";
    final String token = FormToken.forSession(session);
    catalog.createCategory("Navigation");
    mvc.perform(get(path)).andExpect(status().isOk())
        .andExpect(content().string(containsString("name=\"category\"")))
        .andExpect(content().string(containsString("value=\"Navigation\"")));
    final String unavailable = """
        [{"id":"%s","action":"ACCEPT","revision":"",
          "edit":{"mode":"NEW","body":"Edited draft","category":"Missing"}}]
        """.formatted(ids.getLast());
    mvc.perform(post(path + "/apply").session(session).header("X-Canai-Token", token)
        .contentType("application/json").content(unavailable)).andExpect(status().isOk())
        .andExpect(content().json("[{\"applied\":false}]"));
    assertThat(catalog.find("keep.md")).isEmpty();
    assertThat(catalog.listCategories()).doesNotContain("Missing");
    final String batch = """
        [{"id":"%s","action":"ACCEPT","revision":"",
          "edit":{"mode":"NEW","body":"Edited draft","category":"Navigation"}},
         {"id":"%s","action":"ACCEPT","revision":"old",
          "edit":{"mode":"REPLACE","body":"Change"}},
         {"id":"%s","action":"REJECT"}]
        """.formatted(ids.getLast(), ids.getFirst(), ids.get(1));
    mvc.perform(post(path + "/apply").session(session).header("X-Canai-Token", "bad")
        .contentType("application/json").content(batch)).andExpect(status().isForbidden());
    assertThat(reviews.history()).isEmpty();
    mvc.perform(post(path + "/apply").session(session).header("X-Canai-Token", token)
        .contentType("application/json").content(batch)).andExpect(status().isOk())
        .andExpect(content().json("""
            [{"id":"%s","applied":true},{"id":"%s","applied":false},{"id":"%s","applied":true}]
            """.formatted(ids.getLast(), ids.getFirst(), ids.get(1))));
    assertThat(catalog.find("keep.md").orElseThrow().memory()).isEqualTo("Edited draft");
    assertThat(catalog.find("keep.md").orElseThrow().category()).containsExactly("Navigation");
    assertThat(catalog.find(saved.entryId())).contains(saved);
    assertThat(reviews.pending()).singleElement().satisfies(
        review -> assertThat(review.suggestion().id()).isEqualTo(ids.getFirst()));
    mvc.perform(get("/r/bulk/knowledge/history")).andExpect(status().isOk())
        .andExpect(content().string(containsString("Edited draft")))
        .andExpect(content().string(containsString("Rejected")));
    mvc.perform(post(path + "/apply").session(session).header("X-Canai-Token", token)
        .contentType("application/json").content(batch)).andExpect(status().isOk());
    assertThat(reviews.history()).hasSize(2);
    final String implicit = """
        [{"id":"%s","action":"ACCEPT","revision":"%s","edit":{"mode":"NEW","body":"Draft"}}]
        """.formatted(ids.getFirst(), saved.revision());
    mvc.perform(post(path + "/apply").session(session).header("X-Canai-Token", token)
        .contentType("application/json").content(implicit)).andExpect(status().isOk())
        .andExpect(content().json("[{\"applied\":false}]"));
    final String update = """
        [{"id":"%s","action":"ACCEPT","revision":"%s",
          "edit":{"mode":"MERGE","body":"Reviewed\\n\\nSecond line.","category":"Navigation"}}]
        """.formatted(ids.getFirst(), saved.revision());
    settings.knowledgeEnabled(board, false);
    final String disabled = mvc.perform(get(path)).andExpect(status().isOk())
        .andReturn().getResponse().getContentAsString();
    assertThat(disabled).contains("Knowledge is disabled", "Existing rule")
        .doesNotContain("id=\"apply-decisions\"", "id=\"rewrite-selection\"");
    mvc.perform(post(path + "/apply").session(session).header("X-Canai-Token", token)
        .contentType("application/json").content(update)).andExpect(status().isConflict());
    mvc.perform(post(path + "/" + ids.getFirst() + "/rewrite").session(session)
        .param("token", token).param("body", "Change")).andExpect(status().isConflict());
    assertThat(catalog.find(saved.entryId())).contains(saved);
    settings.knowledgeEnabled(board, true);
    mvc.perform(post(path + "/apply").session(session).header("X-Canai-Token", token)
        .contentType("application/json").content(update)).andExpect(status().isOk());
    final MemoryDbo changed = catalog.find(saved.entryId()).orElseThrow();
    assertThat(changed.memory()).isEqualTo("Reviewed\n\nSecond line.");
    assertThat(changed.category()).containsExactly("Navigation");
    assertThat(reviews.history()).hasSize(3);
  }

  @ParameterizedTest
  @ValueSource(strings = {"REPLACE", "LESSON"})
  void reviewsInvestigationReplacementsInProposed(String action, @Autowired MockMvc mvc,
      @Autowired BoardBaseService boards, @Autowired BoardMemoryManager knowledge,
      @Autowired BoardSettingsManager settings) throws Exception {
    final boolean lesson = action.equals("LESSON");
    final BoardBaseDbo board = register(boards, lesson ? "map-advice" : "replacement");
    final MemoryService catalog = knowledge.forBoard(board);
    final MemoryDbo saved = catalog.createProduct("Map zoom", List.of("Maps"),
        "Reset zoom whenever the map closes.");
    final MemorySuggestionService reviews = knowledge.suggestionsForBoard(board);
    final UUID exchange = UUID.randomUUID();
    final KnowledgeChange.Update update = new KnowledgeChange.Update(saved.entryId(),
        "Remember zoom", "Keep the last zoom level.", "Maps", List.of(), List.of());
    reviews.propose(exchange, reviews.snapshot().revisions(), List.of(update), List.of());
    final UUID id = reviews.pendingChat(exchange).getFirst().id();
    final String path = "/r/" + board.id() + "/knowledge";
    final MockHttpSession session = new MockHttpSession();
    final String token = FormToken.forSession(session);
    final String html = mvc.perform(get(path + "/proposals").session(session))
        .andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
    assertThat(html).contains("data-operation=\"replace\"", "value=\"" + exchange + "\"",
        "value=\"" + saved.revision() + "\"", "data-knowledge-preview", "Use in result")
        .containsSubsequence(saved.memory(), update.content(), ">Result</label>", "name=\"body\"",
            update.content(), "Accept as Lesson", "Replace entry");
    final String decision = path + "/proposals/" + id + "/decision";
    final String reviewed = "Remember zoom for each map.\n\n  Reset it on request.\n";
    settings.knowledgeEnabled(board, false);
    final String disabled = mvc.perform(get(path + "/proposals")).andExpect(status().isOk())
        .andReturn().getResponse().getContentAsString();
    assertThat(disabled).containsPattern("<fieldset class=\"read-only-knowledge\"[^>]*disabled")
        .doesNotContain("Accept as Lesson", "id=\"apply-decisions\"");
    mvc.perform(post(decision).session(session).header("X-Canai-Token", token)
        .param("action", action).param("revision", saved.revision())
        .param("exchange", exchange.toString()).param("body", reviewed))
        .andExpect(status().isConflict());
    settings.knowledgeEnabled(board, true);
    for (final String blank : List.of("", " \n ")) {
      mvc.perform(post(decision).session(session).header("X-Canai-Token", token)
          .param("action", action).param("revision", saved.revision())
          .param("exchange", exchange.toString()).param("body", blank))
          .andExpect(content().json("{\"applied\":false}"));
    }
    final MemoryDbo newer = saved.toBuilder().memory("Always reset the zoom.").build();
    catalog.saveMemory(newer);
    mvc.perform(post(decision).session(session).header("X-Canai-Token", token)
        .param("action", action).param("revision", saved.revision())
        .param("exchange", exchange.toString()).param("body", reviewed))
        .andExpect(content().json("{\"applied\":false}"));
    assertThat(catalog.getMemories()).containsExactly(newer);
    assertThat(knowledge.lessonsForBoard(board).display()).isEmpty();
    assertThat(reviews.history()).isEmpty();
    catalog.saveMemory(saved);
    mvc.perform(post(decision).session(session).header("X-Canai-Token", token)
        .param("action", action).param("revision", saved.revision())
        .param("exchange", exchange.toString()).param("body", reviewed.replace("\n", "\r\n")))
        .andExpect(content().json("{\"applied\":true}"));
    catalog.refresh();
    assertThat(catalog.find(saved.entryId()).orElseThrow().memory())
        .isEqualTo(lesson ? saved.memory() : reviewed);
    assertThat(knowledge.lessonsForBoard(board).display()).extracting(LessonDbo::content)
        .isEqualTo(lesson ? List.of(reviewed) : List.of());
    catalog.saveMemory(newer);
    catalog.refresh();
    final String history = mvc.perform(get(path + "/history")).andExpect(status().isOk())
        .andReturn().getResponse().getContentAsString();
    assertThat(history).containsSubsequence(saved.memory(), update.content(),
        lesson ? "Accepted Lesson" : "Accepted text", reviewed);
  }

  @Test
  void stagesLessonDecisionsWithReviewedTextAndCategoryAndPreservesHistory(@Autowired MockMvc mvc,
      @Autowired BoardBaseService boards, @Autowired BoardMemoryManager knowledge,
      @Autowired BoardSettingsManager settings) throws Exception {
    final BoardBaseDbo board = register(boards, "advice-review");
    final MemoryService catalog = knowledge.forBoard(board);
    catalog.createCategory("Testing");
    final MemorySuggestionService reviews = knowledge.suggestionsForBoard(board);
    final UUID id = reviews.submit(new MemoryProposal.Create("hint.md", List.of("UI"),
        "Original hint"), Optional.empty());
    final MockHttpSession session = new MockHttpSession();
    final String token = FormToken.forSession(session);
    final String path = "/r/advice-review/knowledge";
    final String apply = path + "/proposals/apply";
    final String batch = """
        [{"id":"%s","action":"LESSON","revision":"",
          "edit":{"mode":"NEW","body":"Delay the earlier request.","category":"Testing"}}]
        """.formatted(id);
    mvc.perform(get(path + "/proposals").session(session)).andExpect(status().isOk())
        .andExpect(content().string(containsString("Accept as Lesson")))
        .andExpect(content().string(containsString("data-can-lesson=\"true\"")));
    mvc.perform(post(apply).session(session).header("X-Canai-Token", "wrong")
        .contentType("application/json").content(batch)).andExpect(status().isForbidden());
    settings.knowledgeEnabled(board, false);
    mvc.perform(post(apply).session(session).header("X-Canai-Token", token)
        .contentType("application/json").content(batch)).andExpect(status().isConflict());
    settings.knowledgeEnabled(board, true);
    mvc.perform(post(apply).session(session).header("X-Canai-Token", token)
        .contentType("application/json").content(batch.replace("Testing", "Missing")))
        .andExpect(content().json("[{\"applied\":false}]"));
    assertThat(reviews.pending()).hasSize(1);
    assertThat(knowledge.lessonsForBoard(board).display()).isEmpty();
    mvc.perform(post(apply).session(session).header("X-Canai-Token", token)
        .contentType("application/json").content(batch))
        .andExpect(content().json("[{\"applied\":true}]"));
    catalog.refresh();
    assertThat(catalog.getMemories()).isEmpty();
    assertThat(reviews.pending()).isEmpty();
    assertThat(knowledge.lessonsForBoard(board).display()).singleElement().satisfies(lesson -> {
      assertThat(lesson.content()).isEqualTo("Delay the earlier request.");
      assertThat(lesson.categories()).containsExactly("Testing");
    });
    mvc.perform(get(path + "/history")).andExpect(status().isOk())
        .andExpect(content().string(containsString("Accepted as Lesson")))
        .andExpect(content().string(containsString("Original hint")))
        .andExpect(content().string(containsString("Delay the earlier request.")));
  }

  @Test
  void shortensOnlySavedEligibleEntriesWithTheDesignEngine(@Autowired MockMvc mvc,
      @Autowired BoardBaseService boards, @Autowired BoardMemoryManager knowledge,
      @Autowired BoardSettingsManager settings, @Autowired ObjectMapper json) throws Exception {
    when(startup.ready()).thenReturn(true);
    final BoardBaseDbo board = register(boards, "summaries");
    final EngineChoice engine = new EngineChoice("codex", null, null);
    settings.saveBoardSettings(board, BoardSettingsDbo.builder()
        .maxFactCharacters(Optional.of(10)).suggestedDesignEngine(Optional.of(engine)).build());
    final MemoryService products = knowledge.forBoard(board);
    final MemoryDbo item = products.createProduct("Keep active filters when the board refreshes",
        List.of("Board"), "Keep the chosen category and search text across refreshes.");
    products.createProduct("Fact", List.of("Board"), "Short rule");
    final MemoryDbo forced = products.createProduct("Forced", List.of("Board"), "Pinned rule");
    products.saveReviewed(forced.toBuilder().forceFact(true).build(), forced.revision());
    knowledge.suggestionsForBoard(board).submit(new MemoryProposal.Create("pending.md",
        List.of("Board"), "Pending"), Optional.empty());
    final LessonDbo lesson = knowledge.lessonsForBoard(board).create("Time test runs",
        "Use a manual clock", List.of("Tests"), Optional.empty());
    final String path = "/r/summaries/knowledge";
    final String url = path + "/summaries";
    final MockHttpSession session = new MockHttpSession();
    final String token = FormToken.forSession(session);
    for (final String suffix : List.of("", "/entries", "/lessons")) {
      final String html = mvc.perform(get(path + suffix).session(session))
          .andExpect(status().isOk()).andReturn().getResponse().getContentAsString(
              StandardCharsets.UTF_8);
      assertThat(html).contains("Shorten summaries", "id=\"summary-template\"", "data-url=\"" + url,
          "fresh usage statistics and generality ratings", "usage history are retained");
    }
    final String scope = mvc.perform(post(url).session(session).header("X-Canai-Token", token))
        .andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
    final JsonNode entries = json.readTree(scope).required("entries");
    assertThat(entries.size()).isEqualTo(2);
    assertThat(entries.get(0).required("id").asText()).isEqualTo(item.entryId().toString());
    assertThat(entries.get(1).required("id").asText()).isEqualTo(lesson.entryId().toString());
    final String entry = entries.get(0).toString();
    doReturn(true).when(harness).enabled();
    doReturn(answer("{\"summary\":\"Keep board filters on refresh\"}")).when(harness).start(any());
    mvc.perform(post(url + "/suggest").session(session).header("X-Canai-Token", "wrong")
        .contentType("application/json").content(entry)).andExpect(status().isForbidden());
    mvc.perform(post(url + "/suggest").session(session).header("X-Canai-Token", token)
        .contentType("application/json").content(entry)).andExpect(status().isOk())
        .andExpect(content().json("{\"summary\":\"Keep board filters on refresh\"}"));
    assertThat(products.find(item.entryId())).contains(item);
    final String batch = """
        [{"entry":%s,"summary":"Keep board filters on refresh","accepted":true},
         {"entry":%s,"summary":"Timing","accepted":false}]
        """.formatted(entry, entries.get(1));
    settings.knowledgeEnabled(board, false);
    final String disabled = mvc.perform(get(path)).andExpect(status().isOk())
        .andReturn().getResponse().getContentAsString();
    assertThat(disabled).doesNotContain("shorten-summaries");
    for (final String route : List.of("", "/suggest", "/apply")) {
      mvc.perform(post(url + route).session(session).header("X-Canai-Token", token)
          .contentType("application/json").content(route.equals("/apply") ? batch : entry))
          .andExpect(status().isConflict());
    }
    assertThat(products.find(item.entryId())).contains(item);
    settings.knowledgeEnabled(board, true);
    mvc.perform(post(url + "/apply").session(session).header("X-Canai-Token", token)
        .contentType("application/json").content(batch)).andExpect(status().isOk())
        .andExpect(content().json("[{\"changed\":true},{\"changed\":false}]"));
    assertThat(products.find(item.entryId())).contains(item.toBuilder()
        .memorySummary("Keep board filters on refresh").build());
    assertThat(knowledge.lessonsForBoard(board).find(lesson.entryId())).contains(lesson);
    mvc.perform(post(url + "/suggest").session(session).header("X-Canai-Token", token)
        .contentType("application/json").content(entry)).andExpect(status().isConflict());
    final ArgumentCaptor<HarnessRequest> request = ArgumentCaptor.forClass(HarnessRequest.class);
    verify(harness).start(request.capture());
    assertThat(request.getValue().choice()).isEqualTo(engine);
    assertThat(request.getValue().operation()).isEqualTo(HarnessRequest.Operation.TEXT_ONLY);
    assertThat(request.getValue().prompt()).contains(item.memory(), item.memorySummary(),
        "summary-v1").doesNotContain("Pinned", lesson.content());
  }

  @Test
  void reportsSkippedSummariesWithoutBlockingAnAcceptedLesson(@Autowired MockMvc mvc,
      @Autowired BoardBaseService boards, @Autowired BoardMemoryManager knowledge,
      @Autowired ObjectMapper json, @Autowired BoardSettingsManager settings) throws Exception {
    final BoardBaseDbo board = register(boards, "summary-changes");
    settings.saveBoardSettings(board, BoardSettingsDbo.builder()
        .maxFactCharacters(Optional.of(5)).build());
    final MemoryService products = knowledge.forBoard(board);
    final List<String> category = List.of("Tests");
    final MemoryDbo forced = products.createProduct("A summary", category, "Pinned");
    final MemoryDbo removed = products.createProduct("B summary", category, "Deleted");
    final MemoryDbo edited = products.createProduct("C summary", category, "Current");
    final LessonService lessons = knowledge.lessonsForBoard(board);
    final LessonDbo lesson = lessons.create("Time test runs", "Use a clock", category,
        Optional.empty());
    final String url = "/r/summary-changes/knowledge/summaries";
    final MockHttpSession session = new MockHttpSession();
    final String token = FormToken.forSession(session);
    final String scope = mvc.perform(post(url).session(session).header("X-Canai-Token", token))
        .andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
    final List<Map<String, Object>> decisions = new ArrayList<>();
    for (final JsonNode entry : json.readTree(scope).required("entries")) {
      decisions.add(Map.of("entry", entry, "accepted", true, "summary", "Timing"));
    }
    products.saveReviewed(forced.toBuilder().forceFact(true).build(), forced.revision());
    products.deleteMemory(removed);
    products.rename(edited.entryId(), "Newer");
    final String response = mvc.perform(post(url + "/apply").session(session)
        .header("X-Canai-Token", token).contentType("application/json")
        .content(json.writeValueAsBytes(decisions))).andExpect(status().isOk())
        .andReturn().getResponse().getContentAsString();
    assertThat(response).containsSubsequence("Force fact", "deleted", "changed. Review",
        "\"changed\":true");
    assertThat(products.find(forced.entryId()))
        .contains(forced.toBuilder().forceFact(true).build());
    assertThat(products.find(removed.entryId())).isEmpty();
    assertThat(products.find(edited.entryId())).contains(edited.toBuilder()
        .memorySummary("Newer").build());
    assertThat(lessons.find(lesson.entryId()).orElseThrow().summary()).isEqualTo("Timing");
  }

  @Test
  void rewritesAnExistingEntryDraftWithoutSavingIt(@Autowired MockMvc mvc,
      @Autowired BoardBaseService boards, @Autowired BoardMemoryManager knowledge,
      @Autowired BoardSettingsManager settings, @Autowired BoardPromptManager prompts)
      throws Exception {
    when(startup.ready()).thenReturn(true);
    final BoardBaseDbo board = register(boards, "library");
    settings.saveBoardSettings(board, BoardSettingsDbo.builder().maxFactCharacters(Optional.of(80))
        .suggestedDesignEngine(Optional.of(new EngineChoice("codex", null, null))).build());
    prompts.forBoard(board).templates().save(PromptType.FACT_REWRITE,
        "Shorten to ${maxFactCharacters}\n${entryText}");
    final MemoryService catalog = knowledge.forBoard(board);
    final MemoryDbo saved = catalog.createProduct("Board filters", List.of("Board"),
        "Keep filters when the board refreshes.\n"
            + "People monitoring a busy board should always see the same category after a refresh.");
    final String path = "/r/library/knowledge/entries";
    final String url = path + "/rewrite";
    final String entry = saved.entryId().toString();
    final MockHttpSession session = new MockHttpSession();
    final String token = FormToken.forSession(session);
    final String html = mvc.perform(get(path).session(session).param("entry", entry))
        .andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
    assertThat(html).doesNotContainPattern(READ_ONLY_SUMMARY)
        .contains("data-rewrite-url=\"" + url + "\"", "data-fact-limit=\"80\"")
        .containsSubsequence("id=\"knowledge-editor\"", ">Save entry</button>", "name=\"summary\"",
            "name=\"body\"", "Rewrite to fact", "Use in entry", ">Save entry</button>", "</form>");
    doReturn(true).when(harness).enabled();
    doReturn(completed("Keep category and search filters on refresh.")).when(harness).start(any());
    final String body = saved.memory() + " Keep the search filter too.";
    mvc.perform(post(url).session(session).param("token", "wrong").param("entry", entry)
        .param("revision", saved.revision()).param("body", body)).andExpect(status().isForbidden());
    mvc.perform(post(url).session(session).param("token", token).param("entry", entry)
        .param("revision", "stale").param("body", body)).andExpect(status().isConflict());
    mvc.perform(post(url).session(session).param("token", token).param("entry", entry)
        .param("revision", saved.revision()).param("body", body))
        .andExpect(status().isOk())
        .andExpect(content().json("{\"fact\":\"Keep category and search filters on refresh.\"}"));
    final ArgumentCaptor<HarnessRequest> request = ArgumentCaptor.forClass(HarnessRequest.class);
    verify(harness).start(request.capture());
    assertThat(request.getValue().access()).isEqualTo(HarnessRequest.Access.READ_ONLY);
    assertThat(request.getValue().prompt()).endsWith("Shorten to 80\n" + body);
    assertThat(catalog.find(saved.entryId())).contains(saved);
    settings.knowledgeEnabled(board, false);
    mvc.perform(post(url).session(session).param("token", token).param("entry", entry)
        .param("revision", saved.revision()).param("body", body)).andExpect(status().isConflict());
  }

  @Test
  void stagesFactDraftsWithoutApprovalThenRecordsAnExplicitDecision(@Autowired MockMvc mvc,
      @Autowired BoardBaseService boards, @Autowired BoardMemoryManager knowledge,
      @Autowired BoardSettingsManager settings) throws Exception {
    when(startup.ready()).thenReturn(true);
    final BoardBaseDbo board = register(boards, "splitting");
    settings.saveBoardSettings(board, BoardSettingsDbo.builder().maxFactCharacters(Optional.of(12))
        .suggestedDesignEngine(Optional.of(new EngineChoice("codex", null, null))).build());
    final MemoryService catalog = knowledge.forBoard(board);
    final MemoryDbo saved = catalog.createProduct("Alerts", List.of("UI"), "Send a digest.");
    final MemorySuggestionService reviews = knowledge.suggestionsForBoard(board);
    final String body = "Pin alerts and sort by date.";
    final UUID id = reviews.submit(new MemoryProposal.Update(saved.memoryId(), List.of(),
        List.of(), body), Optional.empty());
    final String queue = "/r/splitting/knowledge/proposals";
    final String url = queue + "/" + id;
    final MockHttpSession session = new MockHttpSession();
    final String token = FormToken.forSession(session);
    mvc.perform(get(queue).session(session)).andExpect(status().isOk())
        .andExpect(content().string(containsString("data-product-id=\"" + id + "\"")))
        .andExpect(content().string(containsString("data-fact-limit=\"12\"")));
    final String reply = "{\"facts\":[\"Pin alerts.\",\"Sort by day.\"]}";
    doReturn(true).when(harness).enabled();
    doReturn(answer(reply)).when(harness).start(any());
    mvc.perform(post(url + "/split-drafts").session(session).param("token", token)
        .param("body", body).param("revision", saved.revision())).andExpect(status().isOk())
        .andExpect(content().json(reply));
    final ArgumentCaptor<HarnessRequest> request = ArgumentCaptor.forClass(HarnessRequest.class);
    verify(harness).start(request.capture());
    assertThat(request.getValue().access()).isEqualTo(HarnessRequest.Access.READ_ONLY);
    assertThat(request.getValue().prompt()).contains("fact-split-v1", "maxLength=12", body);
    final String split = """
        {"action":"SPLIT_DELETE","revision":"%s","confirmDelete":true,
        "facts":["Pin alerts.","Sort by day."]}
        """.formatted(saved.revision());
    mvc.perform(post(url + "/resolve").session(session).header("X-Canai-Token", "wrong")
        .contentType("application/json").content(split)).andExpect(status().isForbidden());
    mvc.perform(post(url + "/resolve").session(session).header("X-Canai-Token", token)
        .contentType("application/json").content(split.replace("true", "false")))
        .andExpect(content().json("{\"applied\":false}"));
    assertThat(reviews.pending()).hasSize(1);
    assertThat(catalog.getMemories()).containsExactly(saved);
    mvc.perform(post(url + "/resolve").session(session).header("X-Canai-Token", token)
        .contentType("application/json").content(split)).andExpect(status().isOk())
        .andExpect(content().json("{\"applied\":true}"));
    assertThat(catalog.getMemories()).isEmpty();
    assertThat(reviews.pending()).hasSize(2);
    mvc.perform(get("/r/splitting/knowledge/history").session(session)).andExpect(status().isOk())
        .andExpect(content().string(containsString("Existing knowledge deleted")))
        .andExpect(content().string(containsString(saved.memory())))
        .andExpect(content().string(containsString(body)));
  }

  @Test
  void rewritesOnlyPendingResultsWithoutPublishingOrReplacingEdits(@Autowired MockMvc mvc,
      @Autowired BoardBaseService boards, @Autowired BoardMemoryManager knowledge,
      @Autowired BoardSettingsManager settings, @Autowired BoardPromptManager prompts)
      throws Exception {
    when(startup.ready()).thenReturn(true);
    final BoardBaseDbo board = register(boards, "facts");
    settings.saveBoardSettings(board, BoardSettingsDbo.builder().maxFactCharacters(Optional.of(4))
        .suggestedDesignEngine(Optional.of(new EngineChoice("codex", null, null))).build());
    prompts.forBoard(board).templates().save(PromptType.FACT_REWRITE,
        "Shorten to ${maxFactCharacters}\n${entryText}");
    final MemorySuggestionService reviews = knowledge.suggestionsForBoard(board);
    final UUID id = reviews.submit(new MemoryProposal.Create("first.md", List.of("UI"),
        "Original proposal"), Optional.empty());
    final String path = "/r/facts/knowledge";
    final String url = path + "/proposals/" + id + "/rewrite";
    final MockHttpSession session = new MockHttpSession();
    final String token = FormToken.forSession(session);
    doReturn(true).when(harness).enabled();
    doReturn(completed("Keep"), completed("Too long")).when(harness).start(any());
    mvc.perform(get(path + "/proposals")).andExpect(status().isOk())
        .andExpect(content().string(containsString("data-rewrite-url=\"" + url + "\"")))
        .andExpect(content().string(containsString("data-fact-limit=\"4\"")))
        .andExpect(content().string(containsString("17 characters")));
    knowledge.forBoard(board).createCategory("UI");
    final String create = mvc.perform(get(path + "/new").param("category", "UI"))
        .andExpect(status().isOk())
        .andReturn().getResponse().getContentAsString();
    assertThat(create).contains("data-fact-limit=\"4\"").doesNotContain("data-rewrite-fact");
    mvc.perform(post(url).session(session).param("token", "wrong").param("body", "Draft"))
        .andExpect(status().isForbidden());
    mvc.perform(post(url).session(session).param("token", token).param("body", "Draft")
        .param("revision", "stale")).andExpect(status().isConflict());
    mvc.perform(post(url).session(session).param("token", token).param("body", "Go")
        .param("instruction", "Use active voice"))
        .andExpect(status().isOk()).andExpect(content().json("{\"fact\":\"Keep\"}"));
    final ArgumentCaptor<HarnessRequest> request = ArgumentCaptor.forClass(HarnessRequest.class);
    verify(harness).start(request.capture());
    assertThat(request.getValue().access()).isEqualTo(HarnessRequest.Access.READ_ONLY);
    assertThat(request.getValue().prompt()).contains("Use active voice")
        .endsWith("Shorten to 4\nGo");
    mvc.perform(post(url).session(session).param("token", token).param("body", "My edits"))
        .andExpect(status().isBadGateway());
    assertThat(reviews.queue().next().orElseThrow().suggestion().proposal().content())
        .isEqualTo("Original proposal");
    assertThat(knowledge.forBoard(board).getMemories()).isEmpty();
    assertThat(reviews.history()).isEmpty();
    reviews.reject(id);
    mvc.perform(post(url).session(session).param("token", token).param("body", "Draft"))
        .andExpect(status().isConflict());
  }

  @Test
  void discoversOnlyMissingRulesForOneCategory(@Autowired MockMvc mvc,
      @Autowired BoardBaseService boards, @Autowired BoardMemoryManager knowledge,
      @Autowired BoardSettingsManager settings, @Autowired BoardMcpAccess access) throws Exception {
    when(startup.ready()).thenReturn(true);
    final BoardBaseDbo board = register(boards, "drummers");
    final Path aliases = Files.createDirectories(boards.boardCheckoutDirectory(board)
        .resolve(CanaiDirectory.NAME).resolve("memories/.categories"));
    final UUID alias = UUID.nameUUIDFromBytes("PERCUSSION".getBytes(StandardCharsets.UTF_8));
    Files.writeString(aliases.resolve(alias + ".alias"),
        "{\"retired\":\"Percussion\",\"survivor\":\"Enemy-OrcDrummer\"}");
    settings.saveBoardSettings(board, BoardSettingsDbo.builder()
        .suggestedInvestigationEngine(Optional.of(new EngineChoice("codex", null, null))).build());
    final String name = "Enemy-OrcDrummer";
    final MemoryService catalog = knowledge.forBoard(board);
    final String guidance = "Also known as: War Drummer\nCheck nearby allies.";
    catalog.saveCategoryInstructions(name, guidance, "");
    final String id = catalog.aliases().reference(name);
    final String path = "/r/drummers/knowledge";
    final String url = path + "/categories/discover";
    final MockHttpSession session = new MockHttpSession();
    final String token = FormToken.forSession(session);
    final String html = mvc.perform(get(path + "/categories").param("category", name))
        .andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
    assertThat(html).contains("Discover domain knowledge about this category", url);
    assertThat(catalog.getMemories()).isEmpty();
    final MemoryDbo saved = catalog.createProduct("Range", List.of(name), "Range is six tiles.");
    final MemorySuggestionService queue = knowledge.suggestionsForBoard(board);
    final String rule = "Drums speed up allied orcs.";
    final String mixed = """
        {"findings":[
          %s, %s, %s, %s, %s
        ]}
        """.formatted(finding(name, "PRODUCT", rule), finding("Archer", "PRODUCT", "Bow range."),
        finding(name, "PRODUCT", "range  is six tiles."), finding(name, "TECHNICAL", "Use a map."),
        finding(name, "PRODUCT", "Missing evidence").replace("Battle guide", ""));
    final String second = "Drum effects stop on silence.";
    access.listening(8123);
    doReturn(true).when(harness).enabled();
    doReturn(answer(mixed), answer(mixed), answer("{}"),
        answer("{\"findings\":[" + finding(name, "PRODUCT", second) + "]}"))
        .when(harness).start(any());
    mvc.perform(post(url).session(session).param("token", "wrong").param("category", name)
        .param("categoryId", id)).andExpect(status().isForbidden());
    mvc.perform(post(url).session(session).param("token", token).param("category", "Changed")
        .param("categoryId", id)).andExpect(status().isConflict());
    mvc.perform(post(url).session(session).param("token", token).param("category", name)
        .param("categoryId", id)).andExpect(status().isOk())
        .andExpect(content().json("{\"count\":1}"));
    final ArgumentCaptor<HarnessRequest> request = ArgumentCaptor.forClass(HarnessRequest.class);
    verify(harness).start(request.capture());
    assertThat(request.getValue().access()).isEqualTo(HarnessRequest.Access.READ_ONLY);
    assertThat(request.getValue().workspace()).isEqualTo(boards.sourceCheckoutDirectory(board));
    assertThat(request.getValue().mcp()).isPresent();
    assertThat(request.getValue().prompt()).contains(name, "\"aliases\":[\"PERCUSSION\"]",
        "\"alternateNames\":[\"War Drummer\"]", "Check nearby allies.",
        "Range is six tiles.", "verbatim", "plausible alternative");
    mvc.perform(post(url).session(session).param("token", token).param("category", name)
        .param("categoryId", id)).andExpect(content().json("{\"count\":0}"));
    mvc.perform(post(url).session(session).param("token", token).param("category", name)
        .param("categoryId", id)).andExpect(status().isBadGateway());
    catalog.refresh();
    assertThat(queue.queue().size()).isOne();
    final String review = mvc.perform(get(path + "/proposals")).andExpect(status().isOk())
        .andReturn().getResponse().getContentAsString();
    assertThat(review).contains(rule, name, "Battle guide", "Affects allied orcs",
        "Applying the effect to enemies would contradict the guide.");
    final UUID first = queue.queue().next().orElseThrow().suggestion().id();
    mvc.perform(post(path + "/proposals/" + first + "/reject").session(session)
        .param("token", token)).andExpect(status().is3xxRedirection());
    assertThat(catalog.getMemories()).containsExactly(saved);
    mvc.perform(post(url).session(session).param("token", token).param("category", name)
        .param("categoryId", id)).andExpect(content().json("{\"count\":1}"));
    assertThat(catalog.getMemories()).containsExactly(saved);
    final UUID next = queue.queue().next().orElseThrow().suggestion().id();
    mvc.perform(post(path + "/proposals/" + next + "/accept").session(session)
        .param("body", second).param("token", token)).andExpect(status().is3xxRedirection());
    assertThat(catalog.getMemoriesByCategory(List.of(name))).extracting(MemoryDbo::memory)
        .containsExactlyInAnyOrder(saved.memory(), second);
    final String history = mvc.perform(get(path + "/history")).andExpect(status().isOk())
        .andReturn().getResponse().getContentAsString();
    assertThat(history).contains("Battle guide", "Create · " + name);
    assertThat(catalog.listCategories()).containsExactly(name);
    assertThat(catalog.categoryInstructions(List.of(name)).getFirst().markdown())
        .isEqualTo(guidance);
    assertThat(knowledge.lessonsForBoard(board).list()).isEmpty();
    settings.knowledgeEnabled(board, false);
    assertThat(mvc.perform(get(path + "/categories")).andReturn().getResponse()
        .getContentAsString())
        .doesNotContain("discover-products");
    mvc.perform(post(url).session(session).param("token", token).param("category", name)
        .param("categoryId", id)).andExpect(status().isConflict());
  }

  private static String finding(String category, String kind, String content) {
    return """
        {"category":"%s","kind":"%s","summary":"Drum effects","content":"%s",
         "quote":"Affects allied orcs","source":"Battle guide",
         "justification":"Applying the effect to enemies would contradict the guide."}
        """.formatted(category, kind, content);
  }

  @Test
  void discoversAndReviewsEquivalentCategories(@Autowired MockMvc mvc,
      @Autowired BoardBaseService boards, @Autowired BoardMemoryManager knowledge,
      @Autowired BoardSettingsManager settings, @Autowired BoardTicketManager tickets,
      @Autowired BoardPromptManager prompts) throws Exception {
    when(startup.ready()).thenReturn(true);
    final BoardBaseDbo board = register(boards, "templates");
    final EngineChoice engine = new EngineChoice("codex", null, null);
    settings.saveBoardSettings(board, BoardSettingsDbo.builder().testingBranch(Optional.of("test"))
        .suggestedDesignEngine(Optional.of(engine)).build());
    final MemoryService catalog = knowledge.forBoard(board);
    final TicketGitRepoStorage store = tickets.forBoard(board);
    catalog.createProduct("Template variables", List.of("prompts"), "Expand variables once.");
    final String path = "/r/templates/knowledge/merges";
    mvc.perform(get(path)).andExpect(status().isOk())
        .andExpect(model().attribute("canDiscover", false))
        .andExpect(content().string(containsString("Add at least two categories")));
    catalog.createCategory("workflow");
    final String html = mvc.perform(get(path)).andExpect(status().isOk())
        .andExpect(model().attribute("canDiscover", true))
        .andReturn().getResponse().getContentAsString();
    assertThat(html).contains("data-submit-progress=\"Comparing categories…\"")
        .doesNotContain("category-discovery-progress");
    knowledge.lessonsForBoard(board).create("Test literal placeholders", "Try nested variables.",
        List.of("prompt"), Optional.empty());
    catalog.saveCategoryInstructions("prompts", "Keep template examples current.", "");
    catalog.saveCategoryInstructions("prompt", "Check the rendered text.", "");
    final TicketId id = store.tickets().createTicket(new TicketDraft("Preview a template", "",
        TicketPriority.MEDIUM, false, engine, engine)).id();
    store.categories().add(id, "prompts", "Editor");
    final PromptInput.Saved input = new PromptInput.Saved(id);
    final RenderedPrompt before = prompts.forBoard(board).render(PromptType.DESIGN, input);
    final TicketPromptRequestDbo saved = store.prompts().create(id, PromptType.DESIGN, engine,
        before.text(), before.contextRevision());
    final MockHttpSession session = new MockHttpSession();
    final String token = FormToken.forSession(session);
    final String reply = """
        {"proposals":[{"recommended":"prompts","other":"prompt",
        "reason":"Both cover template rendering. The plural matches the existing ticket."}]}
        """;
    doReturn(true).when(harness).enabled();
    doReturn(answer(reply)).when(harness).start(any());
    mvc.perform(post(path + "/discover").session(session).param("token", "wrong"))
        .andExpect(status().isForbidden());
    mvc.perform(post(path + "/discover").session(session).param("token", token))
        .andExpect(redirectedUrl(path))
        .andExpect(flash().attribute("knowledgeNotice", "One new proposal."));
    final ArgumentCaptor<HarnessRequest> request = ArgumentCaptor.forClass(HarnessRequest.class);
    verify(harness).start(request.capture());
    assertThat(request.getValue().operation()).isEqualTo(HarnessRequest.Operation.TEXT_ONLY);
    assertThat(request.getValue().prompt()).contains("Preview a template", "Template variables",
        "Test literal placeholders", "Check the rendered text.", "workflow", "synonyms");
    assertThat(catalog.listCategories()).containsExactly("prompt", "prompts", "workflow");
    mvc.perform(get(path)).andExpect(status().isOk())
        .andExpect(content().string(containsString("Both cover template rendering.")))
        .andExpect(content().string(containsString("Test literal placeholders")))
        .andExpect(content().string(containsString("Template variables")))
        .andExpect(content().string(containsString("Preview a template")))
        .andExpect(content().string(containsString("Existing UUID references stay in place")))
        .andExpect(content().string(containsString("permanently deleted")))
        .andExpect(content().string(containsString("Final instructions")))
        .andExpect(result -> assertThat(result.getResponse().getContentAsString())
            .containsSubsequence("hidden disabled", "Reject</button>", "Approve merge"));
    doReturn(answer("{\"proposals\":[]}")).when(harness).start(any());
    mvc.perform(post(path + "/discover").session(session).param("token", token))
        .andExpect(redirectedUrl(path))
        .andExpect(flash().attribute("knowledgeNotice", "No new equivalent categories found."));
    final CategoryReview review = new CategoryConsolidation(store, catalog).pending().getFirst();
    final String approval = path + "/" + review.proposal().id() + "/approve";
    mvc.perform(post(approval).session(session).param("token", token).param("survivor", "prompt"))
        .andExpect(status().isBadRequest())
        .andExpect(model().attribute("errorForm", "merge-" + review.proposal().id()))
        .andExpect(content().string(containsString("data-error-for=\"resolution\"")));
    mvc.perform(post(approval).session(session).param("token", token).param("survivor", "prompt")
        .param("resolution", "Check examples and rendered text.")).andExpect(redirectedUrl(path))
        .andExpect(flash().attribute("knowledgeNotice", containsString("Permanently deleted")));
    assertThat(catalog.listCategories()).containsExactly("prompt", "workflow");
    assertThat(prompts.forBoard(board).render(PromptType.DESIGN, input).text())
        .containsOnlyOnce("Check examples and rendered text.")
        .containsOnlyOnce("Expand variables once.").containsOnlyOnce("Test literal placeholders")
        .doesNotContain("Keep template examples current.");
    assertThat(store.prompts().find(id, saved.id())).contains(saved);
    mvc.perform(get("/r/templates/knowledge/lessons").param("category", "prompt"))
        .andExpect(content().string(containsString("Test literal placeholders")));
    mvc.perform(get("/r/templates/knowledge/categories").param("category", "prompts"))
        .andExpect(status().isNotFound());
    mvc.perform(get("/r/templates/knowledge/categories").param("category", "prompt"))
        .andExpect(content().string(containsString("Check examples and rendered text.")));
  }

  private static HarnessRun completed(String text) {
    return answer("{\"fact\":\"" + text + "\"}");
  }

  private static HarnessRun answer(String json) {
    final HarnessRun run = mock(HarnessRun.class);
    when(run.completion()).thenReturn(CompletableFuture.completedFuture(
        new HarnessResult(json, Optional.empty(), Optional.empty())));
    return run;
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
    final MemoryDbo saved = MemoryDbo.draft("setup.md", List.of("Build"), "Original text.");
    catalog.saveMemory(saved);
    final String proposed = "Summary visible to the AI.\n" + "details ".repeat(26);
    final UUID id = memories.suggestionsForBoard(board).submit(
        new MemoryProposal.Create("setup.md", List.of("X"), proposed), Optional.empty());

    mvc.perform(get("/r/team/")).andExpect(status().isOk())
        .andExpect(content().string(containsString("href=\"" + KNOWLEDGE + "\"")));
    mvc.perform(get(KNOWLEDGE + "/entries")).andExpect(status().isOk())
        .andExpect(content().string(containsString("✓ Fact")));
    final MvcResult review = mvc.perform(get(KNOWLEDGE + "/proposals")).andExpect(status().isOk())
        .andExpect(content().string(containsString("value=\"REPLACE\" selected=\"selected\"")))
        .andExpect(content().string(containsString("Replace and Merge overwrite")))
        .andExpect(content().string(containsString("Build")))
        .andExpect(content().string(containsString("The current category is kept by default.")))
        .andExpect(content().string(containsString("Summary visible to the AI.")))
        .andReturn();
    final MockHttpSession session = (MockHttpSession) review.getRequest().getSession(false);
    mvc.perform(post(KNOWLEDGE + "/proposals/" + id + "/accept").session(session)
        .param("token", FormToken.forSession(session)).param("mode", "REPLACE")
        .param("revision", saved.revision()))
        .andExpect(redirectedUrl(KNOWLEDGE + "/proposals"));
    assertThat(catalog.find("setup.md")).contains(MemoryDbo.draft("setup.md", saved.category(),
        proposed));
    mvc.perform(get(KNOWLEDGE + "/proposals")).andExpect(status().isOk())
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
    final List<UUID> proposals = suggestions.submitAll(List.of(
        new MemoryProposal.Create("notes.md", List.of("UI"), "One-off note."),
        new MemoryProposal.Create("refresh.md", List.of("Testing"), "Refresh tip."),
        new MemoryProposal.Update("filters.md", List.of("UX"), List.of("UI"),
            "Proposed <filter> rule.")), origin);
    final UUID reject = proposals.getFirst();
    final UUID accept = proposals.getLast();
    final String detail = "/r/review/tickets/" + test.id();
    final String library = "/r/review/knowledge";
    final String actions = library + "/proposals/";
    final MockHttpSession session = new MockHttpSession();
    final String token = FormToken.forSession(session);
    final String html = mvc.perform(get(detail).session(session)).andExpect(status().isOk())
        .andReturn().getResponse().getContentAsString();
    assertThat(html).contains("Knowledge reviewed 0/3", "One-off note.", "Existing text.",
        "formaction=\"" + actions + proposals.get(1) + "/lesson\"", "Accept as Lesson",
        "Proposed &lt;filter&gt; rule.", "Change category to UX", "knowledge-body-" + reject,
        "knowledge-body-" + accept, "value=\"REPLACE\" selected=\"selected\"",
        "action=\"" + actions + accept + "/accept\"", "name=\"ticket\"",
        "data-rewrite-url=\"" + actions + accept + "/rewrite\"", "Rewrite to fact")
        .containsPattern("<textarea[^>]*>\\s*Proposed &lt;filter&gt; rule\\.</textarea>");
    final String lesson = actions + proposals.get(1) + "/lesson";
    mvc.perform(post(lesson).session(session).header("X-Canai-Form", "1")
        .param("token", token).param("ticket", "CA-261217-ABC234").param("body", "Draft"))
        .andExpect(status().isConflict());
    mvc.perform(post(lesson).session(session).param("token", token)
        .param("ticket", test.id().value()).param("body", "Review stale responses."))
        .andExpect(redirectedUrl(detail + "#memory-proposals"));
    assertThat(memories.forBoard(board).find("refresh.md")).isEmpty();
    assertThat(memories.lessonsForBoard(board).display()).extracting(LessonDbo::content)
        .containsExactly("Review stale responses.");
    doReturn(true).when(harness).enabled();
    doReturn(completed("Keep filters.")).when(harness).start(any());
    mvc.perform(post(actions + accept + "/rewrite").session(session)
        .param("token", token).param("ticket", test.id().value()).param("mode", "APPEND")
        .param("revision", saved.revision()).param("body", "Ignored for append"))
        .andExpect(status().isOk()).andExpect(content().json("{\"fact\":\"Keep filters.\"}"));
    final ArgumentCaptor<HarnessRequest> request = ArgumentCaptor.forClass(HarnessRequest.class);
    verify(harness).start(request.capture());
    assertThat(request.getValue().prompt()).contains("Existing text.\n\nProposed <filter> rule.")
        .doesNotContain("Ignored for append");
    assertThat(suggestions.pending(test.id())).hasSize(2);
    mvc.perform(post(actions + accept + "/accept").session(session).header("X-Canai-Form", "1")
        .param("token", token).param("ticket", test.id().value()).param("mode", "MERGE")
        .param("revision", saved.revision()).param("body", "   "))
        .andExpect(status().isBadRequest())
        .andExpect(content().string(containsString("data-error-for=\"body\"")));
    assertThat(suggestions.pending(test.id())).hasSize(2);
    mvc.perform(post(actions + accept + "/accept").session(session)
        .param("token", token).param("ticket", test.id().value()).param("mode", "MERGE")
        .param("revision", saved.revision()).param("body", "Edited rule."))
        .andExpect(redirectedUrl(detail + "#memory-proposals"));
    mvc.perform(get("/r/review/")).andExpect(status().isOk())
        .andExpect(content().string(containsString(">Knowledge (1)</a>")))
        .andExpect(content().string(containsString("Knowledge reviewed 2/3")));
    mvc.perform(post(actions + reject + "/reject").session(session)
        .param("token", token).param("ticket", test.id().value()))
        .andExpect(redirectedUrl(detail + "#memory-proposals"));
    mvc.perform(get(detail))
        .andExpect(content().string(containsString("Knowledge reviewed 3/3")));
    assertThat(memories.forBoard(board).find("notes.md")).isEmpty();
    assertThat(memories.forBoard(board).find("filters.md").orElseThrow().memory())
        .isEqualTo("Edited rule.");
    tickets.saveTicket(test.toBuilder().status(TicketStatus.DONE).build());
    final Path record = boards.boardCheckoutDirectory(board).resolve(CanaiDirectory.NAME)
        .resolve("memory-suggestions/.queue").resolve(accept + ".yml");
    final String yaml = Files.readString(record);
    assertThat(yaml).contains("memorySummary:").doesNotContain("title:");
    Files.writeString(record, yaml.replace("memorySummary:",
        "title: \"Obsolete label\"\n    memorySummary:"));
    memories.forBoard(board).refresh();
    final String history = mvc.perform(get(library + "/history")).andExpect(status().isOk())
        .andReturn().getResponse().getContentAsString();
    assertThat(history).contains("Accepted", "Rejected", "One-off note.", detail,
        "Proposed &lt;filter&gt; rule.", "Edited rule.", "<time", "Add categories · UX")
        .contains("<h2>Edited rule.</h2>")
        .doesNotContain("data-knowledge-editor", "Obsolete label");
  }

  @Test
  void linksAndDownloadsOnlyFilesInTheSavedProduct(@Autowired MockMvc mvc,
      @Autowired BoardBaseService boards, @Autowired BoardMemoryManager knowledge)
      throws Exception {
    final BoardBaseDbo board = register(boards, "files");
    final String path = "/r/files/knowledge";
    final MemoryService catalog = knowledge.forBoard(board);
    catalog.createCategory("UI");
    final MockHttpSession session = new MockHttpSession();
    final String token = FormToken.forSession(session);
    final UUID draft = UUID.randomUUID();
    final String body = "Read " + KnowledgeAttachments.reference(draft) + " before using.";
    final byte[] bytes = {0, 13, 10, 1, -1};
    final MockMultipartFile upload = new MockMultipartFile("attachments", "sample.html",
        "text/html", bytes);
    mvc.perform(multipart(path + "/new").file(upload).session(session).param("token", "bad")
        .param("category", "UI").param("body", body).param("attachmentIds", draft.toString()))
        .andExpect(status().isForbidden());
    mvc.perform(multipart(path + "/new").file(upload).session(session).param("token", token)
        .param("category", "UI").param("body", body)
        .param("attachmentIds", draft.toString())).andExpect(status().is3xxRedirection());
    catalog.refresh();
    final MemoryDbo product = catalog.getMemories().iterator().next();
    assertThat(product.memorySummary()).isEqualTo("Read [attachment] before using.");
    final UUID file = TicketAttachmentReferences.in(product.memory()).iterator().next();
    final String url = path + "/product/" + product.entryId() + "/attachments/" + file;
    for (final String view : List.of(path, path + "/entries")) {
      assertThat(mvc.perform(get(view)).andExpect(status().isOk()).andReturn().getResponse()
          .getContentAsString()).contains("sample.html", url);
    }
    final MvcResult download = mvc.perform(get(url)).andReturn();
    mvc.perform(asyncDispatch(download)).andExpect(status().isOk())
        .andExpect(content().contentType("application/octet-stream"))
        .andExpect(content().bytes(bytes));
    assertThat(download.getResponse().getHeader("Content-Disposition")).startsWith("attachment;");
    assertThat(mvc.perform(get(path + "/handbook.html")).andReturn().getResponse()
        .getContentAsString()).contains("[attachment]").doesNotContain(file.toString(), url);

    mvc.perform(get(url.replace("/product/", "/lesson/"))).andExpect(status().isNotFound());
    mvc.perform(post(path).session(session).param("token", token)
        .param("entry", product.entryId().toString()).param("revision", product.revision())
        .param("categories", "UI").param("body", "Removed."))
        .andExpect(status().is3xxRedirection());
    mvc.perform(get(url)).andExpect(status().isNotFound());
    mvc.perform(multipart(path).file(upload).session(session).param("token", token)
        .param("entry", product.entryId().toString()).param("revision", product.revision())
        .param("categories", "UI").param("body", body).param("attachmentIds", draft.toString()))
        .andExpect(status().isConflict());
    final MemoryDbo edited = catalog.find(product.entryId()).orElseThrow();
    assertThat(edited.memory()).isEqualTo("Removed.");
    assertThat(edited.memorySummary()).isEqualTo("Removed.");
  }

  @Test
  void validatesLessonReferencesAndKeepsReadOnlyDownloads(@Autowired MockMvc mvc,
      @Autowired BoardBaseService boards, @Autowired BoardMemoryManager knowledge,
      @Autowired BoardSettingsManager settings) throws Exception {
    final BoardBaseDbo board = register(boards, "lesson-files");
    final String path = "/r/lesson-files/knowledge";
    final LessonService lessons = knowledge.lessonsForBoard(board);
    final LessonDbo lesson = lessons.create("Tip", "Original", List.of("UI"), Optional.empty());
    final MockHttpSession session = new MockHttpSession();
    final String token = FormToken.forSession(session);
    final String save = path + "/lessons/" + lesson.entryId() + "/save";
    final String missing = KnowledgeAttachments.reference(UUID.randomUUID());
    mvc.perform(post(save).session(session).param("token", token)
        .param("revision", lesson.revision().toString()).param("categories", "UI")
        .param("summary", "Tip").param("body", missing))
        .andExpect(status().isBadRequest()).andExpect(model().attribute("field", "body"));
    assertThat(lessons.find(lesson.entryId())).contains(lesson);
    final MockMultipartFile first = new MockMultipartFile("attachments", "one.txt",
        "text/plain", new byte[] {1});
    final MockMultipartFile second = new MockMultipartFile("attachments", "two.txt",
        "text/plain", new byte[] {2});
    mvc.perform(multipart(save).file(first).file(second).session(session).param("token", token)
        .param("revision", lesson.revision().toString()).param("categories", "UI")
        .param("summary", "Tip").param("body", "Examples"))
        .andExpect(status().is3xxRedirection());
    knowledge.forBoard(board).refresh();
    final LessonDbo saved = lessons.find(lesson.entryId()).orElseThrow();
    final Set<UUID> files = TicketAttachmentReferences.in(saved.content());
    assertThat(files).hasSize(2);
    settings.knowledgeEnabled(board, false);
    final String url = path + "/lesson/" + lesson.entryId() + "/attachments/";
    assertThat(mvc.perform(get(path + "/lessons")).andReturn().getResponse().getContentAsString())
        .contains(url, "one.txt", "two.txt").doesNotContain("data-add-files");
    mvc.perform(multipart(save).file(first).session(session).param("token", token)
        .param("revision", saved.revision().toString())).andExpect(status().isConflict());
    assertThat(lessons.find(lesson.entryId())).contains(saved);
  }

  @Test
  void createsAnotherEntryWithABlankDraftAndTheSameFilters(@Autowired MockMvc mvc,
      @Autowired BoardBaseService boards, @Autowired BoardMemoryManager knowledge)
      throws Exception {
    final BoardBaseDbo board = register(boards, "another");
    final MemoryService catalog = knowledge.forBoard(board);
    catalog.createCategory("UI");
    final String path = "/r/another/knowledge/new";
    final MockHttpSession session = new MockHttpSession();
    final String token = FormToken.forSession(session);
    mvc.perform(post(path).session(session).param("token", token).param("category", "UI")
        .param("createAnother", "true").param("summary", "First").param("body", " "))
        .andExpect(status().isBadRequest())
        .andExpect(model().attribute("draft", new KnowledgeForm("First", "", " ", false)));
    assertThat(catalog.getMemories()).isEmpty();

    final String next = path + "?category=UI&text=Unrelated";
    final MvcResult saved = mvc.perform(post(path).session(session).param("token", token)
        .param("category", "ui").param("text", "Unrelated").param("createAnother", "true")
        .param("summary", "First").param("body", "First rule."))
        .andExpect(redirectedUrl(next)).andReturn();
    final String blank = mvc.perform(get(next).session(session).flashAttrs(saved.getFlashMap()))
        .andExpect(status().isOk())
        .andExpect(model().attribute("draft", new KnowledgeForm("", "UI", "", false)))
        .andExpect(content().string(containsString("Entry saved.")))
        .andExpect(content().string(containsString(">Create and new</button>")))
        .andReturn().getResponse().getContentAsString();
    assertThat(blank).containsPattern("id=\"knowledge-body\"[^>]*autofocus");
    mvc.perform(post(path).session(session).param("token", token).param("category", "UI")
        .param("body", "Second rule.")).andExpect(status().is3xxRedirection());
    assertThat(catalog.getMemories()).extracting(MemoryDbo::memory)
        .containsExactlyInAnyOrder("First rule.", "Second rule.");
  }

  @Test
  void keepsTheSavedLabelWhenTheEditedTextFitsTheBoardLimit(@Autowired MockMvc mvc,
      @Autowired BoardBaseService boards, @Autowired BoardMemoryManager knowledge,
      @Autowired BoardSettingsManager settings) throws Exception {
    final BoardBaseDbo board = register(boards, "fact-label");
    settings.saveBoardSettings(board, BoardSettingsDbo.builder()
        .maxFactCharacters(Optional.of(4)).build());
    final MemoryService catalog = knowledge.forBoard(board);
    final MemoryDbo reference = catalog.createProduct("Saved label", List.of("UI"), "ABCDE");
    final String path = "/r/fact-label/knowledge";
    final String entry = reference.entryId().toString();
    final MockHttpSession session = new MockHttpSession();
    mvc.perform(post(path).session(session).param("token", FormToken.forSession(session))
        .param("entry", entry).param("revision", reference.revision()).param("categories", "UI")
        .param("body", "📝\r\nAB").param("summary", "Reference draft"))
        .andExpect(status().is3xxRedirection());
    catalog.refresh();
    assertThat(catalog.find(reference.entryId()))
        .contains(reference.toBuilder().memory("📝\nAB").build());
    final String html = mvc.perform(get(path).param("entry", entry)).andExpect(status().isOk())
        .andReturn().getResponse().getContentAsString();
    assertThat(html).containsPattern(READ_ONLY_SUMMARY).contains("Saved label", "4 characters");
  }

  @Test
  void togglingForceFactChangesTheRevisionAndSurvivesReload(@Autowired MockMvc mvc,
      @Autowired BoardBaseService boards, @Autowired BoardMemoryManager knowledge)
      throws Exception {
    final BoardBaseDbo board = register(boards, "force-fact");
    final String path = "/r/force-fact/knowledge";
    final MemoryService catalog = knowledge.forBoard(board);
    catalog.createCategory("UI");
    final MockHttpSession session = new MockHttpSession();
    final String token = FormToken.forSession(session);
    final String body = "Long text. ".repeat(24);
    mvc.perform(post(path + "/new").session(session).param("token", token)
        .param("category", "UI").param("body", body).param("forceFact", "true")
        .param("summary", "Ignored"))
        .andExpect(status().is3xxRedirection());
    catalog.refresh();
    final MemoryDbo forced = catalog.getMemories().iterator().next();
    final String id = forced.entryId().toString();
    assertThat(forced.forceFact()).isTrue();
    assertThat(forced.memory()).isEqualTo(body);
    assertThat(forced.memorySummary()).isEqualTo(MemoryDbo.preview(body).memorySummary());
    final String checked = "name=\"forceFact\"[^>]*checked=\"checked\"";
    final String html = mvc.perform(get(path).param("entry", id))
        .andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
    assertThat(html).containsPattern(checked).containsPattern(READ_ONLY_SUMMARY)
        .contains("data-knowledge-preview hidden");
    mvc.perform(get(path)).andExpect(content().string(containsString("UI, Facts 1, References 0")));

    mvc.perform(post(path).session(session).param("token", token)
        .param("entry", id).param("revision", forced.revision())
        .param("categories", "UI").param("body", body)).andExpect(status().is3xxRedirection());
    catalog.refresh();
    final MemoryDbo automatic = catalog.find(forced.entryId()).orElseThrow();
    assertThat(automatic.forceFact()).isFalse();
    assertThat(automatic.revision()).isNotEqualTo(forced.revision());
    mvc.perform(get(path)).andExpect(content().string(containsString("UI, Facts 0, References 1")));
    final String stale = mvc.perform(post(path).session(session).param("token", token)
        .param("entry", id).param("revision", forced.revision()).param("forceFact", "true")
        .param("categories", "UI").param("body", body)).andExpect(status().isConflict())
        .andReturn().getResponse().getContentAsString();
    assertThat(stale).containsPattern(checked).containsPattern(READ_ONLY_SUMMARY);
    assertThat(catalog.find(forced.entryId())).contains(automatic);
  }

  @Test
  void createsAndEditsAnEntryAndKeepsConcurrentDrafts(@Autowired MockMvc mvc,
      @Autowired BoardBaseService boards, @Autowired BoardMemoryManager knowledge)
      throws Exception {
    final BoardBaseDbo board = register(boards, "empty");
    final String path = "/r/empty/knowledge";
    final MemoryService catalog = knowledge.forBoard(board);
    final MockHttpSession session = new MockHttpSession();
    final String token = FormToken.forSession(session);
    final String html = mvc.perform(get(path)).andExpect(status().isOk())
        .andReturn().getResponse().getContentAsString();
    assertThat(html).contains("class=\"board-back-link\" href=\"/r/empty/\"", "No entries yet",
        "Product knowledge", "Lessons", "AI suggestions require approval")
        .doesNotContain(path + "/new");
    assertThat(html.indexOf("class=\"board-back-link\"")).isLessThan(html.indexOf("<h1>Knowledge"));
    catalog.createCategory("UI");
    for (final String invalid : List.of("", "Missing", "UI, Board")) {
      final String filtered = mvc.perform(get(path + "/entries").param("category", invalid))
          .andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
      assertThat(filtered).doesNotContain(path + "/new");
      mvc.perform(get(path + "/new").param("category", invalid))
          .andExpect(status().isBadRequest());
      mvc.perform(post(path + "/new").session(session).param("token", token)
          .param("category", invalid).param("categories", "UI")
          .param("body", "Draft text.")).andExpect(status().isBadRequest())
          .andExpect(content().string(containsString("Choose an existing category")))
          .andExpect(content().string(containsString("Draft text.")));
    }
    mvc.perform(get(path)).andExpect(content().string(
        containsString("data-new-entry=\"" + path + "/new?category=UI\"")));
    mvc.perform(get(path + "/entries").param("category", "ui").param("text", "Keep"))
        .andExpect(content().string(containsString(path + "/new?category=UI&amp;text=Keep")));
    final String draft = mvc.perform(get(path + "/new").param("category", "ui"))
        .andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
    assertThat(draft).containsPattern(READ_ONLY_SUMMARY)
        .contains("New entry in UI", "name=\"category\" value=\"UI\"")
        .containsSubsequence(">Create entry</button>", "name=\"body\"", ">Create entry</button>")
        .doesNotContain("name=\"categories\"", ">Save entry</button>", "entry-delete");
    mvc.perform(post(path + "/new").session(session).param("token", token)
        .param("category", "UI").param("summary", "Keep filters").param("body", " "))
        .andExpect(status().isBadRequest())
        .andExpect(content().string(containsString("Enter the entry text.")))
        .andExpect(content().string(containsString("New entry in UI")))
        .andExpect(content().string(containsString("Keep filters")));
    assertThat(catalog.getMemories()).isEmpty();
    final String fact = "Keep filters\n" + "📝".repeat(186);
    final MvcResult created = mvc.perform(post(path + "/new").session(session)
        .param("token", token).param("summary", "Ignored")
        .param("category", " ui ").param("categories", "Board").param("body", fact)
        .param("text", "Keep")).andReturn();
    final MemoryDbo entry = catalog.getMemories().iterator().next();
    final String url = path + "?entry=" + entry.entryId();
    assertThat(created.getResponse().getRedirectedUrl()).isEqualTo(url + "&category=UI&text=Keep");
    assertThat(entry.category()).containsExactly("UI");
    assertThat(entry.isFact()).isTrue();
    assertThat(entry.memorySummary()).isEqualTo("Keep filters");
    final Path file = boards.boardCheckoutDirectory(board).resolve(CanaiDirectory.NAME)
        .resolve("memories").resolve(entry.memoryId());
    assertThat(Files.readString(file)).contains("Keep filters").doesNotContain("\"title\"");
    final String edit = mvc.perform(get(url).flashAttrs(created.getFlashMap()))
        .andReturn().getResponse().getContentAsString();
    assertThat(edit).containsPattern(READ_ONLY_SUMMARY)
        .contains("199 characters", "Entry saved.").doesNotContain("Create and new");
    mvc.perform(post(path).session(session).param("token", token)
        .param("entry", entry.entryId().toString()).param("revision", entry.revision())
        .param("summary", "Filter persistence")
        .param("categories", "Board").param("body", fact + "!")).andExpect(redirectedUrl(url));
    catalog.refresh();
    final MemoryDbo edited = catalog.find(entry.entryId()).orElseThrow();
    assertThat(edited.category()).containsExactly("Board");
    assertThat(edited.memorySummary()).isEqualTo("Filter persistence");
    assertThat(edited.isFact()).isFalse();
    assertThat(Files.readString(file)).contains("Filter persistence").doesNotContain("\"title\"");
    mvc.perform(post(path).session(session).param("token", token)
        .param("entry", entry.entryId().toString()).param("revision", entry.revision())
        .param("categories", "UI")
        .param("body", "Do not lose this."))
        .andExpect(status().isConflict())
        .andExpect(content().string(containsString("Do not lose this.")))
        .andExpect(content().string(containsString("Filter persistence")));
    assertThat(catalog.find(entry.entryId())).contains(edited);
  }

  @Test
  void deletesOnlyTheConfirmedProductAndKeepsTheEntryFilters(@Autowired MockMvc mvc,
      @Autowired BoardBaseService boards, @Autowired BoardMemoryManager knowledge)
      throws Exception {
    final BoardBaseDbo board = register(boards, "delete-entry");
    final MemoryService catalog = knowledge.forBoard(board);
    final MemoryDbo keep = catalog.createProduct("Filters", List.of("UI"), "Keep search.");
    final MemoryDbo remove = catalog.createProduct("Filters", List.of("UI"), "Save category.");
    final String path = "/r/delete-entry/knowledge/entries";
    final String action = path + "/" + remove.entryId() + "/delete";
    final String filtered = path + "?category=UI&text=Save";
    final MockHttpSession session = new MockHttpSession();
    final String token = FormToken.forSession(session);
    final String html = mvc.perform(get(filtered).session(session)).andExpect(status().isOk())
        .andReturn().getResponse().getContentAsString();
    assertThat(html).containsSubsequence("id=\"knowledge-editor\"", "</form>", "Delete entry",
        "id=\"entry-delete\"", "action=\"" + action + "\"", "name=\"token\"", token,
        "name=\"category\" value=\"UI\"", "name=\"text\" value=\"Save\"", remove.revision(),
        "name=\"confirm\"", "required", "Filters", "Confirm deletion");
    mvc.perform(post(action).session(session).param("token", token)
        .param("revision", remove.revision())).andExpect(status().isBadRequest())
        .andExpect(model().attribute("field", "confirm"))
        .andExpect(content().string(containsString("data-form-error-for=\"entry-delete\"")));
    assertThat(catalog.find(remove.entryId())).contains(remove);

    final MvcResult deleted = mvc.perform(post(action).session(session).param("token", token)
        .param("revision", remove.revision()).param("confirm", "true")
        .param("category", "UI").param("text", "Save"))
        .andExpect(redirectedUrl(filtered)).andReturn();
    final String result = mvc.perform(get(filtered).session(session)
        .flashAttrs(deleted.getFlashMap())).andExpect(status().isOk())
        .andReturn().getResponse().getContentAsString();
    assertThat(result).contains("Entry deleted.", "No entries match these filters.")
        .doesNotContain("entry-delete");
    mvc.perform(post(action).session(session).param("token", token)
        .param("revision", remove.revision()).param("confirm", "true"))
        .andExpect(status().isConflict());
    assertThat(MemoryService.products(boards.boardCheckoutDirectory(board)).getMemories())
        .containsExactly(keep);
  }

  @Test
  void protectsEntryDeletionAgainstInvalidSessionsStaleViewsAndDisabledKnowledge(
      @Autowired MockMvc mvc, @Autowired BoardBaseService boards,
      @Autowired BoardMemoryManager knowledge, @Autowired BoardSettingsManager settings)
      throws Exception {
    final BoardBaseDbo board = register(boards, "protected-entry");
    final MemoryService catalog = knowledge.forBoard(board);
    final MemoryDbo saved = catalog.createProduct("Filters", List.of("UI"), "Remember search.");
    final String path = "/r/protected-entry/knowledge/entries";
    final String action = path + "/" + saved.entryId() + "/delete";
    final MockHttpSession session = new MockHttpSession();
    final String token = FormToken.forSession(session);
    mvc.perform(post(action).session(session).param("token", "wrong")
        .param("revision", saved.revision()).param("confirm", "true"))
        .andExpect(status().isForbidden());
    mvc.perform(post(action).session(session).param("token", token)
        .param("revision", "stale").param("confirm", "true"))
        .andExpect(status().isConflict())
        .andExpect(model().attribute("errorForm", "entry-delete"))
        .andExpect(model().attribute("selected", saved));
    settings.knowledgeEnabled(board, false);
    assertThat(mvc.perform(get(path)).andExpect(status().isOk())
        .andReturn().getResponse().getContentAsString()).contains("Remember search.")
        .doesNotContain("entry-delete");
    mvc.perform(post(action).session(session).param("token", token)
        .param("revision", saved.revision()).param("confirm", "true"))
        .andExpect(status().isConflict());
    assertThat(catalog.find(saved.entryId())).contains(saved);
  }

  @Test
  void editsLegacySummaryAndKeepsLinksAndReviewLabels(@Autowired MockMvc mvc,
      @Autowired BoardBaseService boards, @Autowired BoardMemoryManager knowledge,
      @Autowired BoardTicketManager tickets, @Autowired BoardSettingsManager settings)
      throws Exception {
    final BoardBaseDbo board = register(boards, "legacy-summary");
    settings.saveBoardSettings(board, BoardSettingsDbo.builder()
        .maxFactCharacters(Optional.of(10)).build());
    final MemoryService catalog = knowledge.forBoard(board);
    final UUID id = UUID.randomUUID();
    final Path file = Files.createDirectories(boards.boardCheckoutDirectory(board)
        .resolve(CanaiDirectory.NAME).resolve("memories")).resolve("moved.md");
    Files.writeString(file, """
        canai-product-v1\t{"id":"%s","key":"old.md","title":"Zulu","summary":"alpha"}
        Board
        Original body.""".formatted(id));
    catalog.refresh();
    final MemoryDbo original = catalog.find(id).orElseThrow();
    final TicketGitRepoStorage store = tickets.forBoard(board);
    final EngineChoice engine = new EngineChoice("codex", null, null);
    final TicketId ticket = store.tickets().createTicket(new TicketDraft("Refresh", "",
        TicketPriority.MEDIUM, false, engine, engine)).id();
    store.memories().connect(ticket, "old.md", "Editor");
    store.memories().connect(ticket, id.toString(), "Editor");
    final MemoryDbo second = catalog.createProduct("Beta", List.of("Board"), "Another body.");
    final String path = "/r/legacy-summary/knowledge";
    final String html = mvc.perform(get(path + "/entries")).andExpect(status().isOk())
        .andExpect(model().attribute("entries", List.of(original, second)))
        .andReturn().getResponse().getContentAsString();
    assertThat(html).doesNotContainPattern(READ_ONLY_SUMMARY)
        .contains(">alpha</a>", "Original body.", "Summary or entry text")
        .doesNotContain("Zulu", "name=\"title\"");
    final List<MemoryDbo> products = List.of(original, second);
    assertThat(products).filteredOn(new KnowledgeFilter("", "Zulu")::matches).isEmpty();
    for (final String query : List.of("ALPHA", "original")) {
      assertThat(products).filteredOn(new KnowledgeFilter("", query)::matches)
          .containsExactly(original);
    }
    knowledge.suggestionsForBoard(board).submit(new MemoryProposal.Update("old.md", List.of(),
        List.of(), "Suggested edit."), Optional.empty());
    final MockHttpSession session = new MockHttpSession();
    mvc.perform(post(path).session(session).param("token", FormToken.forSession(session))
        .param("entry", id.toString()).param("revision", original.revision())
        .param("categories", "Board").param("summary", "Updated label")
        .param("body", "Original body.")).andExpect(redirectedUrl(path + "?entry=" + id));
    catalog.refresh();
    assertThat(catalog.find("old.md")).contains(original.toBuilder()
        .memorySummary("Updated label").build());
    assertThat(Files.readString(file)).doesNotContain("\"title\"");
    assertThat(store.memories().list(ticket)).hasSize(2);
    assertThat(store.unresolvedMemories(catalog)).isEmpty();
    mvc.perform(get(path + "/entries")).andExpect(content().string(
        containsString(">Updated label</a>")));
    mvc.perform(get(path + "/proposals")).andExpect(content().string(
        containsString("<h2>Updated label</h2>")));
    mvc.perform(get(path + "/usage/" + id)).andExpect(content().string(
        containsString("Product knowledge / Updated label")));
  }

  @Test
  void derivesBlankSummaryFromTheFirstNonemptyLine(@Autowired MockMvc mvc,
      @Autowired BoardBaseService boards, @Autowired BoardMemoryManager knowledge)
      throws Exception {
    final BoardBaseDbo board = register(boards, "fallback");
    final MemoryService catalog = knowledge.forBoard(board);
    catalog.createCategory("Board");
    final MockHttpSession session = new MockHttpSession();
    mvc.perform(post("/r/fallback/knowledge/new").session(session)
        .param("token", FormToken.forSession(session)).param("summary", "  ")
        .param("category", "Board").param("body", "\n \r\nFirst label\r\nMore detail"))
        .andExpect(status().is3xxRedirection());
    catalog.refresh();
    assertThat(catalog.getMemories()).extracting(MemoryDbo::memorySummary)
        .containsExactly("First label");
  }

  @Test
  void redirectsOldBookmarksAndReportsMissingEntries(@Autowired MockMvc mvc,
      @Autowired BoardBaseService boards, @Autowired BoardMemoryManager knowledge)
      throws Exception {
    final MemoryService catalog = knowledge.forBoard(register(boards, "old"));
    final MemoryDbo legacy = MemoryDbo.draft("board.md", List.of("Board"), "Keep selections.");
    catalog.saveMemory(legacy);
    catalog.rename(legacy.entryId(), "Filter choices");
    catalog.refresh();
    final String old = "/r/old/memories";
    final String path = "/r/old/knowledge";
    for (final String tab : List.of("", "/new", "/proposals", "/history")) {
      mvc.perform(get(old + tab)).andExpect(redirectedUrl(path + tab));
    }
    final String link = path + "?entry=" + legacy.entryId();
    mvc.perform(get(old).param("memory", "board.md")).andExpect(redirectedUrl(link));
    mvc.perform(get(link)).andExpect(content().string(containsString("Filter choices")));
    mvc.perform(get(old).param("memory", "missing.md"))
        .andExpect(redirectedUrl(path + "?entry=missing"));
    mvc.perform(get(path + "?entry=missing")).andExpect(status().isNotFound())
        .andExpect(content().string(containsString("This entry is unavailable.")));
  }

  @Test
  void keepsReviewDraftAndAppliesRequestedCategoryChanges(@Autowired MockMvc mvc,
      @Autowired BoardBaseService boards, @Autowired BoardMemoryManager knowledge)
      throws Exception {
    final BoardBaseDbo board = register(boards, "edits");
    final MemoryService catalog = knowledge.forBoard(board);
    final MemoryDbo entry = catalog.createProduct("Queues", List.of("Old"), "Existing");
    final UUID proposal = knowledge.suggestionsForBoard(board).submit(new MemoryProposal.Update(
        entry.memoryId(), List.of("New"), List.of("Old"), "Extra"), Optional.empty());
    final MockHttpSession session = new MockHttpSession();
    final String path = "/r/edits/knowledge/proposals";
    final String accept = path + "/" + proposal + "/accept";
    mvc.perform(post(accept).session(session).param("token", FormToken.forSession(session))
        .param("revision", "stale").param("mode", "MERGE").param("applyCategories", "true")
        .param("body", "My draft")).andExpect(status().isConflict())
        .andExpect(content().string(containsString("My draft")))
        .andExpect(content().string(containsString("selected=\"selected\">New (proposed)")));
    mvc.perform(post(accept).session(session).param("token", FormToken.forSession(session))
        .param("revision", entry.revision()).param("mode", "APPEND")
        .param("applyCategories", "true")).andExpect(redirectedUrl(path));
    final MemoryDbo saved = catalog.find(entry.entryId()).orElseThrow();
    assertThat(saved.memory()).isEqualTo("Existing\n\nExtra");
    assertThat(saved.memorySummary()).isEqualTo("Queues");
    assertThat(saved.category()).containsExactly("New");
  }

  @Test
  void filtersAndEditsAdviceWithoutTouchingReviews(@Autowired MockMvc mvc,
      @Autowired BoardBaseService boards, @Autowired BoardMemoryManager knowledge,
      @Autowired BoardTicketManager manager) throws Exception {
    when(startup.ready()).thenReturn(true);
    final BoardBaseDbo board = register(boards, "advice");
    final String path = "/r/advice/knowledge";
    final String lessons = path + "/lessons";
    mvc.perform(get(lessons)).andExpect(status().isOk())
        .andExpect(content().string(containsString("No lessons recorded")));
    final LessonService service = knowledge.lessonsForBoard(board);
    final TicketService tickets = manager.forBoard(board).tickets();
    final EngineChoice engine = new EngineChoice("codex", null, null);
    final TicketDbo ticket = tickets.createTicket(new TicketDraft("Filter", "",
        TicketPriority.MEDIUM, false, engine, engine));
    tickets.saveTicket(ticket.toBuilder().status(TicketStatus.DONE).build());
    final KnowledgeOrigin origin = new KnowledgeOrigin(ticket.id(), UUID.randomUUID(),
        "a".repeat(40));
    final LessonDbo lesson = service.create("Delayed response", "Use a fake clock.",
        List.of("Timing"), Optional.of(origin));
    service.create("Another lesson", "Use a mock.", List.of("HTTP"), Optional.empty());
    knowledge.forBoard(board).createCategory("Empty");
    final MemorySuggestionService reviews = knowledge.suggestionsForBoard(board);
    reviews.submit(new MemoryProposal.Create("filter.md", List.of("UI"), "Keep filters."),
        Optional.of(ticket.id()));
    final MemorySuggestionService.Queue queue = reviews.queue();
    mvc.perform(get(path + "/new").param("category", "Empty")).andExpect(status().isOk())
        .andExpect(content().string(containsString("Timing")))
        .andExpect(content().string(containsString("Empty")))
        .andExpect(content().string(containsString("Proposed (1)")));
    mvc.perform(get("/r/advice/tickets/new")).andExpect(status().isOk())
        .andExpect(content().string(containsString("value=\"Timing\"")))
        .andExpect(content().string(containsString("value=\"Empty\"")));
    mvc.perform(get(lessons).param("category", "Empty"))
        .andExpect(content().string(containsString("No lessons match")));
    final String html = mvc.perform(get(lessons).param("category", " timing "))
        .andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
    assertThat(html).doesNotContainPattern(READ_ONLY_SUMMARY)
        .contains("Delayed response", "Use a fake clock.", origin.source(),
            origin.exchange().toString(), "/r/advice/tickets/" + ticket.id(), "cannot override")
        .doesNotContain("Another lesson", "data-rewrite-fact")
        .containsSubsequence("id=\"knowledge-editor\"", ">Save lesson</button>", "name=\"summary\"",
            "id=\"lesson-body\"", ">Save lesson</button>", "</form>", "id=\"lesson-delete\"")
        .containsOnlyOnce(">Confirm deletion</button>");
    final String action = lessons + "/" + lesson.entryId();
    final MockHttpSession session = new MockHttpSession();
    final String token = FormToken.forSession(session);
    for (final String invalid : List.of(" ", "Timing, HTTP")) {
      mvc.perform(post(action + "/save").session(session).param("token", token)
          .param("revision", lesson.revision().toString()).param("summary", "Updated advice")
          .param("body", "Delay the first response.").param("categories", invalid))
          .andExpect(status().isBadRequest())
          .andExpect(content().string(containsString("Delay the first response.")));
    }
    assertThat(service.find(lesson.entryId())).contains(lesson);
    mvc.perform(post(action + "/save").session(session).param("token", token)
        .param("revision", lesson.revision().toString()).param("summary", "Updated advice")
        .param("body", "Delay the first response.").param("categories", "timing")
        .param("category", "Timing")).andExpect(redirectedUrl(
            lessons + "?lesson=" + lesson.entryId() + "&category=Timing"));
    final LessonDbo edited = service.find(lesson.entryId()).orElseThrow();
    assertThat(edited.origin()).isEqualTo(origin);
    assertThat(edited.summary()).isEqualTo("Updated advice");
    assertThat(edited.categories()).containsExactly("Timing");
    assertThat(edited.content()).isEqualTo("Delay the first response.");
    mvc.perform(post(action + "/delete").session(session).param("token", token)
        .param("revision", edited.revision().toString())).andExpect(status().isBadRequest());
    mvc.perform(post(action + "/delete").session(session).param("token", token)
        .param("revision", lesson.revision().toString()).param("confirm", "true"))
        .andExpect(status().isConflict());
    mvc.perform(post(action + "/delete").session(session).param("token", token)
        .param("revision", edited.revision().toString()).param("confirm", "true")
        .param("category", "Timing")).andExpect(redirectedUrl(lessons + "?category=Timing"));
    assertThat(service.find(lesson.entryId())).isEmpty();
    assertThat(reviews.queue()).isEqualTo(queue);
    assertThat(reviews.history()).isEmpty();
    assertThat(reviews.counts().get(ticket.id()).total()).isEqualTo(1);
    mvc.perform(get(lessons)).andExpect(content().string(containsString("Origin unavailable.")));
  }

  @Test
  void comparesKnowledgeVersionsAndKeepsHistoryReadableWhenDisabled(@Autowired MockMvc mvc,
      @Autowired BoardBaseService boards, @Autowired BoardMemoryManager knowledge,
      @Autowired BoardSettingsManager settings) throws Exception {
    when(startup.ready()).thenReturn(true);
    final BoardBaseDbo board = register(boards, "filters");
    final MemoryService products = knowledge.forBoard(board);
    final MemoryDbo product = products.createProduct("Saved filters", List.of("Board"),
        "Remember the selected category.");
    final LessonService lessons = knowledge.lessonsForBoard(board);
    final LessonDbo lesson = lessons.create("Test filter changes", "Use a controlled clock.",
        List.of("Board"), Optional.empty());
    final KnowledgeVersion pin = knowledge.current(board);
    final KnowledgeStatistics stats = new KnowledgeStatistics(boards.boardCheckoutDirectory(board));
    final Set<UUID> both = Set.of(product.entryId(), lesson.entryId());
    stats.rate(pin.snapshot(), UUID.randomUUID(), Map.of(product.entryId(), 4, lesson.entryId(), 2));
    final EngineChoice engine = new EngineChoice("codex", null, null);
    final TicketId ticket = new TicketId("CA-261220-ABC234");
    final OffsetDateTime at = OffsetDateTime.parse("2026-12-20T10:15Z");
    for (int i = 0; i < 3; i++) {
      final TicketPromptRequestDbo request = new TicketPromptRequestDbo(ticket, UUID.randomUUID(),
          i == 0 ? PromptType.DESIGN : PromptType.IMPLEMENTATION, "Prompt", engine,
          at.plusMinutes(i), Optional.of(pin.revision()));
      final String message = i == 0 ? "{}" : i == 1 ? "{\"usedKnowledge\":[]}"
          : "{\"usedKnowledge\":[\"" + product.entryId() + "\",\"" + lesson.entryId() + "\"]}";
      final TicketPromptResponseDbo response = new TicketPromptResponseDbo(ticket, request.id(),
          true, message, request.timestamp(), Optional.empty(), Optional.empty(), Optional.empty());
      stats.observe(pin, both, request, Optional.of(response));
    }
    products.saveMemory(product.toBuilder().memorySummary("Keep board filters")
        .memory("Restore the selected category when the board reopens.").build());
    lessons.update(lesson.entryId(), "Verify filter changes", lesson.content(), lesson.categories());
    final String path = "/r/filters/knowledge";
    for (final UUID id : both) {
      final String editor = path + (id.equals(product.entryId()) ? "/entries" : "/lessons");
      final String url = path + "/usage/" + id;
      mvc.perform(get(editor)).andExpect(status().isOk())
          .andExpect(content().string(containsString(url)));
      final String html = mvc.perform(get(url)).andExpect(status().isOk()).andReturn()
          .getResponse().getContentAsString();
      assertThat(html).contains("Previous 1", "Unrated", "Insufficient data", "50%",
          "Usage history (3)", "no report", "unused", ticket.value(), "codex",
          id.equals(product.entryId()) ? "4 / 5" : "2 / 5");
    }
    settings.knowledgeEnabled(board, false);
    mvc.perform(get(path + "/usage/" + product.entryId())).andExpect(status().isOk())
        .andExpect(content().string(containsString("Collection is paused")))
        .andExpect(content().string(containsString("50%")));
  }

  private BoardBaseDbo register(BoardBaseService boards, String id) throws Exception {
    final Path checkout = Files.createDirectories(runtime.resolve("boards/" + id + "/checkout"));
    Files.createDirectories(checkout.resolveSibling("board"));
    Files.writeString(checkout.getParent().resolve("settings.yml"),
        "id: " + id + "\nname: Board " + id + "\ngitPath: fixture\n");
    return boards.find(id).orElseThrow();
  }

  @Test
  void manuallyMergesIntoAnExistingCategoryWithoutDiscovery(@Autowired MockMvc mvc,
      @Autowired BoardBaseService boards, @Autowired BoardMemoryManager knowledge,
      @Autowired BoardSettingsManager settings) throws Exception {
    final BoardBaseDbo board = register(boards, "manual");
    final MemoryService catalog = knowledge.forBoard(board);
    final String editor = "/r/manual/knowledge/categories";
    final String merge = "/r/manual/knowledge/merges/manual";
    final MockHttpSession session = new MockHttpSession();
    final String token = FormToken.forSession(session);
    catalog.createCategory("UI");
    assertThat(mvc.perform(get(editor)).andReturn().getResponse().getContentAsString())
        .doesNotContain(merge);
    catalog.createCategory("Design");
    final String html = mvc.perform(get(editor).param("category", "UI")).andExpect(status().isOk())
        .andReturn().getResponse().getContentAsString();
    assertThat(html).contains(merge, "Merge and delete", "Choose a category", "Existing UUID references",
        "<option value=\"Design\"").doesNotContain("<option value=\"UI\"");
    mvc.perform(post(merge).session(session).param("token", "wrong").param("category", "UI")
        .param("categoryId", catalog.aliases().reference("UI"))
        .param("destinationId", catalog.aliases().reference("Design"))
        .param("revision", "").param("expectedColor", "").param("destination", "Design"))
        .andExpect(status().isForbidden());
    mvc.perform(post(merge).session(session).param("token", token).param("category", "UI")
        .param("categoryId", catalog.aliases().reference("UI"))
        .param("destinationId", catalog.aliases().reference("UI"))
        .param("revision", "").param("expectedColor", "").param("destination", "UI"))
        .andExpect(status().isBadRequest())
        .andExpect(content().string(containsString("data-form-error-for=\"manual-merge\"")))
        .andExpect(content().string(containsString("data-error-for=\"destination\"")));
    mvc.perform(post(merge).session(session).param("token", token).param("category", "UI")
        .param("categoryId", catalog.aliases().reference("UI"))
        .param("destinationId", catalog.aliases().reference("Design"))
        .param("revision", "").param("expectedColor", "").param("destination", "Unknown"))
        .andExpect(status().isConflict());
    settings.knowledgeEnabled(board, false);
    assertThat(mvc.perform(get(editor)).andReturn().getResponse().getContentAsString())
        .doesNotContain(merge);
    mvc.perform(post(merge).session(session).param("token", token).param("category", "UI")
        .param("categoryId", catalog.aliases().reference("UI"))
        .param("destinationId", catalog.aliases().reference("Design"))
        .param("revision", "").param("expectedColor", "").param("destination", "Design"))
        .andExpect(status().isConflict());
    assertThat(catalog.listCategories()).containsExactly("Design", "UI");
    settings.knowledgeEnabled(board, true);
    mvc.perform(post(merge).session(session).param("token", token).param("category", "UI")
        .param("categoryId", catalog.aliases().reference("UI"))
        .param("destinationId", catalog.aliases().reference("Design"))
        .param("revision", "").param("expectedColor", "").param("destination", "Design"))
        .andExpect(redirectedUrl(editor + "?category=Design"));
    assertThat(catalog.listCategories()).containsExactly("Design");
    mvc.perform(get(editor).param("category", "UI")).andExpect(status().isNotFound());
    mvc.perform(get(editor).param("category", "Design")).andExpect(status().isOk())
        .andExpect(content().string(containsString("<h2>Design</h2>")));
  }

  @Test
  void reviewsMovesAndDeletesWholeCategories(@Autowired MockMvc mvc,
      @Autowired BoardBaseService boards, @Autowired BoardMemoryManager knowledge,
      @Autowired BoardSettingsManager settings) throws Exception {
    final BoardBaseDbo board = register(boards, "removal");
    final MemoryService catalog = knowledge.forBoard(board);
    final LessonService lessons = knowledge.lessonsForBoard(board);
    final String path = "/r/removal/knowledge/category-removal";
    final String editor = "/r/removal/knowledge/categories";
    final MockHttpSession session = new MockHttpSession();
    final String token = FormToken.forSession(session);
    catalog.createCategory("Other");
    catalog.createProduct("Rule", List.of("UI"), "Body");
    lessons.create("Advice", "Details", List.of("UI"), Optional.empty());
    mvc.perform(get(editor).param("category", "UI"))
        .andExpect(content().string(containsString(path + "?category=UI")));
    final MvcResult page = mvc.perform(get(path).param("category", "UI")).andExpect(status().isOk())
        .andExpect(model().attribute("destinations", List.of("Other"))).andReturn();
    assertThat(page.getResponse().getContentAsString())
        .contains("Product knowledge (1)", "Lessons (1)", "Rule", "Advice", "Move all entries")
        .containsSubsequence("class=\"secondary-action\"", editor + "?category=UI", ">Cancel</a>");
    final String revision = page.getModelAndView().getModel().get("revision").toString();
    mvc.perform(post(path + "/delete").session(session).param("token", "bad")
        .param("category", "UI").param("revision", revision).param("confirm", "true"))
        .andExpect(status().isForbidden());
    mvc.perform(post(path + "/delete").session(session).param("token", token)
        .param("category", "UI").param("revision", revision)).andExpect(status().isBadRequest());
    mvc.perform(post(path + "/move").session(session).param("token", token)
        .param("category", "UI").param("revision", revision).param("destination", " ui "))
        .andExpect(status().isBadRequest());
    mvc.perform(post(path + "/move").session(session).param("token", token)
        .param("category", "UI").param("revision", revision).param("destination", " New "))
        .andExpect(redirectedUrl(editor + "?category=New"));
    assertThat(catalog.getMemoriesByCategory(List.of("New"))).hasSize(1);
    assertThat(lessons.byCategory("New")).hasSize(1);
    mvc.perform(post(path + "/delete").session(session).param("token", token)
        .param("category", "New").param("revision", revision).param("confirm", "true"))
        .andExpect(status().isConflict());
    final String current = mvc.perform(get(path).param("category", "New")).andReturn()
        .getModelAndView().getModel().get("revision").toString();
    settings.knowledgeEnabled(board, false);
    assertThat(mvc.perform(get(editor)).andReturn().getResponse().getContentAsString())
        .doesNotContain(path);
    mvc.perform(post(path + "/delete").session(session).param("token", token)
        .param("category", "New").param("revision", current).param("confirm", "true"))
        .andExpect(status().isConflict());
    settings.knowledgeEnabled(board, true);
    mvc.perform(post(path + "/delete").session(session).param("token", token)
        .param("category", "New").param("revision", current).param("confirm", "true"))
        .andExpect(redirectedUrl(editor));
    assertThat(catalog.listCategories()).containsExactly("Other");
    assertThat(catalog.getMemories()).isEmpty();
    assertThat(lessons.list()).isEmpty();
  }

  @Test
  void createsCategoriesWithoutEntriesAndOpensMatchesWithoutEditingThem(@Autowired MockMvc mvc,
      @Autowired BoardBaseService boards, @Autowired BoardMemoryManager knowledge)
      throws Exception {
    when(startup.ready()).thenReturn(true);
    final BoardBaseDbo board = register(boards, "catalog");
    final MemoryService catalog = knowledge.forBoard(board);
    final String path = "/r/catalog/knowledge/categories";
    final MockHttpSession session = new MockHttpSession();
    final String token = FormToken.forSession(session);
    mvc.perform(get(path).session(session)).andExpect(status().isOk())
        .andExpect(content().string(containsString("id=\"create-category\"")))
        .andExpect(content().string(containsString("Choose Create")))
        .andExpect(content().string(containsString("action=\"" + path + "/create\"")));
    mvc.perform(post(path + "/create").session(session).param("token", token)
        .param("name", "  Release  notes  "))
        .andExpect(redirectedUrl(path + "?category=Release+notes"))
        .andExpect(flash().attribute("knowledgeNotice", "Category created."));
    catalog.refresh();
    assertThat(catalog.getMemories()).isEmpty();
    assertThat(catalog.listCategories()).containsExactly("Release notes");
    mvc.perform(get("/r/catalog/tickets/new")).andExpect(status().isOk())
        .andExpect(content().string(containsString("<option value=\"Release notes\"")));

    catalog.saveCategory("Release notes", "", "", "Check the changelog.", "#123abc");
    catalog.createCategory("Design");
    mvc.perform(post(path + "/create").session(session).param("token", token)
        .param("name", "ＲELEASE  notes").param("instructions", "Overwrite")
        .param("noColor", "true"))
        .andExpect(redirectedUrl(path + "?category=Release+notes"))
        .andExpect(flash().attribute("knowledgeNotice", containsString("existing category")));
    catalog.refresh();
    assertThat(catalog.listCategories()).containsExactly("Design", "Release notes");
    mvc.perform(get(path).param("category", "Release notes")).andExpect(status().isOk())
        .andExpect(content().string(containsString("id=\"create-category\"")))
        .andExpect(content().string(containsString("<h2>Release notes</h2>")))
        .andExpect(content().string(containsString("Check the changelog.")))
        .andExpect(content().string(containsString("name=\"expectedColor\" value=\"#123abc\"")));
  }

  @Test
  void rejectsInvalidCategoryCreationWithoutChangingTheCatalog(@Autowired MockMvc mvc,
      @Autowired BoardBaseService boards, @Autowired BoardMemoryManager knowledge)
      throws Exception {
    final BoardBaseDbo board = register(boards, "names");
    final String create = "/r/names/knowledge/categories/create";
    final MockHttpSession session = new MockHttpSession();
    final String token = FormToken.forSession(session);
    mvc.perform(post(create).session(session).param("token", "wrong").param("name", "Private"))
        .andExpect(status().isForbidden());
    for (final String name : List.of("", "   ", "UI, API", "UI\nAPI", "x".repeat(257))) {
      mvc.perform(post(create).session(session).param("token", token).param("name", name))
          .andExpect(status().isBadRequest())
          .andExpect(model().attribute("categoryName", name))
          .andExpect(content().string(containsString("without commas")));
    }
    assertThat(knowledge.forBoard(board).listCategories()).isEmpty();
  }

  @Test
  void renamesOnlyTheReviewedIdentityWhileKnowledgeIsEnabled(@Autowired MockMvc mvc,
      @Autowired BoardBaseService boards, @Autowired BoardMemoryManager knowledge,
      @Autowired BoardSettingsManager settings) throws Exception {
    final BoardBaseDbo board = register(boards, "rename");
    final MemoryService catalog = knowledge.forBoard(board);
    catalog.createCategory("ui");
    final String id = catalog.aliases().reference("ui");
    final String path = "/r/rename/knowledge/categories";
    final MockHttpSession session = new MockHttpSession();
    final String token = FormToken.forSession(session);
    final String html = mvc.perform(get(path)).andExpect(status().isOk()).andReturn()
        .getResponse().getContentAsString();
    assertThat(html).contains("rename-category", "Rename category", id)
        .doesNotContain("merge-category");
    mvc.perform(post(path + "/rename").session(session).param("token", token)
        .param("categoryId", id).param("category", "ui").param("name", "UI"))
        .andExpect(status().isOk()).andExpect(content().string("UI"));
    mvc.perform(post(path + "/rename").session(session).param("token", token)
        .param("categoryId", id).param("category", "ui").param("name", "Stale"))
        .andExpect(status().isConflict());
    settings.knowledgeEnabled(board, false);
    assertThat(mvc.perform(get(path)).andReturn().getResponse().getContentAsString())
        .doesNotContain("rename-category");
    mvc.perform(post(path + "/rename").session(session).param("token", token)
        .param("categoryId", id).param("category", "UI").param("name", "Blocked"))
        .andExpect(status().isConflict());
    catalog.refresh();
    assertThat(catalog.listCategories()).containsExactly("UI");
    assertThat(catalog.aliases().reference("UI")).isEqualTo(id);
  }

  @Test
  void editsAndClearsOptionalCategoryInstructions(@Autowired MockMvc mvc,
      @Autowired BoardBaseService boards, @Autowired BoardMemoryManager knowledge)
      throws Exception {
    final BoardBaseDbo board = register(boards, "guidance");
    final String path = "/r/guidance/knowledge/categories";
    final MemoryService catalog = knowledge.forBoard(board);
    mvc.perform(get(path)).andExpect(status().isOk())
        .andExpect(content().string(containsString("No categories yet")));
    catalog.createCategory("UI");
    final String categoryId = catalog.aliases().reference("UI");
    knowledge.lessonsForBoard(board).create("Advice", "Body", List.of("Accessibility"),
        Optional.empty());
    catalog.createProduct("Policy", List.of("Design"), "Rule");
    mvc.perform(get(path).param("category", "UI")).andExpect(status().isOk())
        .andExpect(content().string(containsString("Category instructions")))
        .andExpect(content().string(containsString("Accessibility")))
        .andExpect(content().string(containsString("Design")))
        .andExpect(content().string(containsString("combine instructions")))
        .andExpect(content().string(containsString("No category takes priority")));
    final MockHttpSession session = new MockHttpSession();
    final String token = FormToken.forSession(session);
    mvc.perform(post(path).session(session).param("categoryId", categoryId)
        .param("token", token)
        .param("category", "UI").param("expectedColor", "").param("color", "#123abc")
        .param("revision", "").param("instructions", "Test menus."))
        .andExpect(redirectedUrl(path + "?category=UI"));
    final String html = mvc.perform(get(path).param("category", "UI")).andReturn()
        .getResponse().getContentAsString();
    assertThat(html).contains("name=\"expectedColor\" value=\"#123abc\"", "type=\"color\"",
        "Test menus.", "No color").containsOnlyOnce("Write with AI")
        .containsSubsequence("id=\"category-editor\"", ">Save category</button>", "name=\"color\"",
            "name=\"instructions\"", ">Save category</button>", "Write with AI", "</form>")
        .doesNotContain("Save instructions", "Save color", "Clear field", "Ask AI");
    final String saved = catalog.categoryInstructions(List.of("UI")).getFirst().revision();
    mvc.perform(post(path).session(session).param("categoryId", categoryId)
        .param("token", token)
        .param("category", "UI").param("expectedColor", "").param("color", "#abcdef")
        .param("revision", saved).param("instructions", "My draft"))
        .andExpect(status().isConflict())
        .andExpect(content().string(containsString("My draft")))
        .andExpect(content().string(containsString("<p>#123abc</p>")))
        .andExpect(content().string(containsString("#abcdef")));
    mvc.perform(post(path).session(session).param("categoryId", categoryId)
        .param("token", token)
        .param("category", "UI").param("expectedColor", "#123abc").param("noColor", "true")
        .param("revision", saved).param("instructions", ""))
        .andExpect(redirectedUrl(path + "?category=UI"));
    assertThat(catalog.categoryColors()).isEmpty();
    mvc.perform(post(path).session(session).param("categoryId", categoryId)
        .param("token", "wrong").param("category", "UI")
        .param("instructions", "Draft").param("revision", "")).andExpect(status().isForbidden());
    mvc.perform(post(path).session(session).param("categoryId", categoryId)
        .param("token", token).param("category", "UI")
        .param("instructions", "A\r\n</textarea>\r\n${ticket.title}").param("revision", ""))
        .andExpect(redirectedUrl(path + "?category=UI"));
    mvc.perform(get(path).param("category", "UI")).andExpect(status().isOk())
        .andExpect(content().string(containsString("A\n&lt;/textarea&gt;\n${ticket.title}")));
    mvc.perform(post(path).session(session).param("categoryId", categoryId)
        .param("token", token).param("category", "UI")
        .param("instructions", "Unsaved edit").param("revision", ""))
        .andExpect(status().isConflict())
        .andExpect(content().string(containsString("Unsaved edit")));
    final String revision = catalog.categoryInstructions(List.of("UI")).getFirst().revision();
    mvc.perform(post(path).session(session).param("categoryId", categoryId)
        .param("token", token).param("category", "UI")
        .param("instructions", "").param("revision", revision))
        .andExpect(redirectedUrl(path + "?category=UI"));
    assertThat(catalog.categoryInstructions(List.of("UI")).getFirst().markdown()).isEmpty();
    mvc.perform(get(path).param("category", "Unknown")).andExpect(status().isNotFound());
  }

  @Test
  void browseCountsFactsAndReferencesAtTheBoardLimit(@Autowired MockMvc mvc,
      @Autowired BoardBaseService boards, @Autowired BoardMemoryManager knowledge,
      @Autowired BoardSettingsManager settings) throws Exception {
    final BoardBaseDbo board = register(boards, "library");
    final MemoryService catalog = knowledge.forBoard(board);
    final String category = "Ticket ordering and priority changes";
    catalog.createProduct("Ordering", List.of(category), "Keep tickets sorted.");
    catalog.createProduct("Priority", List.of(category), "Show urgent tickets first.");
    catalog.createProduct("Navigation", List.of("Keyboard"), "Use arrow keys.");
    catalog.createCategory("Exports");
    settings.saveBoardSettings(board, BoardSettingsDbo.builder()
        .maxFactCharacters(Optional.of(20)).build());

    final String html = mvc.perform(get("/r/library/knowledge")).andExpect(status().isOk())
        .andReturn().getResponse().getContentAsString();
    assertThat(html).contains("All categories, Facts 2, References 1",
        category + ", Facts 1, References 1", "Keyboard, Facts 1, References 0",
        "Exports, Facts 0, References 0");
  }

  @Test
  void opensBrowseRegardlessOfPendingProposals(@Autowired MockMvc mvc,
      @Autowired BoardBaseService boards, @Autowired BoardMemoryManager knowledge,
      @Autowired BoardSettingsManager settings)
      throws Exception {
    final BoardBaseDbo board = register(boards, "landing");
    final MemoryDbo entry = knowledge.forBoard(board)
        .createProduct("Dialogs", List.of("UI"), "Restore focus.");
    final MemorySuggestionService reviews = knowledge.suggestionsForBoard(board);
    final UUID proposal = reviews.submit(new MemoryProposal.Create("menus.md", List.of("UI"),
        "Close on Escape."), Optional.empty());
    final String path = "/r/landing/knowledge";
    mvc.perform(get(path)).andExpect(status().isOk())
        .andExpect(model().attribute("tab", "browse"))
        .andExpect(model().attributeDoesNotExist("selected"))
        .andExpect(content().string(containsString("Restore focus.")))
        .andExpect(content().string(containsString("Proposed (1)")))
        .andExpect(content().string(containsString("href=\"" + path + "/proposals\"")));
    mvc.perform(get(path + "/proposals")).andExpect(status().isOk())
        .andExpect(model().attribute("tab", "proposals"))
        .andExpect(content().string(containsString(path + "/proposals/" + proposal + "/accept")))
        .andExpect(content().string(containsString("href=\"" + path + "/entries\"")));
    mvc.perform(get(path + "/entries")).andExpect(status().isOk())
        .andExpect(model().attribute("selected", entry));
    mvc.perform(get(path).param("entry", entry.entryId().toString())).andExpect(status().isOk())
        .andExpect(model().attribute("selected", entry));
    mvc.perform(get(path).param("category", "UI")).andExpect(status().isOk())
        .andExpect(model().attribute("selected", entry))
        .andExpect(content().string(containsString("href=\"" + path + "/entries\">Clear filters")));
    mvc.perform(get(path).param("text", "focus")).andExpect(status().isOk())
        .andExpect(model().attribute("selected", entry));
    reviews.reject(proposal);
    mvc.perform(get(path)).andExpect(status().isOk())
        .andExpect(model().attribute("tab", "browse"))
        .andExpect(content().string(containsString("Proposed (0)")));
    settings.knowledgeEnabled(board, false);
    final String disabled = mvc.perform(get(path)).andExpect(status().isOk())
        .andReturn().getResponse().getContentAsString();
    assertThat(disabled).contains("Restore focus.", "Export all as HTML", ">View</a>")
        .doesNotContain("New entry", "class=\"read-only-knowledge\" disabled");
  }

  @Test
  void exportsOnlyApprovedTextAndInstructionsAcrossCategories(@Autowired MockMvc mvc,
      @Autowired BoardBaseService boards, @Autowired BoardMemoryManager knowledge)
      throws Exception {
    final BoardBaseDbo board = register(boards, "handbook");
    final MemoryService catalog = knowledge.forBoard(board);
    final MemoryDbo product = catalog.createProduct("Menus", List.of("UI"),
        "Restore focus. </script><script>alert(1)</script>");
    catalog.createProduct("Prepare", List.of("Shipping"), "Wrap fragile items.");
    catalog.createCategory("Guidance");
    catalog.saveCategoryInstructions("Guidance",
        "Use <strong>labels</strong>. /r/team/tickets/CA-261220-ABC234", "");
    knowledge.lessonsForBoard(board).create("Private lesson", "Technical advice",
        List.of("Engineering"), Optional.empty());
    final MemorySuggestionService reviews = knowledge.suggestionsForBoard(board);
    reviews.reject(reviews.submit(new MemoryProposal.Create("one.md", List.of("UI"),
        "Declined idea"), Optional.empty()));
    reviews.submit(new MemoryProposal.Create("two.md", List.of("UI"),
        "Pending idea"), Optional.empty());
    final Path directory = boards.boardCheckoutDirectory(board).resolve(CanaiDirectory.NAME)
        .resolve("memories");
    Files.writeString(directory.resolve("old.md"), "\nLegacy text.");
    Files.writeString(directory.resolve("ambiguous.md"), "UI, Shipping\nAmbiguous text.");
    catalog.refresh();

    final String path = "/r/handbook/knowledge";
    mvc.perform(get(path)).andExpect(status().isOk()).andExpect(model().attribute("total", 4))
        .andExpect(content().string(containsString(path + "/handbook.html")));
    final MvcResult result = mvc.perform(get(path + "/handbook.html")
        .param("category", "UI").param("text", "Menus")).andExpect(status().isOk()).andReturn();
    assertThat(result.getResponse().getHeader("Content-Disposition"))
        .isEqualTo("attachment; filename=knowledge-handbook.html");
    assertThat(result.getResponse().getContentAsString())
        .contains("Menus", "Restore focus.", "Wrap fragile items.", "Guidance</option>",
            "&lt;strong&gt;labels", "&lt;script&gt;", "Uncategorized", "Legacy text.",
            "Ambiguous text.", "@media print")
        .doesNotContain("<script>alert", "Private lesson", "Engineering", "Technical advice",
            "Declined idea", "Pending idea", "/r/team", "CA-261220-ABC234", product.memoryId(),
            product.entryId().toString(), product.revision(), "src=", "href=");
  }

  @Test
  void boardPollTracksProposalsWithoutActiveTickets(@Autowired MockMvc mvc,
      @Autowired BoardBaseService boards, @Autowired BoardMemoryManager knowledge)
      throws Exception {
    when(startup.ready()).thenReturn(true);
    final BoardBaseDbo board = register(boards, "product");
    final MemorySuggestionService reviews = knowledge.suggestionsForBoard(board);
    final String path = "/r/product/";
    final String header = "X-Canai-Board-Revision";
    final MockHttpSession session = new MockHttpSession();
    final MvcResult empty = mvc.perform(get(path).session(session)).andExpect(status().isOk())
        .andExpect(content().string(containsString(">Knowledge</a>"))).andReturn();
    final Object base = empty.getModelAndView().getModel().get("boardRevision");
    final UUID first = reviews.submit(new MemoryProposal.Create("first.md", List.of("UI"),
        "First proposal"), Optional.empty());
    reviews.submit(new MemoryProposal.Create("second.md", List.of("UI"), "Second"),
        Optional.of(new TicketId("CA-261217-ABC234")));
    final MvcResult changed = mvc.perform(get(path).session(session).header(header, base))
        .andExpect(status().isOk())
        .andExpect(content().string(containsString(">Knowledge (2)</a>"))).andReturn();
    final Object current = changed.getModelAndView().getModel().get("boardRevision");
    mvc.perform(get(path).session(session).header(header, current))
        .andExpect(status().isNoContent());
    reviews.reject(first);
    mvc.perform(get(path).session(session).header(header, current)).andExpect(status().isOk())
        .andExpect(content().string(containsString(">Knowledge (1)</a>")));
  }

  @Test
  void preservesAnEditedResultWhenTheQueueAdvances(@Autowired MockMvc mvc,
      @Autowired BoardBaseService boards, @Autowired BoardMemoryManager knowledge)
      throws Exception {
    final BoardBaseDbo board = register(boards, "queue");
    final MemorySuggestionService reviews = knowledge.suggestionsForBoard(board);
    final MemoryService catalog = knowledge.forBoard(board);
    final MemoryDbo lost = catalog.createProduct("Lost", List.of("UI"), "Original");
    final UUID suggestion = reviews.submitAll(List.of(
        new MemoryProposal.Create("first.md", List.of("UI"), "Original suggestion"),
        new MemoryProposal.Update(lost.memoryId(), List.of(), List.of(), "Second suggestion")),
        Optional.empty()).getFirst();
    catalog.deleteMemory(lost);
    final String path = "/r/queue/knowledge/proposals";
    final MockHttpSession session = new MockHttpSession();
    final String accept = path + "/" + suggestion + "/accept";
    final String token = FormToken.forSession(session);
    mvc.perform(post(accept).session(session).param("token", token)
        .param("body", "Human edit.")).andExpect(redirectedUrl(path));
    mvc.perform(post(accept).session(session).param("token", token)
        .param("body", "Later draft.")).andExpect(status().isConflict())
        .andExpect(content().string(containsString("Later draft.")))
        .andExpect(content().string(containsString("missing from the board")))
        .andExpect(content().string(containsString("Second suggestion")));
    assertThat(knowledge.forBoard(board).find("first.md").orElseThrow().memory())
        .isEqualTo("Human edit.");
  }

  @Test
  void offersAllAndTheCurrentCategoryForLiveFiltering(@Autowired MockMvc mvc,
      @Autowired BoardBaseService boards, @Autowired BoardMemoryManager knowledge)
      throws Exception {
    final BoardBaseDbo board = register(boards, "choices");
    final MemoryService catalog = knowledge.forBoard(board);
    catalog.createProduct("Dialogs", List.of("UI"), "Restore focus.");
    catalog.createCategory("Testing");
    final String path = "/r/choices/knowledge/entries";
    final String all = mvc.perform(get(path)).andExpect(status().isOk())
        .andReturn().getResponse().getContentAsString();
    assertThat(all).contains("data-knowledge-choice", "aria-labelledby=\"entry-category-label\"",
        "value=\"\" selected=\"selected\">All", "value=\"Testing\"", "value=\"UI\"")
        .doesNotContain(">Filter</button>");
    final String missing = mvc.perform(get(path).param("category", "Former"))
        .andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
    assertThat(missing).contains("value=\"Former\" selected", "No entries match")
        .doesNotContain("value=\"\" selected");
  }

  @Test
  void combinesTextAndCategoryAndKeepsOnlyMatchingFiltersAfterEdits(@Autowired MockMvc mvc,
      @Autowired BoardBaseService boards, @Autowired BoardMemoryManager knowledge)
      throws Exception {
    final BoardBaseDbo board = register(boards, "search");
    final MemoryService catalog = knowledge.forBoard(board);
    final MemoryDbo entry = catalog.createProduct("Dialogs", List.of("UI"), "Restore focus.");
    catalog.createProduct("Menus", List.of("UI"), "Keyboard shortcuts.");
    catalog.createProduct("Tests", List.of("Testing"), "Check focus.");
    final String path = "/r/search/knowledge";
    final String selected = path + "?entry=" + entry.entryId();
    final String html = mvc.perform(get(path).param("category", "ui").param("text", " FOCUS "))
        .andExpect(status().isOk()).andExpect(model().attribute("selected", entry))
        .andReturn().getResponse().getContentAsString();
    assertThat(html).contains(selected + "&amp;category=UI&amp;text=FOCUS", "Clear filters",
        "name=\"text\" value=\"FOCUS\"", "value=\"UI\" selected=\"selected\"")
        .doesNotContain(">Menus<", ">Tests<");
    mvc.perform(get(path).param("text", "unknown")).andExpect(status().isOk())
        .andExpect(model().attributeDoesNotExist("selected"))
        .andExpect(content().string(containsString("No entries match")));
    final MockHttpSession session = new MockHttpSession();
    mvc.perform(post(path).session(session).param("token", FormToken.forSession(session))
        .param("entry", entry.entryId().toString()).param("revision", entry.revision())
        .param("category", "UI").param("text", "focus").param("summary", "Dialogs")
        .param("categories", "UI").param("body", "Close on Escape."))
        .andExpect(redirectedUrl(selected + "&category=UI"));
  }

  @Test
  void filtersLessonAdviceAndKeepsSearchAfterDeletion(@Autowired MockMvc mvc,
      @Autowired BoardBaseService boards, @Autowired BoardMemoryManager knowledge)
      throws Exception {
    final BoardBaseDbo board = register(boards, "advice-search");
    final LessonService lessons = knowledge.lessonsForBoard(board);
    final LessonDbo lesson = lessons.create("Dialogs", "Restore focus.", List.of("UI"),
        Optional.empty());
    lessons.create("Menus", "Use shortcuts.", List.of("UI"), Optional.empty());
    lessons.create("Keyboard", "Check focus.", List.of("Testing"), Optional.empty());
    final String path = "/r/advice-search/knowledge/lessons";
    mvc.perform(get(path).param("text", "focus").param("category", "UI"))
        .andExpect(status().isOk()).andExpect(model().attribute("lessons", List.of(lesson)))
        .andExpect(content().string(containsString(
            "lesson=" + lesson.entryId() + "&amp;text=focus")));
    final MockHttpSession session = new MockHttpSession();
    mvc.perform(post(path + "/" + lesson.entryId() + "/delete").session(session)
        .param("token", FormToken.forSession(session))
        .param("revision", lesson.revision().toString())
        .param("confirm", "true").param("category", "UI").param("text", "focus"))
        .andExpect(redirectedUrl(path + "?category=UI&text=focus"));
    mvc.perform(get(path).param("text", "focus").param("category", "UI"))
        .andExpect(status().isOk()).andExpect(model().attributeDoesNotExist("selected"))
        .andExpect(content().string(containsString("No lessons match")));
  }

  @Test
  void opensAndFiltersCachedLessonsWithTheCatalogUnavailableOnDisk(@Autowired MockMvc mvc,
      @Autowired BoardBaseService boards, @Autowired BoardMemoryManager knowledge)
      throws Exception {
    final BoardBaseDbo board = register(boards, "cached");
    final LessonService lessons = knowledge.lessonsForBoard(board);
    lessons.create("Build advice", "Run tests", List.of("Build"), Optional.empty());
    lessons.create("Layout advice", "Check spacing", List.of("UI"), Optional.empty());
    final Path data = boards.boardCheckoutDirectory(board);
    final Path directory = data.resolve(CanaiDirectory.NAME).resolve("lessons");
    Files.move(directory, data.resolve("offline"));
    final String path = "/r/cached/knowledge/lessons";
    mvc.perform(get(path)).andExpect(status().isOk())
        .andExpect(content().string(containsString("Build advice")))
        .andExpect(content().string(containsString("Layout advice")));
    final String filtered = mvc.perform(get(path).param("category", "build"))
        .andExpect(status().isOk()).andExpect(model().attribute("catalog", List.of("Build", "UI")))
        .andReturn().getResponse().getContentAsString();
    assertThat(filtered).contains("Build advice").doesNotContain("Layout advice");
  }

  @Test
  void scopesLessonLinksAndMutationsToTheBoard(@Autowired MockMvc mvc,
      @Autowired BoardBaseService boards, @Autowired BoardMemoryManager knowledge)
      throws Exception {
    final BoardBaseDbo board = register(boards, "one");
    register(boards, "two");
    final LessonService service = knowledge.lessonsForBoard(board);
    final KnowledgeOrigin origin = new KnowledgeOrigin(new TicketId("CA-261218-ABC234"),
        UUID.randomUUID(), "4".repeat(40));
    final LessonDbo lesson = service.create("Missing ticket", "Original", List.of("UI"),
        Optional.of(origin));
    final String path = "/r/one/knowledge/lessons";
    final String other = "/r/two/knowledge/lessons";
    final String key = "/" + lesson.entryId();
    final String html = mvc.perform(get(path)).andExpect(status().isOk())
        .andReturn().getResponse().getContentAsString();
    assertThat(html).contains(origin.ticketId() + " (unavailable)")
        .doesNotContain("/tickets/" + origin.ticketId());
    mvc.perform(get(other).param("lesson", lesson.entryId().toString()))
        .andExpect(status().isNotFound());
    final MockHttpSession session = new MockHttpSession();
    final String token = FormToken.forSession(session);
    mvc.perform(post(path + key + "/delete").session(session).param("token", "wrong")
        .param("revision", lesson.revision().toString()).param("confirm", "true"))
        .andExpect(status().isForbidden());
    mvc.perform(post(other + key + "/delete").session(session).param("token", token)
        .param("revision", lesson.revision().toString()).param("confirm", "true"))
        .andExpect(status().isConflict());
    mvc.perform(post(path + key + "/save").session(session).param("token", token)
        .param("revision", lesson.revision().toString()).param("summary", " ")
        .param("body", "Unpublished edit")).andExpect(status().isBadRequest())
        .andExpect(content().string(containsString("Unpublished edit")))
        .andExpect(content().string(containsString("Enter a lesson summary.")));
    assertThat(service.find(lesson.entryId())).contains(lesson);
  }

  @Test
  void reportsUnresolvedLinksWithoutChangingDiagnosticIds(@Autowired MockMvc mvc,
      @Autowired BoardBaseService boards, @Autowired BoardTicketManager manager,
      @Autowired ProblemChecks scans, @Autowired JobHistory jobs) throws Exception {
    when(startup.ready()).thenReturn(true);
    final BoardBaseDbo board = register(boards, "issues");
    final EngineChoice engine = new EngineChoice("codex", null, null);
    final TicketDbo ticket = manager.forBoard(board).tickets().createTicket(
        new TicketDraft("Checks", "", TicketPriority.MEDIUM, false, engine, engine));
    final UUID id = manager.forBoard(board).memories()
        .connect(ticket.id(), "lost.md", "System").id();
    final String path = "/r/issues/problems";
    final MockHttpSession session = new MockHttpSession();
    mvc.perform(get(path).session(session)).andExpect(status().isOk())
        .andExpect(content().string(containsString("No saved results")))
        .andExpect(content().string(containsString("Check now")));
    mvc.perform(post(path + "/check")).andExpect(status().isForbidden());
    mvc.perform(post(path + "/check").session(session)
        .param("settingsToken", FormToken.forSession(session)))
        .andExpect(redirectedUrl(path + "#ticket-problems"));
    await().until(() -> !scans.running(board));
    mvc.perform(get(path + "/results")).andExpect(status().isOk())
        .andExpect(content().string(containsString(ticket.id() + "/memory/" + id)));
    mvc.perform(get(path)).andExpect(status().isOk())
        .andExpect(content().string(containsString("Tickets and knowledge")))
        .andExpect(content().string(containsString("missing Product knowledge entry")))
        .andExpect(content().string(containsString(ticket.id() + "/memory/" + id)));
    final UUID another = manager.forBoard(board).memories()
        .connect(ticket.id(), "another.md", "System").id();
    mvc.perform(post("/r/issues/settings/jobs/run").session(session).param("job", "INTEGRITY")
        .param("settingsToken", FormToken.forSession(session)))
        .andExpect(redirectedUrl("/r/issues/settings#jobs"));
    await().until(() -> !jobs.forJob(board, BoardJob.INTEGRITY).running());
    assertThat(jobs.forJob(board, BoardJob.INTEGRITY).list().getFirst().status())
        .isEqualTo("Warning");
    mvc.perform(get(path)).andExpect(status().isOk())
        .andExpect(content().string(containsString(ticket.id() + "/memory/" + another)));
  }
}
