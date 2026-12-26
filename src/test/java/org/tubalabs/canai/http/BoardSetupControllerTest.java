package org.tubalabs.canai.http;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.hamcrest.Matchers.containsString;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.flash;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.redirectedUrl;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;
import java.util.stream.IntStream;
import org.junit.jupiter.api.BeforeEach;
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
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.tubalabs.canai.app.board.data.BoardMemoryManager;
import org.tubalabs.canai.app.board.data.BoardTicketManager;
import org.tubalabs.canai.app.board.registration.BoardBaseDbo;
import org.tubalabs.canai.app.board.registration.BoardBaseService;
import org.tubalabs.canai.app.dream.DreamAgent;
import org.tubalabs.canai.app.dream.DreamMaintenance;
import org.tubalabs.canai.app.dream.DreamReports;
import org.tubalabs.canai.app.dream.DreamReviewDbo;
import org.tubalabs.canai.app.settings.BoardSettingsManager;
import org.tubalabs.canai.app.settings.BranchPlan;
import org.tubalabs.canai.app.settings.DreamSettingsDbo;
import org.tubalabs.canai.app.startup.StartupChecks;
import org.tubalabs.canai.board.BoardSettingsDbo;
import org.tubalabs.canai.board.knowledge.DreamFinding.Kind;
import org.tubalabs.canai.board.memories.MemoryService;
import org.tubalabs.canai.board.ticket.TicketDbo;
import org.tubalabs.canai.board.ticket.TicketId;
import org.tubalabs.canai.board.ticket.TicketMetadata;
import org.tubalabs.canai.board.ticket.TicketService;
import org.tubalabs.canai.board.ticket.boardstate.TicketStatus;
import org.tubalabs.canai.integration.ai.EngineChoice;
import org.tubalabs.canai.integration.ai.codex.CodexHarness;
import org.tubalabs.canai.integration.ai.prompts.RenderedPrompt;
import org.tubalabs.canai.integration.ai.prompts.contract.PromptContracts;
import org.tubalabs.canai.integration.ai.prompts.contract.PromptReply.Dream;
import org.tubalabs.canai.integration.ai.prompts.contract.ReplyKind;
import org.tubalabs.canai.integration.git.DreamEvidence;
import org.tubalabs.canai.integration.git.DreamFile;
import org.tubalabs.canai.integration.git.GitBranchSetup;
import org.tubalabs.canai.integration.git.GitBranchSetup.Listing;
import org.tubalabs.canai.integration.git.GitCheckout;
import org.tubalabs.canai.integration.git.GitCheckoutException;
import org.tubalabs.canai.integration.git.GitInvestigation;

@Tag("automated-integration")
@SpringBootTest
@DirtiesContext
@AutoConfigureMockMvc
class BoardSetupControllerTest {
  private static final String HEAD = "a".repeat(40);

  @TempDir
  static Path runtime;
  @MockitoBean
  GitBranchSetup git;
  @MockitoBean
  GitCheckout checkout;
  @MockitoBean
  GitInvestigation source;
  @MockitoBean
  DreamEvidence evidence;
  @MockitoBean
  StartupChecks startup;
  @MockitoSpyBean
  CodexHarness harness;
  @Autowired
  MockMvc mvc;
  @Autowired
  BoardBaseService boards;
  @Autowired
  BoardSettingsManager settings;
  @Autowired
  BoardMemoryManager knowledge;
  @Autowired
  BoardTicketManager tickets;

  private final MockHttpSession session = new MockHttpSession();
  private final Map<String, String> heads = new HashMap<>(Map.of("main", HEAD));
  private BoardBaseDbo board;
  private String setup;

  @DynamicPropertySource
  static void configure(DynamicPropertyRegistry properties) {
    properties.add("CANAI_RUNTIME_DIR", runtime::toString);
  }

  @BeforeEach
  void register() throws Exception {
    when(startup.ready()).thenReturn(true);
    when(git.list(any(), any())).thenReturn(new Listing(heads, false));
    doAnswer(call -> Files.createDirectory(call.getArgument(2, Path.class)))
        .when(checkout).cloneRepository(any(String.class), any(), any(), any());
    doAnswer(call -> Files.createDirectory(call.getArgument(1, Path.class)))
        .when(checkout).createBoard(any(), any(), any(), any());
    final String name = "Setup" + System.nanoTime();
    board = boards.connect(name, "https://example.invalid/" + name + ".git");
    setup = "/r/" + board.id() + "/setup";
  }

  @Test
  void offersInitializationOnlyAfterAConfirmedEmptyListing() throws Exception {
    when(git.list(any(), any())).thenReturn(new Listing(Map.of(), false))
        .thenThrow(new GitCheckoutException("denied")).thenReturn(new Listing(heads, false));
    for (final String reason : List.of("usable source branch", "repository read access")) {
      assertThat(mvc.perform(get(setup)).andReturn().getResponse().getContentAsString())
          .contains(reason, "Retry", "Finish later").doesNotContain("Initialize repository");
    }
    mvc.perform(get(setup + "/initialize")).andExpect(redirectedUrl(setup));
    assertThat(mvc.perform(get(setup)).andReturn().getResponse().getContentAsString())
        .contains("Review branches").doesNotContain("Initialize repository");
    verify(git, never()).initialize(any(), any());
  }

  @Test
  void initializesOnceAfterReviewAndResumesWithTheVerifiedBranches() throws Exception {
    when(git.list(any(), any())).thenReturn(new Listing(Map.of(), true));
    for (int visit = 0; visit < 2; visit++) {
      assertThat(mvc.perform(get(setup).session(session)).andReturn()
          .getResponse().getContentAsString()).contains("Initialize repository", "Retry",
              "Finish later", "Run setup wizard").doesNotContain("Review branches");
      mvc.perform(get("/r/" + board.id() + "/settings").session(session))
          .andExpect(content().string(containsString("Run setup wizard")));
    }
    final BranchPlan plan = reviewInitialization();
    mvc.perform(post(setup).session(session).param("confirmation", plan.confirmation().toString()))
        .andExpect(status().isForbidden());
    verify(git, never()).initialize(any(), any());
    settings.saveBoardSettings(board, BoardSettingsDbo.builder().maxFactCharacters(Optional.of(113))
        .showWhip(false).build());
    doAnswer(call -> {
      assertThat(settings.loadBranches(board).testingBranch()).isEmpty();
      heads.put("test", HEAD);
      return null;
    }).when(git).initialize(any(), any());
    mvc.perform(confirm(plan)).andExpect(redirectedUrl(setup + "/discovery"));
    final BoardSettingsDbo saved = settings.boardOverrides(board);
    assertThat(saved.testingBranch()).contains("test");
    assertThat(saved.factLimit()).isEqualTo(113);
    assertThat(saved.showWhip()).isFalse();
    when(git.list(any(), any())).thenReturn(new Listing(heads, false));
    mvc.perform(confirm(plan)).andExpect(redirectedUrl(setup));
    assertThat(mvc.perform(get(setup)).andReturn().getResponse().getContentAsString())
        .contains("value=\"test\" selected", "main").doesNotContain("Initialize repository");
    verify(git).initialize(any(), any());
  }

  @Test
  void uncertainInitializationKeepsSettingsAndRequiresANewReview() throws Exception {
    when(git.list(any(), any())).thenReturn(new Listing(Map.of(), true));
    settings.saveBoardSettings(board, BoardSettingsDbo.builder().testingBranch(Optional.of("qa"))
        .build());
    final BranchPlan plan = reviewInitialization();
    doThrow(new GitCheckoutException("denied")).when(git).initialize(any(), any());
    final MvcResult failure = mvc.perform(confirm(plan)).andExpect(redirectedUrl(setup)).andReturn();
    assertThat(failure.getFlashMap().get("setupError").toString())
        .contains("write permission", "another writer", "may have succeeded", "existing test");
    mvc.perform(confirm(plan)).andExpect(redirectedUrl(setup));
    verify(git).initialize(any(), any());
    assertThat(settings.loadBranches(board).testingBranch()).contains("qa");
  }

  private BranchPlan reviewInitialization() throws Exception {
    final MvcResult page = mvc.perform(get(setup + "/initialize").session(session))
        .andExpect(status().isOk()).andReturn();
    assertThat(page.getResponse().getContentAsString()).contains("same empty initial",
        "No files will be added", "Confirm and initialize")
        .containsSubsequence("Source branch", ">main<", "Testing branch", ">test<");
    return (BranchPlan) page.getModelAndView().getModel().get("plan");
  }

  @Test
  void rechecksRemoteBeforeCreatingAndRecoversWithoutAnotherCheckout() throws Exception {
    when(git.list(any(), any())).thenThrow(new GitCheckoutException("denied"))
        .thenReturn(new Listing(heads, false));
    mvc.perform(get(setup)).andExpect(content().string(containsString("repository read access")));
    final String page = mvc.perform(get(setup)).andExpect(status().isOk()).andReturn()
        .getResponse().getContentAsString();
    assertThat(page).contains("Finish later", "value=\"test\"", "main", HEAD,
        "manual testing").doesNotContain("Deployment branch");
    for (final String name : Set.of("canai-board", "HEAD", "bad..name", "rc")) {
      mvc.perform(get(setup + "/review").param("testing", name).param("deployment", "rc")
          .param("source", "main")).andExpect(redirectedUrl(setup))
          .andExpect(flash().attributeExists("setupError"));
    }
    final BranchPlan plan = review("test", "rc");
    assertThat(plan.missing()).containsExactly("test");
    assertThat(plan.commit()).isEqualTo(HEAD);
    mvc.perform(post(setup).param("confirmation", plan.confirmation().toString()))
        .andExpect(status().isForbidden());
    heads.put("test", "b".repeat(40));
    mvc.perform(confirm(plan)).andExpect(redirectedUrl(setup))
        .andExpect(flash().attribute("setupError", containsString("now exists")));
    verify(git, never()).create(any(), any(), any(), any(), any());
    heads.remove("test");
    heads.put("rc", "b".repeat(40));
    doThrow(new GitCheckoutException("denied")).doAnswer(call -> heads.put("test", HEAD))
        .when(git).create(any(), any(), eq("main"), eq(HEAD), eq(Set.of("test")));
    mvc.perform(confirm(review("test", "rc"))).andExpect(redirectedUrl(setup))
        .andExpect(flash().attribute("setupError", containsString("write permission")));
    assertThat(settings.loadBranches(board).testingBranch()).isEmpty();
    mvc.perform(confirm(review("test", "rc"))).andExpect(redirectedUrl(setup + "/discovery"));
    assertThat(settings.loadBranches(board).testingBranch()).contains("test");
    assertThat(heads.get("rc")).isEqualTo("b".repeat(40));
    verify(checkout).cloneRepository(any(String.class), any(), any(), any());
  }

  @Test
  void restoresBranchAndDiscoveryEditsOnRecoverableRedirects() throws Exception {
    heads.put("staging", "b".repeat(40));
    mvc.perform(get(setup + "/review").session(session).param("testing", "")
            .param("newTesting", "bad..name").param("source", "staging"))
        .andExpect(redirectedUrl(setup)).andExpect(flash().attribute("setupField", "newTesting"));
    final String retry = mvc.perform(get(setup).session(session)).andExpect(status().isOk())
        .andReturn().getResponse().getContentAsString();
    assertThat(retry).contains("value=\"bad..name\"", "data-error-for=\"newTesting\"")
        .containsSubsequence("id=\"source\"", "value=\"staging\"", "selected", "b".repeat(40));
    mvc.perform(get(setup + "/review").session(session).param("testing", "")
            .param("newTesting", "develop").param("source", "gone"))
        .andExpect(redirectedUrl(setup)).andExpect(flash().attribute("setupField", "source"));
    mvc.perform(get(setup).session(session))
        .andExpect(content().string(containsString("value=\"develop\"")));

    settings.saveBoardSettings(board, BoardSettingsDbo.builder()
        .testingBranch(Optional.of("staging")).build());
    mvc.perform(finish().param("choices", "LESSON", "INSTRUCTIONS"))
        .andExpect(redirectedUrl(setup + "/discovery"))
        .andExpect(flash().attribute("selectionError", true));
    final String discovery = mvc.perform(get(setup + "/discovery").session(session))
        .andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
    assertThat(discovery).containsSubsequence("value=\"INSTRUCTIONS\"", "checked=\"checked\"",
        "value=\"LESSON\"", "checked=\"checked\"");
  }

  @Test
  void preservesOtherSettingsAndKnowledgeWhenRerun() throws Exception {
    heads.put("qa", HEAD);
    final MemoryService catalog = knowledge.forBoard(board);
    catalog.createCategory("Filters");
    catalog.createProduct("Filter", List.of("Filters"), "Save selections");
    final String revision = catalog.current().revision();
    settings.saveBoardSettings(board, BoardSettingsDbo.builder().showWhip(false)
        .maxFactCharacters(Optional.of(113)).build());
    settings.saveDreaming(board, true, "01:00", "03:00", true);
    final DreamSettingsDbo schedule = settings.dreaming(board);
    mvc.perform(confirm(review("qa", "ship"))).andExpect(redirectedUrl(setup + "/discovery"));
    final BoardSettingsDbo saved = settings.boardOverrides(board);
    assertThat(saved.showWhip()).isFalse();
    assertThat(saved.factLimit()).isEqualTo(113);
    mvc.perform(get("/r/" + board.id() + "/settings"))
        .andExpect(content().string(containsString("Run setup wizard")));
    final String page = mvc.perform(get(setup)).andReturn().getResponse().getContentAsString();
    assertThat(page).contains("value=\"qa\" selected").doesNotContain("Deployment branch");
    final BranchPlan same = review("qa", "ship");
    assertThat(same.missing()).isEmpty();
    mvc.perform(confirm(same)).andExpect(redirectedUrl(setup + "/discovery"));
    mvc.perform(finish()).andExpect(redirectedUrl("/r/" + board.id() + "/"));
    assertThat(settings.boardOverrides(board)).isEqualTo(saved);
    assertThat(settings.dreaming(board)).isEqualTo(schedule);
    assertThat(catalog.current().revision()).isEqualTo(revision);
    assertThat(tickets.forBoard(board).tickets().listActive()).isEmpty();
    verify(git, never()).create(any(), any(), any(), any(), any());
  }

  @Test
  void discoversFromPinnedSourceAndRecordsOnlyHumanReviewedAdditions(@Autowired DreamAgent agent,
      @Autowired DreamReports reports, @Autowired PromptContracts contracts) throws Exception {
    doReturn(true).when(harness).enabled();
    settings.saveBoardSettings(board, BoardSettingsDbo.builder().testingBranch(Optional.of("qa"))
        .suggestedInvestigationEngine(
            Optional.of(new EngineChoice("codex", null, null))).build());
    settings.saveDreaming(board, true, "02:00", "05:00", true);
    when(source.refresh(any(), any(), eq("qa"))).thenReturn(HEAD);
    when(evidence.file(any(), eq(HEAD), eq("src/Filters.java"))).thenReturn(true);
    final MockHttpServletRequestBuilder request = finish()
        .param("choices", "CATEGORY", "INSTRUCTIONS", "PRODUCT", "LESSON");
    mvc.perform(request).andExpect(redirectedUrl("/r/" + board.id() + "/"));
    mvc.perform(request).andExpect(redirectedUrl(setup + "/discovery"));
    verify(source).refresh(any(), any(), eq("qa"));
    mvc.perform(finish().param("choices", "CATEGORY"))
        .andExpect(flash().attribute("setupError", containsString("already active")));
    assertThat(tickets.forBoard(board).tickets().listActive()).hasSize(1);
    final TicketMetadata ticket = tickets.forBoard(board).tickets().listActive().getFirst();
    assertThat(ticket.title()).isEqualTo("Deep Dream");
    final DreamAgent.Review review = agent.open(board, ticket.id()).orElseThrow();
    final RenderedPrompt prompt = review.render();
    assertThat(prompt.text()).contains(HEAD, "pinned testing blobs", "documentation",
        "deep-dream-v4", "PRODUCT, LESSON, CATEGORY, INSTRUCTIONS");
    assertThat(contracts.forSavedWorkflow(ReplyKind.DREAMING, prompt.text()).version())
        .isEqualTo("deep-dream-v4");
    assertThatThrownBy(() -> review.record(reply(prompt, "missing.txt")))
        .isInstanceOf(IllegalArgumentException.class);
    review.record(reply(prompt, "src/Filters.java"));
    assertThat(agent.open(board, ticket.id())).isEmpty();
    final DreamReports.Report report = reports.history(board).getFirst();
    assertThat(report.run().autoApprove()).isFalse();
    assertThat(report.reviews()).hasSize(3)
        .allMatch(row -> row.state() == DreamReviewDbo.State.PENDING);
    final MemoryService catalog = knowledge.forBoard(board);
    assertThat(catalog.listCategories()).isEmpty();
    final String path = "/r/" + board.id() + "/dreams";
    mvc.perform(get("/r/" + board.id() + "/knowledge/proposals"))
        .andExpect(status().isOk()).andExpect(content().string(containsString("Discover LESSON")))
        .andExpect(content().string(containsString("REJECT_ALL")));
    final MvcResult privatePage = mvc.perform(get("/r/" + board.id() + "/knowledge/proposals"))
        .andExpect(content().string(containsString("src/Filters.java")))
        .andExpect(content().string(containsString("Start investigation")))
        .andExpect(content().string(containsString("Needs review"))).andReturn();
    assertThat(privatePage.getResponse().getContentAsString()).doesNotContain("publicSummary");
    final DreamReviewDbo dependent = report.reviews().stream()
        .filter(row -> row.finding().kind() == Kind.LESSON).findFirst().orElseThrow();
    mvc.perform(post(path + "/" + dependent.run() + "/" + dependent.id()).session(session)
        .param("settingsToken", FormToken.forSession(session)).param("choice", "ACCEPT"))
        .andExpect(flash().attribute("runError", containsString("category")));
    assertThat(catalog.getMemories()).isEmpty();
    mvc.perform(post(path + "/" + dependent.run() + "/" + dependent.id()).session(session)
        .param("settingsToken", FormToken.forSession(session)).param("choice", "PUBLISH")
        .param("publicSummary", "Disabled")).andExpect(flash().attributeExists("runError"));
    Files.writeString(boards.sourceCheckoutDirectory(board).resolveSibling("blog-settings.yml"),
        "repository: " + board.gitPath() + "\npublish: true\ndetails: false\n");
    final String reviewPage = mvc.perform(get("/r/" + board.id() + "/knowledge/proposals"))
        .andReturn().getResponse().getContentAsString();
    assertThat(reviewPage).containsSubsequence("hidden disabled", "Public summary",
        "Accept and publish", "Create privately");
    final DreamReviewDbo proposal = report.reviews().stream().filter(DreamReviewDbo::proposal)
        .findFirst().orElseThrow();
    mvc.perform(post(path + "/" + proposal.run() + "/" + proposal.id()).session(session)
        .header("X-Canai-Form", "1").param("settingsToken", FormToken.forSession(session))
        .param("choice", "RENAME").param("newName", "Filters").param("advance", "true")
        .param("revision", report.groups().getFirst().revision()))
        .andExpect(status().isBadRequest())
        .andExpect(content().string(containsString("data-error-for=\"newName\"")));
    assertThat(catalog.listCategories()).isEmpty();
    for (final DreamReviewDbo row : report.reviews()) {
      final String action = path + "/" + row.run() + "/" + row.id();
      mvc.perform(post(action).session(session)
          .param("settingsToken", FormToken.forSession(session))
          .param("publicSummary", "Filters stay selected.")
          .param("choice", row.equals(dependent) ? "PUBLISH" : "ACCEPT"))
          .andExpect(redirectedUrl("/r/" + board.id() + "/knowledge/history#review-" + row.id()));
    }
    mvc.perform(get("/r/" + board.id() + "/knowledge/lessons")
            .param("lesson", dependent.entry().toString()))
        .andExpect(status().isOk())
        .andExpect(content().string(containsString("Approved by a person")));
    assertThat(reports.history(board).getFirst().reviews())
        .filteredOn(row -> row.publicSummary().isPresent()).extracting(DreamReviewDbo::id)
        .containsExactly(dependent.id());
    mvc.perform(get("/r/" + board.id() + "/knowledge/history"))
        .andExpect(content().string(containsString("Filters stay selected.")));
    assertThat(catalog.listCategories()).containsExactly("Filters");
    assertThat(catalog.getMemories()).isEmpty();
    assertThat(knowledge.lessonsForBoard(board).list()).hasSize(1);
    assertThat(catalog.categoryInstructions(catalog.listCategories()).getFirst().markdown())
        .contains("INSTRUCTIONS");
  }

  @Test
  void emptyCatalogGetsCrossProjectEvidenceBeforeTheFirstBatch(@Autowired DreamAgent agent,
      @Autowired DreamMaintenance maintenance) throws Exception {
    final List<DreamFile> tree = combatProject();
    final DreamAgent.Review first = agent.open(board, maintenance.reviewAll(board)).orElseThrow();
    assertThat(Files.readString(first.source().resolve("overview.txt")))
        .contains("Drummer skin", "rally nearby", "controls sand", "drumming stops");
    final RenderedPrompt prompt = first.render();
    assertThat(prompt.text()).contains("irrelevant to a similar one", "cosmetic variant",
        "distinct purpose", "line references").doesNotContain("65.txt =");
    final String files = tree.subList(0, 64).stream().map(file -> "\"" + file.path() + "\"")
        .collect(Collectors.joining(","));
    assertThat(first.stage(UUID.randomUUID(), (Dream) prompt.validateReply("""
        {"examined":"Shared rules and individual roles.","checked":[],"tickets":[],"files":[%s],
        "findings":[{"action":"CREATE","kind":"CATEGORY","category":"Combat","summary":"Combat",
          "content":"How bonuses affect allies.","citation":"combat","evidence":"Line 1",
          "reason":"Shared bonus rules."},
         {"action":"CREATE","kind":"CATEGORY","category":"Drummer","summary":"Rally",
          "content":"When drumming stops.","citation":"combat","evidence":"Line 1 and tests/drums",
          "reason":"Only the drummer sustains rally."}]}
        """.formatted(files)))).isTrue();
    assertThat(first.render().text()).contains("Combat = How bonuses", "Drummer = When drumming")
        .doesNotContain("skins/1 =");
    assertThat(knowledge.forBoard(board).listCategories()).isEmpty();
  }

  @Test
  void resumesWithPinnedNamesAndEarlierPurposes(@Autowired DreamAgent agent,
      @Autowired DreamMaintenance maintenance, @Autowired DreamReports reports) throws Exception {
    final MemoryService catalog = knowledge.forBoard(board);
    catalog.createCategory("Enemy-SandMaster");
    catalog.createCategory("Enemy-Orc");
    catalog.saveCategoryInstructions("Enemy-SandMaster",
        "Also known as Brukawearer. Private instructions.", "");
    final List<DreamFile> tree = combatProject();
    final TicketId id = maintenance.reviewAll(board);
    final DreamAgent.Review review = agent.open(board, id).orElseThrow();
    final String overview = Files.readString(review.source().resolve("overview.txt"));
    assertThat(overview).contains("rally nearby", "controls sand", "drumming stops");
    final RenderedPrompt prompt = review.render();
    assertThat(prompt.text()).contains("overview.txt", "Enemy-SandMaster = Brukawearer",
        "Enemy-Orc", "naming patterns", "cosmetic variant").doesNotContain("Private instructions");
    final String files = tree.subList(0, 64).stream().map(file -> "\"" + file.path() + "\"")
        .collect(Collectors.joining(","));
    assertThat(review.stage(UUID.randomUUID(), (Dream) prompt.validateReply("""
        {"examined":"Orcs have distinct combat roles.","checked":[],"tickets":[],"files":[%s],
        "findings":[{"action":"CREATE","kind":"CATEGORY","category":"Enemy-Drummer",
          "summary":"Drummer","content":"Rally mechanics for nearby allies.",
          "citation":"combat","evidence":"Line 1 and combat guide","reason":"Unique rally."}]}
        """.formatted(files)))).isTrue();
    final String revision = catalog.categoryInstructions(List.of("Enemy-SandMaster"))
        .getFirst().revision();
    catalog.saveCategoryInstructions("Enemy-SandMaster", "AKA Sandman", revision);
    final DreamAgent.Review resumed = agent.open(board, id).orElseThrow();
    assertThat(Files.readString(resumed.source().resolve("overview.txt"))).isEqualTo(overview);
    final RenderedPrompt next = resumed.render();
    assertThat(next.text()).contains("Enemy-Drummer = Rally mechanics", "distinct combat roles",
        "Enemy-SandMaster = Brukawearer").doesNotContain("Sandman", "1.txt = combat");
    resumed.record((Dream) next.validateReply("""
        {"examined":"Confirmed","checked":[],"tickets":[],
        "files":["docs/combat.md","definitions.json","tests/drums"],"findings":[
         {"action":"CREATE","kind":"CATEGORY","category":"Brukawearer","summary":"Sand",
          "content":"Sand","citation":"definitions.json","evidence":"Line 1","reason":"Sand"},
         {"action":"CREATE","kind":"CATEGORY","category":"enemy-drummer","summary":"Rally",
          "content":"Drums","citation":"tests/drums","evidence":"Line 1","reason":"Rally"}]}
        """));
    assertThat(reports.history(board).getFirst().reviews()).singleElement().satisfies(item -> {
      assertThat(item.category()).isEqualTo("Enemy-Drummer");
      assertThat(item.state()).isEqualTo(DreamReviewDbo.State.PENDING);
    });
    assertThat(catalog.listCategories()).containsExactlyInAnyOrder("Enemy-SandMaster", "Enemy-Orc");
  }

  private List<DreamFile> combatProject() throws Exception {
    doReturn(true).when(harness).enabled();
    settings.saveBoardSettings(board, BoardSettingsDbo.builder().testingBranch(Optional.of("qa"))
        .suggestedInvestigationEngine(Optional.of(new EngineChoice("codex", null, null))).build());
    when(source.refresh(any(), any(), eq("qa"))).thenReturn(HEAD);
    final List<DreamFile> tree = new ArrayList<>();
    tree.add(new DreamFile("combat", HEAD));
    IntStream.range(1, 64).forEach(i -> tree.add(new DreamFile("skins/" + i, HEAD)));
    tree.add(new DreamFile("docs/combat.md", HEAD));
    tree.add(new DreamFile("definitions.json", HEAD));
    tree.add(new DreamFile("tests/drums", HEAD));
    when(evidence.tree(any(), eq(HEAD))).thenReturn(tree);
    doAnswer(call -> {
      final Path workspace = call.getArgument(2);
      final List<DreamFile> files = call.getArgument(1);
      int index = 0;
      for (final DreamFile file : files) {
        Files.writeString(workspace.resolve(++index + ".txt"), switch (file.path()) {
          case "combat" -> "Drummer grants allies a bonus.";
          case "docs/combat.md" -> "Drummers rally nearby allies.";
          case "definitions.json" -> "Brukawearer controls sand.";
          case "tests/drums" -> "Rally ends when drumming stops.";
          default -> "Drummer skin changes colour only.";
        });
      }
      return null;
    }).when(evidence).export(any(), any(), any());
    return tree;
  }

  @Test
  void repeatsComprehensiveDiscoveryWithoutASchedule(@Autowired DreamAgent agent,
      @Autowired DreamReports reports) throws Exception {
    doReturn(true).when(harness).enabled();
    settings.saveBoardSettings(board, BoardSettingsDbo.builder().testingBranch(Optional.of("qa"))
        .suggestedInvestigationEngine(Optional.of(new EngineChoice("codex", null, null))).build());
    when(source.refresh(any(), any(), eq("qa"))).thenReturn(HEAD);
    when(evidence.tree(any(), eq(HEAD))).thenReturn(List.of(
        new DreamFile("guide.md", HEAD), new DreamFile("mobile.md", HEAD)));
    doAnswer(call -> {
      final Path workspace = call.getArgument(2);
      Files.writeString(workspace.resolve("1.txt"), "On desktop, refresh keeps filters.");
      Files.writeString(workspace.resolve("2.txt"), "On mobile, refresh clears filters.");
      return null;
    }).when(evidence).export(any(), any(), any());
    final String path = "/r/" + board.id() + "/dreams";
    for (int iteration = 0; iteration < 2; iteration++) {
      mvc.perform(post(path + "/run").session(session).param("all", "true")
          .param("settingsToken", FormToken.forSession(session)))
          .andExpect(status().is3xxRedirection());
      final TicketService queue = tickets.forBoard(board).tickets();
      final TicketDbo ticket = queue.find(queue.listActive().getFirst().id()).orElseThrow();
      final DreamAgent.Review review = agent.open(board, ticket.id()).orElseThrow();
      final RenderedPrompt prompt = review.render();
      assertThat(prompt.text()).contains("1.txt = guide.md", "2.txt = mobile.md",
          "never invent", "explain both", "categories and their dependent findings together");
      final Path workspace = review.source();
      assertThat(workspace.resolve("1.txt")).content().contains("keeps filters");
      assertThat(workspace.resolve("2.txt")).content().contains("clears filters");
      review.record((Dream) prompt.validateReply("""
          {"examined":"Both guides","checked":[],"tickets":[],"files":["guide.md","mobile.md"],
           "findings":[
            {"action":"CREATE","kind":"CATEGORY","category":"Filters","summary":"Filters",
             "content":"How people narrow the list of tickets.",
             "citation":"guide.md","evidence":"Guide line 1","reason":"Groups filter options."},
            {"action":"CREATE","kind":"PRODUCT","category":"Filters","summary":"Refresh",
             "content":"Refreshing keeps filters on desktop and clears them on mobile.",
             "quote":"Keep filters","source":"Brief","justification":"Explicit request",
             "citation":"mobile.md","evidence":"guide.md and mobile.md, line 1",
             "reason":"The guides disagree. The intended behaviour is unclear."}]}
          """));
      queue.saveTicket(ticket.toBuilder().ready(false).ticketSubState(Optional.empty())
          .status(TicketStatus.DONE).build());
    }
    assertThat(reports.history(board)).hasSize(2);
    assertThat(reports.history(board)).flatExtracting(DreamReports.Report::reviews)
        .allMatch(DreamReviewDbo::open).extracting(row -> row.finding().kind())
        .containsExactlyInAnyOrder(Kind.CATEGORY, Kind.PRODUCT);
    final String page = mvc.perform(get("/r/" + board.id() + "/knowledge/proposals"))
        .andExpect(status().isOk())
        .andReturn().getResponse().getContentAsString();
    assertThat(page).contains("How people narrow the list of tickets.")
        .contains("keeps filters on desktop and clears",
            "The intended behaviour is unclear.");
    assertThat(settings.dreaming(board).enabled()).isFalse();
  }

  private Dream reply(RenderedPrompt prompt, String path) {
    final String findings = Arrays.stream(Kind.values()).map(kind -> """
        {"action":"CREATE","kind":"%s","summary":"Discover %s","category":"Filters",
         "content":"%s for filters","citation":"%s",
         "evidence":"Line 5 lets a late poll reset filters. Sequencing polls stopped the reset.",
         %s"reason":"Avoid losing the selection"}
        """.formatted(kind, kind, kind, path, kind == Kind.LESSON
            ? "\"repositoryRelevance\":\"Board polling can overlap selection changes.\"," : ""))
        .collect(Collectors.joining(","));
    return (Dream) prompt.validateReply("""
        {"examined":"Checked filter source and tests","checked":[],"tickets":[],"findings":[%s]}
        """.formatted(findings));
  }

  private BranchPlan review(String test, String deploy) throws Exception {
    final MvcResult page = mvc.perform(get(setup + "/review").session(session)
        .param("testing", heads.containsKey(test) ? test : "").param("newTesting", test)
        .param("deployment", heads.containsKey(deploy) ? deploy : "").param("newDeployment", deploy)
        .param("source", "main"))
        .andExpect(status().isOk()).andReturn();
    return (BranchPlan) page.getModelAndView().getModel().get("plan");
  }

  private MockHttpServletRequestBuilder confirm(BranchPlan plan) {
    return post(setup).session(session).param("settingsToken", FormToken.forSession(session))
        .param("confirmation", plan.confirmation().toString());
  }

  private MockHttpServletRequestBuilder finish() throws Exception {
    final String url = setup + "/discovery";
    final MvcResult page = mvc.perform(get(url).session(session)).andExpect(status().isOk())
        .andReturn();
    assertThat(page.getResponse().getContentAsString()).containsOnlyOnce("Finish wizard")
        .contains("Categories", "Category instructions", "Lessons", "agent allowance")
        .contains("Discover product rules", "value=\"PRODUCT\"");
    return post(url).session(session).param("settingsToken", FormToken.forSession(session))
        .param("confirmation", page.getModelAndView().getModel().get("confirmation").toString());
  }
}
