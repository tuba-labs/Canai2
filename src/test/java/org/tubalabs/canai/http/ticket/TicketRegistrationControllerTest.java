package org.tubalabs.canai.http.ticket;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.awaitility.Awaitility.await;
import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.matchesPattern;
import static org.hamcrest.Matchers.not;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.flash;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.redirectedUrl;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.math.BigDecimal;
import java.net.URI;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.OptionalLong;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import javax.imageio.ImageIO;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.tubalabs.canai.app.board.activity.BoardActivity;
import org.tubalabs.canai.app.board.data.BoardMemoryManager;
import org.tubalabs.canai.app.board.data.BoardTicketManager;
import org.tubalabs.canai.app.board.data.DisplayChanges.Subscription;
import org.tubalabs.canai.app.board.data.ManualTestHookCoverage;
import org.tubalabs.canai.app.board.registration.BoardBaseDbo;
import org.tubalabs.canai.app.board.registration.BoardBaseService;
import org.tubalabs.canai.app.board.registration.InMemoryBoards;
import org.tubalabs.canai.app.investigation.InvestigationManager;
import org.tubalabs.canai.app.maintenance.MaintenanceOperations;
import org.tubalabs.canai.app.notification.delivery.DeliveryHistory;
import org.tubalabs.canai.app.report.BlogLocation;
import org.tubalabs.canai.app.report.BlogReceiptDbo;
import org.tubalabs.canai.app.report.ReportCapture;
import org.tubalabs.canai.app.report.ReportSnapshot;
import org.tubalabs.canai.app.restart.RestartAdmission;
import org.tubalabs.canai.app.settings.BoardHookSettings;
import org.tubalabs.canai.app.settings.BoardSettingsManager;
import org.tubalabs.canai.app.settings.DeploymentSuccessDbo;
import org.tubalabs.canai.app.settings.HookProblemDbo;
import org.tubalabs.canai.app.settings.HookProblems;
import org.tubalabs.canai.app.settings.ManualTestHookSuccessDbo;
import org.tubalabs.canai.app.settings.ManualTestHookSuccesses;
import org.tubalabs.canai.app.settings.ModelPricingDbo;
import org.tubalabs.canai.app.settings.ModelPricingService;
import org.tubalabs.canai.app.settings.appearance.BoardAppearanceService;
import org.tubalabs.canai.app.settings.appearance.BoardTheme;
import org.tubalabs.canai.app.startup.StartupChecks;
import org.tubalabs.canai.app.ticket.execution.DependencyGate;
import org.tubalabs.canai.app.ticket.execution.TicketPauses;
import org.tubalabs.canai.app.ticket.execution.TicketProgress;
import org.tubalabs.canai.app.ticket.execution.TicketWorkerActivity;
import org.tubalabs.canai.board.BoardSettingsDbo;
import org.tubalabs.canai.board.CardColor;
import org.tubalabs.canai.board.RunningPlacement;
import org.tubalabs.canai.board.hooks.BoardHookSettingsDbo;
import org.tubalabs.canai.board.hooks.BoardHookSettingsDbo.Hook;
import org.tubalabs.canai.board.hooks.DeploymentSettingsDbo;
import org.tubalabs.canai.board.hooks.DeploymentSettingsDbo.Mode;
import org.tubalabs.canai.board.hooks.TicketHook;
import org.tubalabs.canai.board.memories.MemoryService;
import org.tubalabs.canai.board.ticket.Maintenance;
import org.tubalabs.canai.board.ticket.ReleaseCandidate;
import org.tubalabs.canai.board.ticket.TicketDbo;
import org.tubalabs.canai.board.ticket.TicketDraft;
import org.tubalabs.canai.board.ticket.TicketId;
import org.tubalabs.canai.board.ticket.TicketMetadata;
import org.tubalabs.canai.board.ticket.TicketOptimisticLockingException;
import org.tubalabs.canai.board.ticket.TicketPriority;
import org.tubalabs.canai.board.ticket.TicketService;
import org.tubalabs.canai.board.ticket.TicketType;
import org.tubalabs.canai.board.ticket.attachments.TicketAttachmentDbo;
import org.tubalabs.canai.board.ticket.attachments.TicketAttachmentTarget;
import org.tubalabs.canai.board.ticket.boardstate.TicketStatus;
import org.tubalabs.canai.board.ticket.cancellation.TicketCancellationDbo;
import org.tubalabs.canai.board.ticket.cancellation.TicketCancellationDbo.State;
import org.tubalabs.canai.board.ticket.health.CodeHealthDbo;
import org.tubalabs.canai.board.ticket.health.HealthCheck;
import org.tubalabs.canai.board.ticket.history.ManualHookDbo;
import org.tubalabs.canai.board.ticket.history.TicketPreparationDbo;
import org.tubalabs.canai.board.ticket.history.TicketTimeDbo;
import org.tubalabs.canai.board.ticket.input.InputQuestion;
import org.tubalabs.canai.board.ticket.input.TicketInputDbo;
import org.tubalabs.canai.board.ticket.input.TicketInputQuestionDbo;
import org.tubalabs.canai.board.ticket.memory.TicketMemoryCategoryDbo;
import org.tubalabs.canai.board.ticket.persistence.MergeRetries;
import org.tubalabs.canai.board.ticket.persistence.TestResolution;
import org.tubalabs.canai.board.ticket.persistence.TicketGitRepoStorage;
import org.tubalabs.canai.board.ticket.persistence.files.EventFixture;
import org.tubalabs.canai.board.ticket.persistence.files.TicketYaml;
import org.tubalabs.canai.board.ticket.persistence.records.ChildRecords;
import org.tubalabs.canai.board.ticket.persistence.records.TicketDocuments;
import org.tubalabs.canai.board.ticket.prompts.PromptPricing;
import org.tubalabs.canai.board.ticket.prompts.TicketDiagnosticDbo;
import org.tubalabs.canai.board.ticket.prompts.TicketDiagnosticDbo.Origin;
import org.tubalabs.canai.board.ticket.prompts.TicketInvalidReplyDbo;
import org.tubalabs.canai.board.ticket.prompts.TicketPromptRequestDbo;
import org.tubalabs.canai.board.ticket.prompts.TicketPromptResponseDbo;
import org.tubalabs.canai.board.ticket.prompts.TicketWorkFailureDbo;
import org.tubalabs.canai.board.ticket.report.ImplementationReport;
import org.tubalabs.canai.board.ticket.report.ReportImageDbo;
import org.tubalabs.canai.board.ticket.report.ReportScreenshot;
import org.tubalabs.canai.board.ticket.subtask.SubtaskAttemptDbo;
import org.tubalabs.canai.board.ticket.subtask.SubtaskImage;
import org.tubalabs.canai.board.ticket.subtask.SubtaskImages.Verified;
import org.tubalabs.canai.board.ticket.subtask.SubtaskProgressDbo;
import org.tubalabs.canai.board.ticket.subtask.SubtaskWorkflow;
import org.tubalabs.canai.board.ticket.testablegoal.AiTestDbo;
import org.tubalabs.canai.board.ticket.testablegoal.ManualTestResults;
import org.tubalabs.canai.board.ticket.testablegoal.TicketTestableGoalDbo;
import org.tubalabs.canai.board.ticket.testablegoal.TicketTestableGoalTestDbo;
import org.tubalabs.canai.board.ticket.testablegoal.TicketTestableGoalTestDbo.TestResult;
import org.tubalabs.canai.board.ticket.work.DependencyReviewDbo;
import org.tubalabs.canai.board.ticket.work.ImplementationRevision;
import org.tubalabs.canai.board.ticket.work.MaintenanceEventDbo.Phase;
import org.tubalabs.canai.board.ticket.work.TicketLeaseDbo;
import org.tubalabs.canai.board.ticket.work.TicketMergeDbo;
import org.tubalabs.canai.board.ticket.work.TicketRefreshDbo;
import org.tubalabs.canai.board.ticket.work.TicketRefreshDbo.Outcome;
import org.tubalabs.canai.board.ticket.work.TicketRepairDbo;
import org.tubalabs.canai.http.FormToken;
import org.tubalabs.canai.http.LiveView;
import org.tubalabs.canai.http.LiveViews;
import org.tubalabs.canai.http.markdown.MarkdownRenderer;
import org.tubalabs.canai.integration.ai.AIEffort;
import org.tubalabs.canai.integration.ai.AIModel;
import org.tubalabs.canai.integration.ai.EngineChoice;
import org.tubalabs.canai.integration.ai.RunTiming;
import org.tubalabs.canai.integration.ai.TokenCost;
import org.tubalabs.canai.integration.ai.TokenUsage;
import org.tubalabs.canai.integration.ai.activity.ActivityInterval;
import org.tubalabs.canai.integration.ai.activity.ActivityInterval.Source;
import org.tubalabs.canai.integration.ai.activity.AgentActivity;
import org.tubalabs.canai.integration.ai.activity.WhipReaction;
import org.tubalabs.canai.integration.ai.preparation.Preparation;
import org.tubalabs.canai.integration.ai.prompts.PromptType;
import org.tubalabs.canai.integration.ai.prompts.RenderedPrompt;
import org.tubalabs.canai.integration.ai.prompts.contract.InterviewReplyFixture;
import org.tubalabs.canai.integration.ai.prompts.contract.PromptContracts;
import org.tubalabs.canai.integration.ai.prompts.contract.PromptReply;
import org.tubalabs.canai.integration.ai.prompts.contract.ReplyKind;
import org.tubalabs.canai.integration.ai.prompts.contract.SavedImplementation;
import org.tubalabs.canai.integration.git.GitBranchSync;
import org.tubalabs.canai.integration.git.GitCheckout;
import org.tubalabs.canai.integration.git.GitCheckoutException;
import org.tubalabs.canai.integration.git.GitMerges;
import org.tubalabs.canai.integration.git.GitTicketWorkspace;
import org.tubalabs.canai.integration.git.MergeRefs;
import org.tubalabs.canai.integration.notification.Notification;
import org.tubalabs.canai.tools.BoardFileSize;
import org.tubalabs.canai.tools.CanaiDirectory;

@Tag("automated-integration")
@SpringBootTest
@DirtiesContext
@AutoConfigureMockMvc
@Import(InMemoryBoards.class)
class TicketRegistrationControllerTest {
  private static final long STEP_START_MS = 1797768000000L;
  private static final String GITHUB = "https://github.com/ExampleOrg/Planner";
  private static final String TICKET_PROGRESS = "<progress max=\"100\"";
  private static final String RELEASE_PROGRESS = "<progress aria-labelledby=\"release-phase\"";
  private static final String DEFAULT_PRIORITY = priorityOption("Medium", "↑↑", true);

  @TempDir
  static Path runtime;
  private Path boardsDirectory;

  @MockitoBean
  StartupChecks startup;

  @MockitoBean
  GitCheckout git;

  @MockitoBean
  GitMerges merges;

  @MockitoBean
  GitBranchSync sync;

  @MockitoBean
  GitTicketWorkspace workspace;

  @MockitoBean
  TicketPauses pauses;

  @MockitoBean
  TicketProgress progress;

  @MockitoBean
  TicketWorkerActivity workers;

  @MockitoBean
  DeliveryHistory deliveries;

  @DynamicPropertySource
  static void useTemporaryRuntime(DynamicPropertyRegistry properties) {
    properties.add("CANAI_RUNTIME_DIR", runtime::toString);
    properties.add("CODEX_HOME", () -> runtime.resolve("codex-home").toString());
  }

  @BeforeEach
  void ready(@Autowired BoardBaseService boards) {
    boardsDirectory = boards.boardsDirectory();
    when(startup.ready()).thenReturn(true);
  }

  @Test
  void fillsTemplateOnceBeforeEditingAndKeepsSavedPatterns(@Autowired MockMvc mvc,
      @Autowired BoardBaseService boards, @Autowired BoardTicketManager tickets) throws Exception {
    registerBoard("views", "Views", true);
    final String catalog = "/r/views/ticket-templates";
    final String create = "/r/views/tickets/new";
    final String saved = mvc.perform(withToken(post(catalog))
        .param("templateName", "View change").param("included", "title", "description", "goals")
        .param("title", "In view at ${url}").param("description", "Change [${detail}] at ${url}")
        .param("goals", "Open ${url} and reload ${url}")).andExpect(status().is3xxRedirection())
        .andReturn().getResponse().getRedirectedUrl();
    final MvcResult template = mvc.perform(get(saved)).andReturn();
    final Map<String, Object> data = template.getModelAndView().getModel();
    final String id = data.get("templateId").toString();
    final MvcResult prompt = mvc.perform(get(create).param("template", id))
        .andExpect(status().isOk()).andReturn();
    final String promptPage = prompt.getResponse().getContentAsString();
    assertThat(promptPage.substring(promptPage.indexOf("<main")))
        .containsOnlyOnce("name=\"value.url\"")
        .containsOnlyOnce("name=\"value.detail\"").doesNotContain("Register ticket");
    final MvcResult filled = mvc.perform(withToken(post(create + "/template"), prompt)
        .param("template", id).param("revision", data.get("revision").toString())
        .param("value.url", "/settings").param("value.detail", ""))
        .andExpect(status().is3xxRedirection()).andReturn();
    final String location = filled.getResponse().getRedirectedUrl();
    assertThat(location).doesNotContain("settings");
    final MvcResult editor = mvc.perform(get(location).session(
        (MockHttpSession) filled.getRequest().getSession())).andExpect(status().isOk()).andReturn();
    assertThat(editor.getResponse().getContentAsString()).contains("In view at /settings",
        "Change [] at /settings", "Open /settings and reload /settings")
        .containsOnlyOnce(">Register ticket</button>").doesNotContain(">Save changes</button>");
    mvc.perform(withToken(post("/r/views/tickets"), editor).param("title", "In view at /settings")
        .param("description", "Edited /settings").param("priority", "LOW")
        .param("implementationEngine.harness", "codex").param("designEngine.harness", "codex"))
        .andExpect(status().is3xxRedirection());
    final TicketGitRepoStorage store = tickets.forBoard(boards.find("views").orElseThrow());
    assertThat(store.description(store.tickets().listActive().getFirst().id()))
        .isEqualTo("Edited /settings");
    mvc.perform(get(saved))
        .andExpect(content().string(containsString("Change [${detail}] at ${url}")))
        .andExpect(content().string(containsString("Open ${url} and reload ${url}")));
  }

  @Test
  void registersFilledTemplateWithoutOpeningEditor(@Autowired MockMvc mvc,
      @Autowired BoardBaseService boards, @Autowired BoardTicketManager tickets,
      @Autowired BoardSettingsManager settings) throws Exception {
    registerBoard("direct", "Direct", true);
    final BoardBaseDbo board = boards.find("direct").orElseThrow();
    settings.saveBoardSettings(board, BoardSettingsDbo.builder().skipDesignByDefault(true).build());
    final String catalog = "/r/direct/ticket-templates";
    final String create = "/r/direct/tickets/new";
    final String location = mvc.perform(withToken(post(catalog))
        .param("templateName", "View change")
        .param("included", "title", "description", "goals", "priority")
        .param("title", "${url}").param("description", "Change ${detail} at ${url}")
        .param("goals", "Open ${url}", "${optional}").param("priority", "HIGH"))
        .andExpect(status().is3xxRedirection()).andReturn().getResponse().getRedirectedUrl();
    final Map<String, Object> data = mvc.perform(get(location)).andReturn()
        .getModelAndView().getModel();
    final String id = data.get("templateId").toString();
    final String revision = data.get("revision").toString();
    final MvcResult prompt = mvc.perform(get(create).param("template", id))
        .andExpect(status().isOk()).andReturn();
    assertThat(prompt.getResponse().getContentAsString()).containsSubsequence(
        "class=\"settings-actions\"", "type=\"submit\" class=\"primary-action\"",
        "name=\"register\"", "value=\"true\">Register</button>",
        "type=\"submit\" class=\"secondary-action\">Open ticket editor</button>");
    final String path = create + "/template";
    mvc.perform(post(path).param("register", "true").param("template", id)
        .param("revision", revision).param("value.url", "/settings"))
        .andExpect(status().isForbidden());
    mvc.perform(withToken(post(path), prompt).param("register", "true").param("template", id)
        .param("revision", UUID.randomUUID().toString()).param("value.url", "/settings"))
        .andExpect(status().isConflict());
    mvc.perform(withToken(post(path), prompt).param("register", "true").param("template", id)
        .param("revision", revision).param("value.url", " "))
        .andExpect(status().isBadRequest())
        .andExpect(content().string(containsString("data-error-for=\"value.url\"")));
    mvc.perform(withToken(post(path), prompt).param("register", "true").param("template", id)
        .param("revision", revision).param("value.url", "/settings")
        .param("value.optional", "${attachment:" + UUID.randomUUID() + "}"))
        .andExpect(status().isBadRequest());
    final TicketGitRepoStorage store = tickets.forBoard(board);
    assertThat(store.tickets().listActive()).isEmpty();
    final MvcResult saved = mvc.perform(withToken(post(path), prompt).param("register", "true")
        .param("template", id).param("revision", revision).param("value.url", "/settings")
        .param("value.detail", "${url}").param("value.optional", "")
        .param("priority", "LOW").param("title", "Ignored").param("goals", "Ignored"))
        .andExpect(redirectedUrl("/r/direct/")).andReturn();
    final TicketId key = new TicketId((String) saved.getFlashMap().get("registeredTicketId"));
    assertThat(store.tickets().listActive()).hasSize(1);
    final TicketDbo ticket = store.tickets().find(key).orElseThrow();
    assertThat(ticket.title()).isEqualTo("/settings");
    assertThat(ticket.text()).isEqualTo("Change ${url} at /settings");
    assertThat(ticket.priority()).isEqualTo(TicketPriority.HIGH);
    assertThat(ticket.skipDesign()).isTrue();
    assertThat(store.children(key).goals()).extracting(TicketTestableGoalDbo::text)
        .containsExactly("Open /settings");
  }

  @Test
  void quickRegistrationUsesOnlyTypeTitleAndBoardDefaults(@Autowired MockMvc mvc,
      @Autowired BoardBaseService boards, @Autowired BoardTicketManager all,
      @Autowired BoardSettingsManager settings) throws Exception {
    registerBoard("quick", "Quick", true);
    final BoardBaseDbo board = boards.find("quick").orElseThrow();
    final String home = "/r/quick/";
    final String path = home + "tickets/quick";
    final MvcResult initial = mvc.perform(get(home)).andExpect(status().isOk())
        .andExpect(content().string(not(containsString("id=\"quick-register\"")))).andReturn();
    final BoardSettingsDbo enabled = BoardSettingsDbo.builder().quickRegister(true)
        .markReadyByDefault(true).skipDesignByDefault(true).aiTestsByDefault(false).build();
    settings.saveBoardSettings(board, enabled);
    final MvcResult page = mvc.perform(get(home)
            .session((MockHttpSession) initial.getRequest().getSession())
            .header("X-Canai-Board-Revision", initial.getModelAndView().getModel()
                .get("boardRevision")))
        .andExpect(status().isOk()).andReturn();
    assertThat(page.getResponse().getContentAsString()).containsSubsequence("To do actions",
        "Create Ticket", "id=\"quick-register\"", "tickets/quick", "name=\"ticketType\"",
        "value=\"MAINTENANCE\">Maintenance</option>", "name=\"title\"", "first 80 characters")
        .doesNotContainPattern("id=\"quick-title\"[^>]*maxlength")
        .doesNotContain("value=\"YOLO\"");
    mvc.perform(post(path).param("title", "Title").param("ticketType", "IMPLEMENTATION"))
        .andExpect(status().isForbidden());
    for (final String title : List.of(" ", "One\nTwo", "A".repeat(80) + "\nTwo")) {
      mvc.perform(withToken(post(path), page).param("title", title)
          .param("ticketType", "IMPLEMENTATION")).andExpect(status().isBadRequest())
          .andExpect(content().string(containsString("Enter a title on one line.")));
    }
    mvc.perform(withToken(post(path), page).param("title", "Title")
        .param("ticketType", "RELEASE_CANDIDATE")).andExpect(status().isBadRequest());
    mvc.perform(withToken(post(path), page).param("title", "Title")
        .param("ticketType", "YOLO")).andExpect(status().isConflict());
    final MvcResult saved = mvc.perform(withToken(post(path), page)
        .param("title", "Fix the calendar").param("ticketType", "IMPLEMENTATION")
        .param("description", "Ignored").param("priority", "HIGH").param("goals", "Ignored"))
        .andExpect(redirectedUrl(home)).andReturn();
    final TicketGitRepoStorage store = all.forBoard(board);
    final TicketId id = new TicketId((String) saved.getFlashMap().get("registeredTicketId"));
    final TicketDbo ticket = store.tickets().find(id).orElseThrow();
    assertThat(ticket.title()).isEqualTo("Fix the calendar");
    assertThat(ticket.text()).isEmpty();
    assertThat(ticket.status()).isEqualTo(TicketStatus.TODO);
    assertThat(ticket.type()).isEqualTo(TicketType.IMPLEMENTATION);
    assertThat(ticket.priority()).isEqualTo(TicketPriority.MEDIUM);
    assertThat(ticket.ready()).isTrue();
    assertThat(ticket.skipDesign()).isTrue();
    assertThat(ticket.aiTests()).isFalse();
    assertThat(store.children(id).goals()).isEmpty();
    settings.saveBoardSettings(board, enabled.toBuilder().quickRegister(false).build());
    mvc.perform(withToken(post(path), page).param("title", "Stale")
        .param("ticketType", "IMPLEMENTATION")).andExpect(status().isConflict());
    assertThat(store.tickets().listActive()).hasSize(1);
  }

  @Test
  void quickRegistrationCopiesOnlyLongEntriesToTheDescription(@Autowired MockMvc mvc,
      @Autowired BoardBaseService boards, @Autowired BoardTicketManager all,
      @Autowired BoardSettingsManager settings) throws Exception {
    registerBoard("brief", "Brief", true);
    final BoardBaseDbo board = boards.find("brief").orElseThrow();
    settings.saveBoardSettings(board, BoardSettingsDbo.builder().quickRegister(true).build());
    final TicketService tickets = all.forBoard(board).tickets();
    final String path = "/r/brief/tickets/quick";
    final String title = "A".repeat(79) + "🚀";
    for (final String text : List.of(title, title + "!", title + " more detail".repeat(40) + " ")) {
      final MvcResult saved = mvc.perform(withToken(multipart(path))
          .param("title", text).param("ticketType", "IMPLEMENTATION")
          .param("description", "Ignored")).andExpect(redirectedUrl("/r/brief/")).andReturn();
      final TicketId id = new TicketId((String) saved.getFlashMap().get("registeredTicketId"));
      final TicketDbo ticket = tickets.find(id).orElseThrow();
      assertThat(ticket.title()).isEqualTo(title);
      assertThat(ticket.text()).isEqualTo(text.equals(title) ? "" : text);
    }
    mvc.perform(withToken(post(path)).param("ticketType", "IMPLEMENTATION")
        .param("title", title + " ${attachment:" + UUID.randomUUID() + "}"))
        .andExpect(status().isBadRequest())
        .andExpect(content().string(containsString("data-error-for=\"title\"")));
    assertThat(tickets.listActive()).hasSize(3);
  }

  @Test
  void quickRegistrationSavesPastedFilesTogetherWithTheTicket(@Autowired MockMvc mvc,
      @Autowired BoardBaseService boards, @Autowired BoardTicketManager all,
      @Autowired BoardSettingsManager settings) throws Exception {
    registerBoard("paste", "Paste", true);
    final BoardBaseDbo board = boards.find("paste").orElseThrow();
    settings.saveBoardSettings(board, BoardSettingsDbo.builder().quickRegister(true).build());
    final TicketGitRepoStorage store = all.forBoard(board);
    final String path = "/r/paste/tickets/quick";
    final MvcResult page = mvc.perform(get("/r/paste/")).andExpect(status().isOk()).andReturn();
    final byte[] bytes = {0, 1, -1};
    final MockMultipartFile image = new MockMultipartFile("attachments", "image.png",
        "image/png", bytes);
    final MockMultipartFile large = new MockMultipartFile("attachments", "large.bin", null,
        new byte[0]) {
      @Override
      public long getSize() {
        return BoardFileSize.MAX_BYTES + 1;
      }
    };
    mvc.perform(withToken(multipart(path).file(image), page)
        .param("title", " ").param("ticketType", "IMPLEMENTATION"))
        .andExpect(status().isBadRequest())
        .andExpect(content().string(containsString("data-error-for=\"title\"")));
    mvc.perform(withToken(multipart(path).file(image).file(large), page)
        .param("title", "Fix layout").param("ticketType", "IMPLEMENTATION"))
        .andExpect(status().isBadRequest()).andExpect(content().string(containsString("50 MiB")));
    assertThat(store.tickets().listActive()).isEmpty();

    final MvcResult saved = mvc.perform(withToken(multipart(path).file(image)
            .file(new MockMultipartFile("attachments", "notes.txt", "text/plain", new byte[]{4})),
            page).param("title", "Fix layout").param("ticketType", "IMPLEMENTATION"))
        .andExpect(redirectedUrl("/r/paste/")).andReturn();
    final TicketId id = new TicketId((String) saved.getFlashMap().get("registeredTicketId"));
    final TicketDbo ticket = store.tickets().find(id).orElseThrow();
    assertThat(ticket.title()).isEqualTo("Fix layout");
    assertThat(ticket.text()).isEmpty();
    final List<TicketAttachmentDbo> files = store.children(id).attachments();
    assertThat(files).extracting(TicketAttachmentDbo::originalFilename)
        .containsExactlyInAnyOrder("image.png", "notes.txt");
    final TicketAttachmentDbo file = files.stream()
        .filter(item -> item.mimeType().equals("image/png")).findFirst().orElseThrow();
    final ByteArrayOutputStream downloaded = new ByteArrayOutputStream();
    store.attachments().copyContent(id, file.id(), downloaded);
    assertThat(downloaded.toByteArray()).isEqualTo(bytes);
  }

  @Test
  void quickRegistrationRespectsTypeRestrictions(@Autowired MockMvc mvc,
      @Autowired BoardBaseService boards, @Autowired BoardTicketManager all,
      @Autowired BoardSettingsManager settings) throws Exception {
    registerBoard("types", "Types", true);
    final BoardBaseDbo board = boards.find("types").orElseThrow();
    settings.saveBoardSettings(board, BoardSettingsDbo.builder().quickRegister(true)
        .markReadyByDefault(true).build());
    settings.saveYolo(board, true, true);
    final MvcResult page = mvc.perform(get("/r/types/")).andExpect(status().isOk())
        .andExpect(content().string(containsString("value=\"YOLO\">YOLO</option>")))
        .andExpect(content().string(containsString("unrestricted server access"))).andReturn();
    mvc.perform(withToken(post("/r/types/tickets/quick"), page)
        .param("ticketType", "MICRO_IMPLEMENTATION").param("title", "Edit the colour"))
        .andExpect(status().isBadRequest());
    for (final TicketType type : List.of(TicketType.MAINTENANCE,
        TicketType.TEST_FEATURE, TicketType.YOLO)) {
      final MvcResult saved = mvc.perform(withToken(post("/r/types/tickets/quick"), page)
          .param("ticketType", type.name()).param("title", "Review calendar")
          .param("scope", "ADMINISTRATOR")).andExpect(redirectedUrl("/r/types/")).andReturn();
      final TicketId id = new TicketId((String) saved.getFlashMap().get("registeredTicketId"));
      final TicketDbo ticket = all.forBoard(board).tickets().find(id).orElseThrow();
      assertThat(ticket.type()).isEqualTo(type);
      assertThat(ticket.text()).isEmpty();
      assertThat(ticket.ready()).isEqualTo(type != TicketType.YOLO);
      assertThat(ticket.skipDesign()).isFalse();
      assertThat(ticket.aiTests()).isFalse();
      if (type == TicketType.MAINTENANCE) {
        assertThat(ticket.maintenance()).contains(new Maintenance(Maintenance.Scope.READ_ONLY, ""));
      }
    }
  }

  @Test
  void categoryTemplateAppliesOnlyOnceAndCanBeRenamedAndDeleted(@Autowired MockMvc mvc,
      @Autowired BoardBaseService boards, @Autowired BoardTicketManager tickets,
      @Autowired BoardMemoryManager knowledge, @Autowired BoardSettingsManager settings)
      throws Exception {
    registerBoard("presets", "Presets", true);
    final BoardBaseDbo board = boards.find("presets").orElseThrow();
    final String home = "/r/presets/";
    final String catalog = home + "ticket-templates";
    mvc.perform(get(home)).andExpect(status().isOk())
        .andExpect(content().string(not(containsString(">Ticket templates</a>"))))
        .andExpect(content().string(not(containsString("ticket-template-menu"))));
    final MvcResult settingsPage = mvc.perform(get(home + "settings"))
        .andExpect(status().isOk()).andReturn();
    assertThat(settingsPage.getResponse().getContentAsString()).containsSubsequence(
        "data-tab=\"ticket-templates\"", "href=\"" + catalog + "\"", ">Ticket templates</a>",
        "data-tab=\"prompts\"");
    final MvcResult empty = mvc.perform(get(catalog)).andExpect(status().isOk()).andReturn();
    final String save = "<button type=\"submit\" class=\"primary-action\">Save template</button>";
    assertThat(empty.getResponse().getContentAsString()).containsSubsequence(
        "data-active-tab=\"ticket-templates\"", "data-settings-panel=\"ticket-templates\"",
        "New template", "id=\"template-editor\"", save, "name=\"templateName\"",
        "name=\"resource\"", save, "</form>").doesNotContain("data-delete-template");
    mvc.perform(category(empty, "presets").param("name", "Build")).andExpect(status().isOk());
    final MvcResult result = mvc.perform(withToken(post(catalog), empty)
        .param("templateName", "Builders").param("included", "categoryIds")
        .param("categoryIds", "Build").param("title", "Ignored"))
        .andExpect(status().is3xxRedirection()).andReturn();
    final String location = result.getResponse().getRedirectedUrl();
    final MvcResult saved = mvc.perform(get(location)).andExpect(status().isOk()).andReturn();
    final String editor = saved.getResponse().getContentAsString();
    assertThat(editor).containsSubsequence("id=\"template-editor\"", save, "name=\"templateName\"",
        "name=\"resource\"", save, "data-delete-template", catalog + "/delete", "</form>")
        .containsOnlyOnce("data-delete-template");
    assertThat(editor.split(save, -1)).hasSize(3);
    final String id = saved.getModelAndView().getModel().get("templateId").toString();
    mvc.perform(get(home)).andExpect(content().string(containsString("ticket-template-menu")))
        .andExpect(content().string(containsString("tickets/new?template=" + id)));
    settings.saveBoardSettings(board, BoardSettingsDbo.builder().markReadyByDefault(true)
        .skipDesignByDefault(true).aiTestsByDefault(true).build());
    final MvcResult opened = mvc.perform(get(home + "tickets/new").param("template", id))
        .andExpect(status().isOk()).andReturn();
    final TicketRegistrationForm form =
        (TicketRegistrationForm) opened.getModelAndView().getModel().get("form");
    assertThat(form.title()).isEmpty();
    assertThat(form.description()).isEmpty();
    assertThat(form.categoryIds()).containsExactly("Build");
    assertThat(form.ready()).isEqualTo("true");
    assertThat(form.aiTests()).isEqualTo("true");
    assertThat(form.skipDesign()).isEqualTo("true");
    tickets.forBoard(board);
    final MemoryService categories = knowledge.forBoard(board);
    final UUID primary = categories.aliases().primary("Build").orElseThrow();
    categories.renameCategory(primary, "Build", "Builds");
    categories.createCategory("Build");
    categories.createCategory("Packaging");
    for (final String expected : List.of("Builds", "Packaging")) {
      if (expected.equals("Packaging")) {
        categories.mergeCategory("Builds", "", "", "Packaging");
      }
      final MvcResult applied = mvc.perform(get(home + "tickets/new").param("template", id))
          .andExpect(status().isOk()).andReturn();
      final TicketRegistrationForm current =
          (TicketRegistrationForm) applied.getModelAndView().getModel().get("form");
      assertThat(current.categoryIds()).containsExactly(expected);
    }
    final String revision = saved.getModelAndView().getModel().get("revision").toString();
    mvc.perform(withToken(post(catalog), saved).param("template", id).param("revision", revision)
        .param("templateName", "Testing").param("included", "aiTests", "goals")
        .param("aiTests", "false").param("goals", "One, two", "Three"))
        .andExpect(redirectedUrl(location));
    final MvcResult edited = mvc.perform(get(location)).andExpect(status().isOk())
        .andExpect(content().string(containsString("Testing"))).andReturn();
    assertThat(edited.getModelAndView().getModel().get("goals")).isEqualTo(List.of("One, two",
        "Three"));
    final MvcResult invalid = mvc.perform(withToken(post(home + "tickets"), opened)
        .param("title", "Changed").param("description", "User text").param("priority", "BAD")
        .param("goals", "Edited goal")).andExpect(status().isBadRequest()).andReturn();
    final TicketRegistrationForm retained =
        (TicketRegistrationForm) invalid.getModelAndView().getModel().get("form");
    assertThat(retained.title()).isEqualTo("Changed");
    assertThat(retained.categoryIds()).isEmpty();
    mvc.perform(withToken(post(home + "tickets"), opened).param("title", "Changed")
        .param("description", "User text").param("priority", "LOW").param("goals", "Edited goal")
        .param("implementationEngine.harness", "codex").param("designEngine.harness", "codex"))
        .andExpect(status().is3xxRedirection());
    final TicketGitRepoStorage store = tickets.forBoard(board);
    final TicketMetadata ticket = store.tickets().listActive().getFirst();
    assertThat(ticket.title()).isEqualTo("Changed");
    assertThat(store.children(ticket.id()).categories()).isEmpty();
    assertThat(store.children(ticket.id()).goals().getFirst().text()).isEqualTo("Edited goal");
    mvc.perform(withToken(post(catalog + "/delete"), edited).param("template", id)
        .param("revision", edited.getModelAndView().getModel().get("revision").toString()))
        .andExpect(redirectedUrl(catalog));
    mvc.perform(get(home)).andExpect(content().string(not(containsString("ticket-template-menu"))));
  }

  @Test
  void installationLinksOpenUnreadyDraftsOnlyForAllowedOperators(@Autowired MockMvc mvc,
      @Autowired BoardBaseService boards, @Autowired BoardSettingsManager settings) throws Exception {
    registerBoard("install", "Install", true);
    final BoardBaseDbo board = boards.find("install").orElseThrow();
    final String path = "/r/install/tickets/new?installCodebase=";
    final MvcResult maintenance = mvc.perform(get(path + "maintenance")).andExpect(status().isOk())
        .andExpect(content().string(containsString("Install Codebase Memory"))).andReturn();
    final TicketRegistrationForm plan = (TicketRegistrationForm)
        maintenance.getModelAndView().getModel().get("form");
    assertThat(plan.ticketType()).isEqualTo("MAINTENANCE");
    assertThat(plan.scope()).isEqualTo("CODEBASE_MEMORY");
    assertThat(plan.ready()).isEqualTo("false");
    mvc.perform(localRequest(get(path + "yolo"))).andExpect(status().isForbidden());
    settings.saveYolo(board, true, true);
    mvc.perform(get(path + "yolo")).andExpect(status().isOk());
    final MvcResult draft = mvc.perform(localRequest(get(path + "yolo")))
        .andExpect(status().isOk()).andExpect(content().string(containsString("unrestricted")))
        .andReturn();
    final TicketRegistrationForm form = (TicketRegistrationForm)
        draft.getModelAndView().getModel().get("form");
    assertThat(form.ticketType()).isEqualTo("YOLO");
    assertThat(form.ready()).isEqualTo("false");
    assertThat(form.description()).contains("checksum", "codebase-memory-mcp");
  }

  @Test
  void yoloNeedsExplicitLocalReadyAndLocalAcceptance(@Autowired MockMvc mvc,
      @Autowired BoardBaseService boards, @Autowired BoardTicketManager all,
      @Autowired BoardSettingsManager settings) throws Exception {
    registerBoard("local", "Local", true);
    final BoardBaseDbo board = boards.find("local").orElseThrow();
    final String path = "/r/local/tickets";
    final MvcResult initial = mvc.perform(get(path + "/new")).andExpect(status().isOk())
        .andExpect(content().string(not(containsString("value=\"YOLO\"")))).andReturn();
    mvc.perform(localRequest(submit(initial, board.id())).param("priority", "HIGH")
        .param("ticketType", "YOLO")
        .param("title", "Spreadsheet")).andExpect(status().isBadRequest());
    settings.saveYolo(board, true, true);
    final MvcResult form = mvc.perform(localRequest(get(path + "/new"))).andExpect(status().isOk())
        .andExpect(content().string(containsString("<span>YOLO</span>")))
        .andExpect(content().string(containsString("unrestricted server access"))).andReturn();
    final MvcResult saved = mvc.perform(localRequest(submit(form, board.id()))
        .param("priority", "HIGH")
        .param("ticketType", "YOLO").param("ready", "true").param("skipDesign", "true")
        .param("branchSuffix", "ignore").param("goals", "Opened").param("title", "Spreadsheet"))
        .andExpect(redirectedUrl("/r/local/")).andReturn();
    final TicketId id = new TicketId((String) saved.getFlashMap().get("registeredTicketId"));
    final TicketGitRepoStorage store = all.forBoard(board);
    final TicketDbo ticket = store.tickets().find(id).orElseThrow();
    assertThat(ticket.type()).isEqualTo(TicketType.YOLO);
    assertThat(ticket.ready()).isFalse();
    assertThat(ticket.skipDesign()).isFalse();
    assertThat(ticket.branchName()).isEmpty();
    final String detail = path + "/" + id;
    final MvcResult editor = mvc.perform(localRequest(get(detail))).andExpect(status().isOk())
        .andExpect(content().string(containsString("<h2>YOLO</h2>")))
        .andExpect(content().string(containsString("Ready for read-only planning"))).andReturn();
    final MockHttpServletRequestBuilder ready = withToken(post(detail + "/yolo/ready"), editor)
        .param("version", "1").param("planning", "true");
    mvc.perform(localRequest(ready)).andExpect(redirectedUrl(detail));
    final TicketDbo running = store.tickets().find(id).orElseThrow();
    assertThat(running.ticketSubState()).contains(TicketStatus.RUNNING.substate().YOLO_PLAN);
    final TicketPromptRequestDbo request = store.prompts().create(id, PromptType.YOLO_PLAN,
        running.suggestedDesignEngine(), "Plan", Optional.empty());
    store.promptResponses().record(new TicketPromptResponseDbo(id, request.id(), true,
        "Plan", request.timestamp(), Optional.empty(), Optional.empty(), Optional.empty()));
    store.input().reviewYolo(id, running.version(), "Open spreadsheet", request.id());
    final String plan = mvc.perform(localRequest(get(detail))).andExpect(status().isOk())
        .andReturn().getResponse().getContentAsString();
    assertThat(plan).containsSubsequence("Ticket type</dt>", ">YOLO</span>")
        .doesNotContain("id=\"ticket-type\"");
    assertThat(plan).containsSubsequence("Review plan", "hidden disabled", "Reject</button>",
        "Request changes", "Approve unrestricted execution");
    final TicketDbo test = store.tickets().saveTicket(store.tickets().find(id).orElseThrow()
        .toBuilder().status(TicketStatus.TEST).ticketSubState(Optional.empty()).build());
    final UUID goal = store.goals().list(id, false).getFirst().id();
    store.testResponses().record(id, goal, 1, "Reviewer", TestResult.PASSED, "OK");
    final MvcResult accept = mvc.perform(localRequest(get(detail))).andExpect(status().isOk())
        .andExpect(content().string(containsString("Approve and archive")))
        .andExpect(content().string(containsString("never pushes this archive"))).andReturn();
    final MockHttpServletRequestBuilder approval = withToken(post(detail + "/yolo/accept"), accept)
        .param("version", Long.toString(test.version())).param("responseVersion", "1");
    mvc.perform(localRequest(approval)).andExpect(redirectedUrl("/r/local/"));
    assertThat(store.tickets().find(id)).isEmpty();
  }

  private static MockHttpServletRequestBuilder localRequest(MockHttpServletRequestBuilder request) {
    return request.header("Host", "localhost:8080").header("Origin", "http://localhost:8080")
        .with(incoming -> {
          incoming.setLocalPort(8080);
          return incoming;
        });
  }

  @Test
  void installsEditableTemplatesAndReviewsFeatureChecksWithoutMerge(@Autowired MockMvc mvc,
      @Autowired BoardBaseService boards, @Autowired BoardTicketManager all) throws Exception {
    registerBoard("checks", "Example", true);
    final BoardBaseDbo board = boards.find("checks").orElseThrow();
    final String home = "/r/checks/";
    final String catalog = home + "ticket-templates";
    final MvcResult catalogPage = mvc.perform(get(catalog)).andExpect(status().isOk()).andReturn();
    assertThat(catalogPage.getResponse().getContentAsString()).containsSubsequence(
        "Use case", "Bug report", "UI change", "Restore behavior", "Test feature");
    final MvcResult installed = mvc.perform(withToken(post(catalog + "/install"), catalogPage)
        .param("starter", "TEST_FEATURE")).andExpect(status().is3xxRedirection()).andReturn();
    final String location = installed.getResponse().getRedirectedUrl();
    final MvcResult editor = mvc.perform(get(location)).andExpect(status().isOk()).andReturn();
    final String key = editor.getModelAndView().getModel().get("templateId").toString();
    final MvcResult menu = mvc.perform(get(home)).andExpect(status().isOk()).andReturn();
    assertThat(menu.getResponse().getContentAsString()).contains("tickets/new?template=" + key);
    final String create = home + "tickets/new";
    final MvcResult prompt = mvc.perform(get(create).param("template", key))
        .andExpect(status().isOk()).andReturn();
    assertThat(prompt.getResponse().getContentAsString())
        .containsOnlyOnce("name=\"value.feature\"").containsOnlyOnce("name=\"value.url\"");
    final MvcResult filled = mvc.perform(withToken(post(create + "/template"), prompt)
        .param("template", key).param("revision", editor.getModelAndView().getModel()
            .get("revision").toString()).param("value.feature", "theme detection")
        .param("value.url", "/settings").param("value.steps", "Open the theme selector")
        .param("value.expected", "a checkmark beside the current theme"))
        .andExpect(status().is3xxRedirection()).andReturn();
    final MvcResult draft = mvc.perform(get(filled.getResponse().getRedirectedUrl()).session(
        (MockHttpSession) filled.getRequest().getSession())).andExpect(status().isOk()).andReturn();
    final TicketRegistrationForm form =
        (TicketRegistrationForm) draft.getModelAndView().getModel().get("form");
    assertThat(form.ticketType()).isEqualTo("TEST_FEATURE");
    assertThat(form.title()).isEqualTo("Test theme detection");
    assertThat(draft.getResponse().getContentAsString())
        .contains("Check theme detection at /settings.", "At /settings, theme detection")
        .doesNotContain("${feature}", "${url}");
    final MvcResult saved = mvc.perform(submit(draft, board.id()).param("priority", "HIGH")
        .param("ticketType", "TEST_FEATURE").param("title", "Test account settings")
        .param("description", "Check the account settings page.").param("skipDesign", "true")
        .param("aiTests", "true").param("goals", "Settings opens"))
        .andExpect(redirectedUrl(home)).andReturn();
    final TicketId id = new TicketId((String) saved.getFlashMap().get("registeredTicketId"));
    final TicketGitRepoStorage store = all.forBoard(board);
    final TicketDbo ticket = store.tickets().find(id).orElseThrow();
    assertThat(ticket.type()).isEqualTo(TicketType.TEST_FEATURE);
    assertThat(ticket.aiTests()).isFalse();
    assertThat(ticket.skipDesign()).isTrue();
    final TicketDbo running = store.tickets().saveTicket(ticket.toBuilder()
        .status(TicketStatus.RUNNING).ticketSubState(Optional.of(
            TicketStatus.RUNNING.substate().IMPLEMENTING)).build());
    final TicketPromptRequestDbo work = store.prompts().create(id, PromptType.TEST_FEATURE,
        running.suggestedImplementationEngine(), "Fixture", Optional.empty());
    store.promptResponses().record(new TicketPromptResponseDbo(id, work.id(), true, """
        {"outcome":"tested","checks":[
          {"request":"Open settings","verdict":"FAILED","observed":"Settings returned HTTP 404."},
          {"request":"Read theme","verdict":"UNABLE_TO_TEST","observed":"Page unavailable."}]}
        """, work.timestamp(), Optional.empty(), Optional.empty(), Optional.empty()));
    store.tickets().saveTicket(running.toBuilder().status(TicketStatus.TEST)
        .ticketSubState(Optional.empty()).build());
    final MvcResult review = mvc.perform(get(home + "tickets/" + id))
        .andExpect(status().isOk()).andReturn();
    assertThat(review.getResponse().getContentAsString()).contains("Settings returned HTTP 404.",
        "UNABLE TO TEST", "Read theme", "Page unavailable.").doesNotContain("Merged into");
    mvc.perform(get(location)).andExpect(content().string(containsString("Test ${feature}")));
    final UUID goal = store.goals().list(id, false).getFirst().id();
    store.testResponses().record(id, goal, 1, "Reviewer", TestResult.PASSED, "Reviewed");
    final String detail = home + "tickets/" + id;
    final MvcResult accept = mvc.perform(get(detail)).andExpect(status().isOk())
        .andExpect(content().string(containsString("Accept report and archive"))).andReturn();
    mvc.perform(withToken(post(detail + "/feature/accept"), accept)
        .param("version", Long.toString(store.metadata(id).version()))
        .param("responseVersion", "1"))
        .andExpect(status().is3xxRedirection());
    assertThat(store.metadata(id).status()).isEqualTo(TicketStatus.DONE);
    assertThat(store.tested(id, 1)).isEmpty();
  }

  @ParameterizedTest
  @ValueSource(booleans = {false, true})
  void sequentialRegistrationAndRecovery(boolean card, @Autowired MockMvc mvc,
      @Autowired BoardBaseService boards, @Autowired BoardTicketManager all) throws Exception {
    final String name = card ? "sequence-card" : "sequence";
    registerBoard(name, "Library", true);
    final BoardBaseDbo board = boards.find(name).orElseThrow();
    final String root = "/r/" + name + "/";
    final String path = root + "tickets";
    final MvcResult form = mvc.perform(get(path + "/new")).andExpect(status().isOk())
        .andExpect(content().string(containsString("Create with AI"))).andReturn();
    final String names = "Delta\r\nAlpha\r\nDelta\r\n" + "Beta\n".repeat(29997);
    final MvcResult saved = mvc.perform(submit(form, board.id()).param("priority", "HIGH")
        .param("ticketType", "SEQUENTIAL").param("title", "Update catalog")
        .param("description", "Update each unit and check its labels.").param("subtasks", names))
        .andExpect(redirectedUrl(root)).andReturn();
    final TicketId id = new TicketId((String) saved.getFlashMap().get("registeredTicketId"));
    final TicketGitRepoStorage store = all.forBoard(board);
    assertThat(store.subtasks().names(id).lines().toList()).isEqualTo(names.lines().toList());
    final String detail = path + "/" + id;
    final String editor = mvc.perform(get(detail)).andExpect(status().isOk())
        .andReturn().getResponse().getContentAsString();
    assertThat(editor).contains("Ordered subtasks", "Each changed item gets its own commit")
        .contains("data-add-subtask", "data-page=\"last\"", "Move up", "Move down")
        .doesNotContain("id=\"subtasks-report\"");
    final Matcher field = Pattern.compile(
        "<textarea[^>]*name=\"subtasks\"[^>]*>\\R?([^<]*)</textarea>").matcher(editor);
    assertThat(field.find()).isTrue();
    assertThat(field.group(1).lines().toList()).isEqualTo(names.lines().toList());
    final String home = mvc.perform(get(root)).andExpect(status().isOk())
        .andReturn().getResponse().getContentAsString();
    assertThat(home).containsOnlyOnce("data-board-card=\"" + id + "\"")
        .contains("1/30000", "Delta").doesNotContain("Beta");
    final TicketDbo ticket = store.tickets().find(id).orElseThrow();
    final TicketDbo running = store.tickets().saveTicket(ticket.toBuilder()
        .status(TicketStatus.RUNNING).ready(false).ticketSubState(Optional.of(
            TicketStatus.RUNNING.substate().IMPLEMENTING)).build());
    final TicketPromptRequestDbo work = store.prompts().create(id, PromptType.IMPLEMENTATION,
        running.suggestedImplementationEngine(), "Fixture", Optional.empty());
    store.promptResponses().record(new TicketPromptResponseDbo(id, work.id(), true,
        "Fixture", work.timestamp(), Optional.empty(), Optional.empty(), Optional.empty()));
    final SubtaskWorkflow workflow = new SubtaskWorkflow(names.lines().toList());
    final SubtaskProgressDbo initial = store.subtasks().progress(id);
    final String evidence = "All Delta labels already match the catalog.";
    store.subtasks().record(initial, workflow.unchanged(initial, "a".repeat(40), evidence,
        work.id()), 1, SubtaskAttemptDbo.NO_CHANGE, evidence, "");
    final String progress = mvc.perform(get(detail)).andExpect(status().isOk()).andReturn()
        .getResponse().getContentAsString();
    assertThat(progress).containsSubsequence("1 completed", "data-status=\"Completed\"",
        "1. Delta", "Completed", "No change required", evidence, "data-status=\"Current\"",
        "2. Alpha", "Current", "data-status=\"Unattempted\"", "3. Delta");
    assertThat(progress).contains("aria-current=\"step\"", "Attempts 0", "Attempts 1");
    mvc.perform(get(detail).param("item", "30000")).andExpect(status().isOk())
        .andExpect(content().string(containsString("30000. Beta")));
    store.subtasks().record(store.subtasks().progress(id),
        workflow.failed(store.subtasks().progress(id), work.id()), 2,
        "Failed", "Missing label", "");
    store.recordWorkFailure(new TicketWorkFailureDbo(id, work.id(), "Missing label",
        TicketWorkFailureDbo.Kind.AGENT));
    final MvcResult failure = mvc.perform(get(detail)).andExpect(status().isOk()).andReturn();
    final String html = failure.getResponse().getContentAsString();
    assertThat(html).containsSubsequence("id=\"current-subtask\"", "data-status=\"Failed\"",
        "2. Alpha");
    assertThat(html).contains("id=\"subtasks-report\"", "Items 1 to 50 of 30000",
        "Subtask failed · 0 retries", "Attempt 1", "Missing label", "Ask AI", ">Retry<",
        "Skip subtask", "Skip all failing subtasks after N retries", "Cancel all",
        "Stop here and merge").doesNotContain(">Cancel ticket<", "name=\"subtasks\"");
    if (card) {
      final SubtaskProgressDbo before = store.subtasks().progress(id);
      final String selected = individualOnly(mvc, root, id);
      submitCard(mvc, root, selected, "", true);
      assertThat(store.currentRetry(id).orElseThrow().id()).isEqualTo(work.id());
      assertThat(store.subtasks().progress(id)).isEqualTo(before.toBuilder()
          .failure(Optional.empty()).sequence(before.sequence() + 1).build());
      mvc.perform(get(detail)).andExpect(content().string(containsString(evidence)))
          .andExpect(content().string(containsString("data-status=\"Retrying\"")));
      return;
    }
    mvc.perform(withToken(post(detail + "/subtasks"), failure)
        .param("version", Long.toString(running.version())).param("blocker", work.id().toString())
        .param("decision", "AUTOMATIC").param("retries", "2"))
        .andExpect(status().is3xxRedirection());
    assertThat(store.subtasks().progress(id).limit()).contains(2);
    assertThat(store.currentRetry(id)).isPresent();
  }

  @Test
  void sequentialProgressSeparatesTheActiveEstimateFromProcessedItems(@Autowired MockMvc mvc,
      @Autowired BoardBaseService boards, @Autowired BoardTicketManager all) throws Exception {
    registerBoard("meters", "Catalog", true);
    final TicketGitRepoStorage store = all.forBoard(boards.find("meters").orElseThrow());
    final String names = "North\nWest\nNorth\nEast";
    final MvcResult saved = mvc.perform(submit("meters").param("priority", "HIGH")
        .param("ticketType", "SEQUENTIAL").param("title", "Update catalog labels")
        .param("subtasks", names).param("description", "Check each label"))
        .andExpect(redirectedUrl("/r/meters/")).andReturn();
    final TicketId id = new TicketId((String) saved.getFlashMap().get("registeredTicketId"));
    final TicketDbo running = store.tickets().saveTicket(store.tickets().find(id).orElseThrow()
        .toBuilder().status(TicketStatus.RUNNING).ready(false).ticketSubState(Optional.of(
            TicketStatus.RUNNING.substate().IMPLEMENTING)).build());
    final TicketTimeDbo start = store.timeLog().history(id).getLast();
    store.timeLog().record(running, TicketTimeDbo.Phase.NEEDS_INPUT, start.at().plusMinutes(4));
    store.timeLog().record(running, TicketTimeDbo.Phase.WORKING, start.at().plusMinutes(14));
    final long resumed = start.at().plusMinutes(14).toInstant().toEpochMilli();
    final SubtaskWorkflow flow = new SubtaskWorkflow(names.lines().toList());
    final SubtaskProgressDbo first = store.subtasks().progress(id);
    final UUID exchange = UUID.randomUUID();
    final SubtaskProgressDbo second = store.subtasks().record(first,
        flow.unchanged(first, "a".repeat(40), "Already matches", exchange),
        1, SubtaskAttemptDbo.NO_CHANGE, "Already matches", "");
    final SubtaskProgressDbo failed = store.subtasks().record(second, flow.failed(second, exchange),
        2, "Failed", "Missing label", "");
    store.subtasks().save(failed, flow.decide(failed, SubtaskWorkflow.Decision.SKIP, 0));
    when(workers.activeTickets("meters")).thenReturn(Set.of(id));
    when(progress.forBoard("meters")).thenReturn(Map.of(id.value(),
        new TicketProgress.Estimate(PromptType.IMPLEMENTATION_RESUME, 35, null, resumed + 60000)));
    final String board = mvc.perform(get("/r/meters/")).andExpect(status().isOk())
        .andReturn().getResponse().getContentAsString();
    final String detail = mvc.perform(get("/r/meters/tickets/" + id)).andExpect(status().isOk())
        .andReturn().getResponse().getContentAsString();
    assertThat(board).containsSubsequence("1 completed", "1 skipped", "3/4", "North",
        "Current subtask", "~35%", "max=\"100\"", "value=\"35\"", "Current subtask progress");
    assertThat(board).doesNotContain("data-step-elapsed")
        .containsSubsequence("data-step-start-ms=\"" + (resumed + 60000) + "\"", "All subtasks",
            "data-implementation-since-ms=\"" + resumed + "\"", "data-previous-ms=\"240000\"",
            "data-implementation-elapsed", "data-completion");
    assertThat(detail).doesNotContain("data-implementation-since-ms");
    for (final String html : List.of(board, detail)) {
      assertThat(html).containsSubsequence("All subtasks", "2 of 4 processed",
          "max=\"4\"", "value=\"2\"", "All subtasks processed");
    }
  }

  @Test
  void sequentialRowsKeepOrderAndSeparateAttemptHistory(@Autowired MockMvc mvc,
      @Autowired BoardBaseService boards, @Autowired BoardTicketManager all) throws Exception {
    registerBoard("rows", "Rows", true, GITHUB);
    final TicketGitRepoStorage store = all.forBoard(boards.find("rows").orElseThrow());
    final String path = "/r/rows/tickets/";
    final String names = " Delta \r\n  \r\nAlpha\n Delta";
    final MvcResult invalid = mvc.perform(submit("rows").param("priority", "HIGH")
        .param("ticketType", "SEQUENTIAL").param("title", "Catalog").param("subtasks", names))
        .andExpect(status().isBadRequest()).andReturn();
    assertThat(invalid.getResponse().getContentAsString())
        .containsSubsequence("name=\"subtasks\"", "Delta", "Alpha", "Delta", "</textarea>");
    final MvcResult saved = mvc.perform(submit(invalid, "rows").param("priority", "HIGH")
        .param("ticketType", "SEQUENTIAL").param("title", "Catalog").param("subtasks", names)
        .param("description", "Check each label")).andExpect(redirectedUrl("/r/rows/"))
        .andReturn();
    final TicketId id = new TicketId((String) saved.getFlashMap().get("registeredTicketId"));
    assertThat(store.subtasks().names(id)).isEqualTo("Delta\nAlpha\nDelta");
    final String detail = path + id;
    final MvcResult editor = mvc.perform(get(detail)).andReturn();
    mvc.perform(edit(post(detail + "/edit"), editor, store.metadata(id).version())
        .param("ticketType", "SEQUENTIAL").param("subtasks", "Delta\nDelta"))
        .andExpect(redirectedUrl(detail));
    mvc.perform(get(detail)).andExpect(content().string(containsString("Delta\nDelta")));
    final TicketDbo running = store.tickets().saveTicket(store.tickets().find(id).orElseThrow()
        .toBuilder().status(TicketStatus.RUNNING).ticketSubState(Optional.of(
            TicketStatus.RUNNING.substate().IMPLEMENTING)).build());
    final SubtaskWorkflow flow = new SubtaskWorkflow(List.of("Delta", "Delta"));
    final SubtaskProgressDbo first = store.subtasks().progress(id);
    final UUID exchange = UUID.randomUUID();
    final SubtaskProgressDbo failed = store.subtasks().record(first, flow.failed(first, exchange),
        1, "Failed", "Missing label", "", List.of(verification("Missing title", 960)));
    final SubtaskProgressDbo retry = store.subtasks().save(failed,
        flow.decide(failed, SubtaskWorkflow.Decision.RETRY, 0));
    final String commit = "c".repeat(40);
    final SubtaskProgressDbo second = store.subtasks().record(retry,
        flow.committed(retry.toBuilder().affected(1).checks("Label verified").build(), commit),
        1, "Completed", "Label verified", commit, List.of(verification("Visible title", 800)));
    store.subtasks().record(second, flow.unchanged(second, commit, "Already matches", exchange),
        2, SubtaskAttemptDbo.NO_CHANGE, "Already matches", "");
    assertSubtaskHistory(mvc, detail);
    final TicketDbo testing = store.tickets().saveTicket(running.toBuilder()
        .status(TicketStatus.TEST).ticketSubState(Optional.empty()).build());
    assertSubtaskHistory(mvc, detail);
    store.tickets().saveTicket(testing.toBuilder().status(TicketStatus.DONE).build());
    assertSubtaskHistory(mvc, detail);
  }

  private Verified verification(String alt, int width) throws IOException {
    ImageIO.write(new BufferedImage(width, 480, BufferedImage.TYPE_INT_RGB), "png",
        runtime.resolve("media-1.png").toFile());
    return new Verified(new SubtaskImage("media-1.png", UUID.randomUUID(), alt),
        ReportScreenshot.read(runtime, new ImplementationReport.Image("media-1.png", alt)));
  }

  private static void assertSubtaskHistory(MockMvc mvc, String detail) throws Exception {
    final String html = mvc.perform(get(detail)).andExpect(status().isOk())
        .andReturn().getResponse().getContentAsString();
    assertThat(html).contains("2 completed", "src=\"/image-viewer.js\"")
        .doesNotContain("data-add-subtask", "name=\"subtasks\"");
    final String[] rows = html.split("<details class=\"subtask-row\"");
    assertThat(rows).hasSize(3);
    assertThat(rows[1]).containsSubsequence("1. Delta", "Attempts 2", "Attempt 1", "Failed",
        "Missing label", "alt=\"Missing title\"", "Attempt 2", "Completed", "Label verified",
        "alt=\"Visible title\"", "href=\"" + GITHUB + "/commit/" + "c".repeat(40) + "\"")
        .doesNotContain("Already matches");
    assertThat(rows[2]).containsSubsequence("2. Delta", "Attempts 1", "No change required",
        "Already matches").doesNotContain("Missing label", "c".repeat(40), "subtask-images");
    final Matcher urls = Pattern.compile("href=\"([^\"]+/subtask-images/[^\"]+)\"")
        .matcher(rows[1]);
    for (final int width : List.of(960, 800)) {
      assertThat(urls.find()).isTrue();
      final String url = urls.group(1);
      assertThat(rows[1]).contains("aria-haspopup=\"dialog\"", "src=\"" + url + "?thumbnail=true\"",
          "loading=\"lazy\"")
          .doesNotContainPattern("<a [^>]*target=\"_blank\"[^>]*>\\s*<img");
      final byte[] full = mvc.perform(get(url)).andExpect(status().isOk())
          .andExpect(content().contentType("image/png")).andReturn().getResponse()
          .getContentAsByteArray();
      assertThat(ImageIO.read(new ByteArrayInputStream(full)).getWidth()).isEqualTo(width);
      final byte[] thumb = mvc.perform(get(url).param("thumbnail", "true"))
          .andExpect(status().isOk()).andReturn().getResponse().getContentAsByteArray();
      assertThat(ImageIO.read(new ByteArrayInputStream(thumb)).getWidth()).isEqualTo(480);
      mvc.perform(get(url.replace("/subtask-images/", "/report-images/")))
          .andExpect(status().isNotFound());
    }
    assertThat(urls.find()).isFalse();
  }

  @Test
  void cosmeticChangeUsesConfigurableImplementationSettings(@Autowired MockMvc mvc,
      @Autowired BoardBaseService boards, @Autowired BoardTicketManager all) throws Exception {
    registerBoard("style", "Interface", true);
    final BoardBaseDbo board = boards.find("style").orElseThrow();
    final MvcResult form = mvc.perform(get("/r/style/tickets/new")).andExpect(status().isOk())
        .andExpect(content().string(not(containsString("MICRO_IMPLEMENTATION")))).andReturn();
    mvc.perform(submit(form, board.id()).param("priority", "HIGH")
        .param("ticketType", "MICRO_IMPLEMENTATION").param("title", "Change Save colour"))
        .andExpect(status().isBadRequest());
    final MvcResult saved = mvc.perform(submit(form, board.id()).param("priority", "HIGH")
        .param("ticketType", "IMPLEMENTATION").param("branchSuffix", "save")
        .param("skipDesign", "false").param("aiTests", "true")
        .param("goals", "Check focus").param("title", "Change Save button colour"))
        .andExpect(redirectedUrl("/r/style/")).andReturn();
    final TicketId id = new TicketId((String) saved.getFlashMap().get("registeredTicketId"));
    final TicketDbo ticket = all.forBoard(board).tickets().find(id).orElseThrow();
    assertThat(ticket.type()).isEqualTo(TicketType.IMPLEMENTATION);
    assertThat(ticket.skipDesign()).isFalse();
    assertThat(ticket.aiTests()).isTrue();
    assertThat(ticket.branchName()).endsWith("_save");
  }

  @Test
  void codeHealthDetailsLabelTheInvestigationEngine(@Autowired MockMvc mvc,
      @Autowired BoardBaseService boards, @Autowired BoardTicketManager all) throws Exception {
    registerBoard("health", "Code health", true);
    final TicketGitRepoStorage store = all.forBoard(boards.find("health").orElseThrow());
    final EngineChoice engine = new EngineChoice("codex", null, null);
    final CodeHealthDbo review = CodeHealthDbo.builder().testing("a".repeat(40)).knowledge("v1")
        .checks(Set.of(HealthCheck.SQL)).allowance(2).phase(CodeHealthDbo.Phase.REVIEW)
        .window(Instant.EPOCH).build();
    final TicketDbo ticket = store.tickets().createTicket(new TicketDraft("Review", "",
        TicketPriority.LOW, false, engine, engine).toBuilder().type(TicketType.CODE_HEALTH)
        .health(Optional.of(review)).build());
    final String path = "/r/health/tickets/" + ticket.id();
    final String details = mvc.perform(get(path)).andExpect(status().isOk())
        .andReturn().getResponse().getContentAsString();
    assertThat(details).containsSubsequence(">Code health</span>", ">Investigation</dt>",
        ">OpenAI Codex</dd>", ">Implementation</dt>");
  }

  @ParameterizedTest
  @ValueSource(booleans = {false, true})
  void ticketScreenshotsFollowOnlyTheDisplayedTestIteration(boolean privateEvidence,
      @Autowired MockMvc mvc,
      @Autowired BoardBaseService boards, @Autowired BoardTicketManager all,
      @Autowired BoardSettingsManager settings) throws Exception {
    final String name = privateEvidence ? "cosmetic" : "standard";
    registerBoard(name, "Interface", true);
    final BoardBaseDbo board = boards.find(name).orElseThrow();
    assertThat(settings.blog(board).publish()).isFalse();
    final TicketGitRepoStorage store = all.forBoard(board);
    final EngineChoice engine = new EngineChoice("codex", null, null);
    final TicketDraft draft = new TicketDraft("Highlight selected filters", "Show filter state.",
        TicketPriority.MEDIUM, true, engine, engine).toBuilder()
        .skipDesign(true).build();
    final TicketDbo ticket = store.tickets().createTicket(draft);
    final TicketId id = ticket.id();
    final String path = "/r/" + name + "/tickets/";
    final String detail = path + id;
    final TicketDbo testing = withScreenshot(store, ticket, privateEvidence);
    final TicketMergeDbo receipt = store.tested(id, 1).orElseThrow();
    final UUID exchange = receipt.screenshotExchange().orElseThrow();
    final Path stream = store.checkout().resolve(CanaiDirectory.NAME).resolve("tickets")
        .resolve(id.value()).resolve("ticket.jsonl");
    final String original = Files.readString(stream)
        .replaceAll("\\bIMPLEMENTATION\\b", "MICRO_IMPLEMENTATION")
        .replace("reviewOnly: false\\n", "");
    assertThat(original).contains("MICRO_IMPLEMENTATION").doesNotContain("reviewOnly:");
    Files.writeString(stream, original);
    final String image = "/report-images/" + ReportImageDbo.key(exchange, "filters.png");
    all.refresh(board);
    final String page = mvc.perform(get(detail)).andExpect(status().isOk()).andReturn()
        .getResponse().getContentAsString();
    assertThat(page).contains("Agent reports", "Highlighted selected filters.",
        "src=\"/image-viewer.js\"",
        "alt=\"Board with the &quot;Interface&quot; filter selected\"",
        "src=\"" + detail + image + "\"", "href=\"" + detail + image + "\"");
    assertThat(page)
        .containsPattern("<a [^>]*aria-haspopup=\"dialog\"[^>]*>\\s*<img [^>]*report-images/")
        .doesNotContainPattern("<a [^>]*target=\"_blank\"[^>]*>\\s*<img [^>]*report-images/");
    if (privateEvidence) {
      assertThat(page).contains("Browser verification", "Checked focus and selection in Chrome.");
    }
    final byte[] png = mvc.perform(get(detail + image)).andExpect(status().isOk())
        .andExpect(header().string("Cache-Control", containsString("no-store")))
        .andExpect(content().contentType("image/png")).andReturn().getResponse()
        .getContentAsByteArray();
    assertThat(ImageIO.read(new ByteArrayInputStream(png)).getWidth()).isEqualTo(20);
    final TicketGitRepoStorage reopened = all.forBoard(board);
    assertThat(reopened.tickets().find(id)).contains(testing);
    assertThat(reopened.tested(id, 1)).contains(receipt);
    assertThat(Files.readString(stream)).isEqualTo(original);
    assertThat(receipt.reportExchange().isEmpty()).isEqualTo(privateEvidence);
    if (privateEvidence) {
      settings.savePublishing(board, settings.blog(board).toBuilder().publish(true)
          .separateRepository(Optional.of("https://github.com/example/blog.git")).build());
      assertThat(new ReportCapture(board, settings, reopened).record(id)).isFalse();
    }
    final TicketId other = reopened.tickets().createTicket(draft).id();
    mvc.perform(get(path + other + image)).andExpect(status().isNotFound());
    if (privateEvidence) {
      reopened.tickets().saveTicket(testing.toBuilder().status(TicketStatus.DONE).build());
      mvc.perform(get(detail)).andExpect(content().string(containsString(detail + image)));
      mvc.perform(get(detail + image)).andExpect(content().bytes(png));
      return;
    }
    final TicketDbo running = reopened.tickets().saveTicket(testing.toBuilder()
        .status(TicketStatus.RUNNING).ticketSubState(Optional.of(
            TicketStatus.RUNNING.substate().IMPLEMENTING)).build());
    final TicketPromptRequestDbo resume = reopened.prompts().create(id,
        PromptType.IMPLEMENTATION_RESUME, engine, "Fixture", Optional.empty());
    reopened.promptResponses().record(new TicketPromptResponseDbo(id, resume.id(), true, """
        {"source":"aaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaa",
         "target":"bbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbb",
         "testingCommit":"cccccccccccccccccccccccccccccccccccccccc",
         "outcome":"implemented","summary":"Retested without screenshots.",
         "report":{"excitement":"AVERAGE","paragraphs":["Updated.","Try it."],"images":[]},
         "proposedProductKnowledge":[],"lessons":[]}
        """, resume.timestamp(), Optional.empty(), Optional.empty(), Optional.empty()));
    final TicketMergeDbo next = reopened.tested(id, 1).orElseThrow().toBuilder()
        .id(TicketMergeDbo.key(id)).reportExchange(Optional.of(resume.id())).build();
    reopened.beginManualTest(reopened.beginIntegration(running, next));
    mvc.perform(get(detail)).andExpect(content().string(containsString("Retested without")))
        .andExpect(content().string(not(containsString("ticket-report-images"))));
    mvc.perform(get(detail + image)).andExpect(status().isNotFound());
  }

  private static TicketDbo withScreenshot(TicketGitRepoStorage store, TicketDbo ticket,
      boolean privateEvidence) throws IOException {
    final TicketId id = ticket.id();
    final TicketPromptRequestDbo work = store.prompts().create(id,
        privateEvidence ? PromptType.IMPLEMENTATION : PromptType.IMPLEMENTATION_RESUME,
        ticket.suggestedImplementationEngine(), privateEvidence
            ? SavedImplementation.publishedRequest()
            : SavedImplementation.prompt("implementation-v9").text(), Optional.empty());
    final String images = """
        "images":[{"file":"filters.png","alt":"Board with the \\"Interface\\" filter selected"}]
        """;
    final String reply = privateEvidence ? """
        {"source":"aaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaa",
         "target":"bbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbb",
         "testingCommit":"cccccccccccccccccccccccccccccccccccccccc","outcome":"cosmetic",
         "summary":"Highlighted selected filters.",
         "browserVerification":"Checked focus and selection in Chrome.",%s}
        """ : """
        {"outcome":"implemented","summary":"Highlighted selected filters.",
         "report":{"excitement":"AVERAGE","paragraphs":["Updated.","Try it."],%s},
         "proposedProductKnowledge":[],"lessons":[]}
        """;
    store.promptResponses().record(new TicketPromptResponseDbo(id, work.id(), true,
        reply.formatted(images), work.timestamp(), Optional.empty(), Optional.empty(),
        Optional.empty()));
    final MergeRefs refs = new MergeRefs("feature", "a".repeat(40), "test", "b".repeat(40),
        Optional.empty());
    final TicketMergeDbo checkpoint = new TicketMergeDbo(id, TicketMergeDbo.key(id),
        refs.source(), Optional.of(refs), Optional.of("c".repeat(40))).toBuilder()
        .implementation(privateEvidence
            ? Optional.of(new ImplementationRevision(work.id(), refs.source()))
            : Optional.empty())
        .reportExchange(privateEvidence ? Optional.empty() : Optional.of(work.id())).build();
    ImageIO.write(new BufferedImage(20, 12, BufferedImage.TYPE_INT_RGB), "png",
        runtime.resolve("filters.png").toFile());
    final ReportScreenshot screenshot = ReportScreenshot.read(runtime,
        new ImplementationReport.Image("filters.png", "Board filters"));
    return store.beginManualTest(store.beginIntegration(ticket.toBuilder()
        .status(TicketStatus.RUNNING).ticketSubState(Optional.of(TicketStatus.RUNNING.substate()
            .MERGING)).build(), checkpoint, List.of(screenshot)));
  }

  @Test
  void registersBlenderAsUnapprovedUserMaintenance(@Autowired MockMvc mvc,
      @Autowired BoardBaseService boards, @Autowired BoardTicketManager all) throws Exception {
    registerBoard("blender", "Blender", true);
    final BoardBaseDbo board = boards.find("blender").orElseThrow();
    final String path = "/r/blender/tickets";
    final MvcResult form = mvc.perform(get(path + "/new")).andExpect(status().isOk())
        .andExpect(content().string(containsString("install Blender 5.2.6 for this user")))
        .andReturn();
    final MvcResult saved = mvc.perform(submit(form, board.id()).param("priority", "HIGH")
            .param("ticketType", "MAINTENANCE").param("scope", "BLENDER")
            .param("goals", "Blender is available").param("title", "Install Blender"))
        .andExpect(redirectedUrl("/r/blender/")).andReturn();
    final TicketId id = new TicketId((String) saved.getFlashMap().get("registeredTicketId"));
    final TicketGitRepoStorage store = all.forBoard(board);
    final TicketDbo ticket = store.tickets().find(id).orElseThrow();
    assertThat(ticket.maintenance()).contains(new Maintenance(Maintenance.Scope.BLENDER, ""));
    assertThat(ticket.ready()).isFalse();
    assertThat(store.maintenanceEvents().list(id)).isEmpty();
    mvc.perform(get(path + "/" + id)).andExpect(status().isOk())
        .andExpect(content().string(containsString("value=\"BLENDER\" selected")));
  }

  @ParameterizedTest
  @ValueSource(strings = {"APPROVE", "REQUEST_CHANGES", "REJECT"})
  void remoteMaintenanceReview(String decision, @Autowired MockMvc mvc,
      @Autowired BoardBaseService boards, @Autowired BoardTicketManager all,
      @Autowired MaintenanceOperations operations, @TempDir Path local) throws Exception {
    final Path file = Files.writeString(local.resolve("duplicate.zip"), "copy");
    final String name = "operations-" + decision.replace("_", "").toLowerCase(Locale.ROOT);
    registerBoard(name, "Operations", true);
    final BoardBaseDbo board = boards.find(name).orElseThrow();
    final String path = "/r/" + name + "/tickets";
    final MvcResult form = mvc.perform(get(path + "/new")).andExpect(status().isOk())
        .andExpect(content().string(containsString("Maintenance"))).andReturn();
    final MvcResult saved = mvc.perform(submit(form, board.id()).param("priority", "HIGH")
            .param("ticketType", "MAINTENANCE").param("scope", "READ_ONLY")
            .param("goals", "Backup verified").param("title", "Check backup"))
        .andExpect(redirectedUrl("/r/" + name + "/")).andReturn();
    final TicketId id = new TicketId((String) saved.getFlashMap().get("registeredTicketId"));
    final TicketGitRepoStorage store = all.forBoard(board);
    final TicketDbo ticket = store.tickets().find(id).orElseThrow();
    assertThat(ticket.type()).isEqualTo(TicketType.MAINTENANCE);
    assertThat(ticket.maintenance()).contains(new Maintenance(Maintenance.Scope.READ_ONLY, ""));
    assertThat(store.goals().list(id, false)).extracting(TicketTestableGoalDbo::text)
        .containsExactly("Backup verified");
    final String detail = path + "/" + id;
    final MvcResult editor = mvc.perform(get(detail)).andExpect(status().isOk()).andReturn();
    mvc.perform(edit(post(detail + "/edit"), editor, ticket.version()).param("ready", "true")
        .param("ticketType", "MAINTENANCE").param("scope", "LOCAL_FILESYSTEM")
        .param("resource", file.toString()).param("goals", "Duplicate removed"))
        .andExpect(redirectedUrl(detail));
    final TicketDbo edited = store.tickets().find(id).orElseThrow();
    assertThat(edited.ready()).isTrue();
    assertThat(edited.maintenance().orElseThrow().resource()).endsWith("duplicate.zip");
    final TicketDbo running = store.tickets().saveTicket(edited.toBuilder().ready(false)
        .status(TicketStatus.RUNNING).ticketSubState(Optional.of(
            TicketStatus.RUNNING.substate().MAINTENANCE_PLAN)).build());
    final TicketPromptRequestDbo request = store.prompts().create(id, PromptType.MAINTENANCE_PLAN,
        running.suggestedDesignEngine(), "Plan", Optional.empty());
    final String response = """
        {"outcome":"planned","operation":"DELETE_FILE","inspection":"Duplicate.",
          "effects":"Remove this file.","verification":"Check absence."}
        """;
    store.promptResponses().record(new TicketPromptResponseDbo(id, request.id(), true,
        response, request.timestamp(), Optional.empty(), Optional.empty(), Optional.empty()));
    final String plan = operations.plan(boards.sourceCheckoutDirectory(board), running)
        .review(new PromptReply.MaintenancePlan("planned", "DELETE_FILE", "Duplicate.",
            "Remove this file.", "Check absence."));
    final TicketInputDbo round = store.input().reviewMaintenance(id, running.version(), plan,
        request.id(), edited.maintenance().orElseThrow().scope());
    mvc.perform(get("/r/" + name + "/"))
        .andExpect(content().string(containsString("Approval required")))
        .andExpect(content().string(not(containsString("data-card-retry="))))
        .andExpect(content().string(containsString("Retry failed (0)")));
    final MvcResult review = mvc.perform(get(detail).header("Host", "board.test"))
        .andExpect(status().isOk())
        .andExpect(content().string(containsString("survives restarts and expires one hour")))
        .andExpect(content().string(not(containsString("Draft recovery ticket"))))
        .andExpect(content().string(containsString("name=\"destructive\""))).andReturn();
    assertThat(review.getResponse().getContentAsString())
        .containsSubsequence("Ticket type</dt>", ">Maintenance</span>", "Permitted access</dt>",
            ">Local filesystem · delete one file</span>")
        .doesNotContain("id=\"maintenance-scope\"", ">Read-only inspection<");
    assertThat(review.getResponse().getContentAsString()).containsSubsequence(
        "Review maintenance plan", "hidden disabled", "Reject</button>", "Request changes",
        "Approve maintenance plan");
    final String digest = (String) review.getModelAndView().getModel().get("planDigest");
    final String action = detail + "/maintenance/review";
    final MockHttpServletRequestBuilder submit = withToken(post(action), review)
        .header("Host", "backend.test").header("Origin", "https://board.test")
        .header("Sec-Fetch-Site", "cross-site")
        .with(incoming -> {
          incoming.setRemoteAddr("192.0.2.10");
          return incoming;
        }).param("decision", decision).param("digest", digest)
        .param("version", Long.toString(running.version())).param("round", round.id().toString());
    if (decision.equals("APPROVE")) {
      mvc.perform(withToken(post(action), review).header("Host", "board.test")
          .header("Origin", "http://other.test").param("decision", decision)
          .param("digest", "stale").param("destructive", "true")
          .param("round", round.id().toString())
          .param("version", Long.toString(running.version())))
          .andExpect(flash().attributeExists("ticketActionError"));
      mvc.perform(submit).andExpect(flash().attributeExists("ticketActionError"));
      assertThat(store.input().current(id)).isPresent();
      submit.param("destructive", "true");
    } else {
      submit.param("feedback", "Keep the backup");
    }
    mvc.perform(submit).andExpect(redirectedUrl(detail))
        .andExpect(flash().attributeExists("ticketFeedbackSaved"));
    if (decision.equals("REJECT")) {
      assertThat(store.metadata(id).status()).isEqualTo(TicketStatus.DONE);
    } else {
      assertThat(store.metadata(id).ticketSubState()).contains(decision.equals("APPROVE")
          ? TicketStatus.RUNNING.substate().MAINTENANCE_EXECUTE
          : TicketStatus.RUNNING.substate().MAINTENANCE_PLAN);
      assertThat(store.metadata(id).ready()).isTrue();
      mvc.perform(submit).andExpect(flash().attributeExists("ticketActionError"));
    }
    assertThat(file).exists();
  }

  @Test
  void maintenanceAcceptanceRequiresCurrentPassingGoals(@Autowired MockMvc mvc,
      @Autowired BoardBaseService boards, @Autowired BoardTicketManager all) throws Exception {
    registerBoard("verification", "Verification", true);
    final BoardBaseDbo board = boards.find("verification").orElseThrow();
    final String path = "/r/verification/tickets";
    final TicketGitRepoStorage store = all.forBoard(board);
    final EngineChoice engine = new EngineChoice("codex", null, null);
    final TicketDraft draft = new TicketDraft("Check backup", "", TicketPriority.HIGH, false,
        engine, engine).toBuilder()
        .maintenance(Optional.of(new Maintenance(Maintenance.Scope.READ_ONLY, ""))).build();
    final TicketDbo ticket = store.register(draft, List.of(), List.of("Backup verified"),
        List.of(), "Reviewer");
    final TicketId id = ticket.id();
    final UUID plan = UUID.randomUUID();
    final TicketDbo running = store.advanceMaintenance(ticket.toBuilder()
        .status(TicketStatus.RUNNING).ticketSubState(Optional.of(
            TicketStatus.RUNNING.substate().MAINTENANCE_VERIFY)).build(), plan, Phase.APPLIED,
        "Read-only inspection");
    final TicketDbo test = store.advanceMaintenance(running.toBuilder().status(TicketStatus.TEST)
        .ticketSubState(Optional.empty()).build(), plan, Phase.VERIFIED, "Backup present");
    final String detail = path + "/" + id;
    mvc.perform(get(detail)).andExpect(status().isOk())
        .andExpect(content().string(not(containsString("Accept and archive"))));
    final UUID goal = store.goals().list(id, false).getFirst().id();
    store.testResponses().record(id, goal, 1, "Reviewer", TestResult.PASSED, "OK");
    final MvcResult accept = mvc.perform(get(detail)).andExpect(status().isOk())
        .andExpect(content().string(containsString("Accept and archive")))
        .andExpect(content().string(containsString("local canai-logs branch"))).andReturn();
    mvc.perform(withToken(post(detail + "/maintenance/accept"), accept)
        .param("version", Long.toString(test.version())).param("responseVersion", "1"))
        .andExpect(redirectedUrl(detail));
    assertThat(store.metadata(id).status()).isEqualTo(TicketStatus.DONE);
  }

  @Test
  void appliesBoardDefaultsOnlyToNewFormsAndKeepsTicketChoices(
      @Autowired MockMvc mvc, @Autowired BoardBaseService boards, @Autowired BoardTicketManager all,
      @Autowired BoardSettingsManager settings) throws Exception {
    registerBoard("defaults", "Defaults", true);
    final BoardBaseDbo board = boards.find("defaults").orElseThrow();
    final String path = "/r/defaults/tickets";
    final String ready = "name=\"ready\" value=\"true\" checked";
    final String skip = "name=\"skipDesign\" value=\"true\" checked";
    final String tests = "name=\"aiTests\" value=\"true\" checked";
    mvc.perform(get(path + "/new"))
        .andExpect(content().string(containsString(tests)))
        .andExpect(content().string(containsString("<title>Create Ticket")))
        .andExpect(content().string(not(containsString(ready))))
        .andExpect(content().string(not(containsString(skip))));
    settings.saveBoardSettings(board, BoardSettingsDbo.builder()
        .markReadyByDefault(true).skipDesignByDefault(true).build());
    final MvcResult form = mvc.perform(get(path + "/new"))
        .andExpect(content().string(containsString(ready)))
        .andExpect(content().string(containsString(skip))).andReturn();
    mvc.perform(submit(form, board.id()).param("priority", "LOW").param("skipDesign", "true"))
        .andExpect(status().isBadRequest())
        .andExpect(content().string(not(containsString(ready))))
        .andExpect(content().string(containsString(skip)));
    final MvcResult saved = mvc.perform(submit(form, board.id()).param("title", "Quick fix")
            .param("aiTests", "true")
            .param("priority", "LOW").param("skipDesign", "true"))
        .andExpect(redirectedUrl("/r/defaults/")).andReturn();
    final TicketId id = new TicketId((String) saved.getFlashMap().get("registeredTicketId"));
    final TicketService tickets = all.forBoard(board).tickets();
    final TicketDbo created = tickets.find(id).orElseThrow();
    assertThat(created.ready()).isFalse();
    assertThat(created.aiTests()).isTrue();
    assertThat(created.skipDesign()).isTrue();

    settings.saveBoardSettings(board, BoardSettingsDbo.builder().markReadyByDefault(true)
        .aiTestsByDefault(false).build());
    mvc.perform(get(path + "/new"))
        .andExpect(content().string(not(containsString(tests))))
        .andExpect(content().string(containsString(ready)))
        .andExpect(content().string(not(containsString(skip))));
    final String detail = path + "/" + id.value();
    final MvcResult editor = mvc.perform(get(detail))
        .andExpect(content().string(not(containsString(ready))))
        .andExpect(content().string(containsString(tests)))
        .andExpect(content().string(containsString(skip))).andReturn();
    mvc.perform(edit(post(detail + "/edit"), editor, created.version()).param("ready", "true"))
        .andExpect(redirectedUrl(detail));
    final TicketDbo edited = tickets.find(id).orElseThrow();
    assertThat(edited.ready()).isTrue();
    assertThat(edited.skipDesign()).isFalse();
    assertThat(edited.aiTests()).isFalse();
  }

  @Test
  void registersOnTheSelectedBoardAndShowsTheTicket(
      @Autowired MockMvc mvc, @Autowired BoardBaseService boards, @Autowired BoardTicketManager all)
      throws Exception {
    registerBoard("alpha", "Alpha", true);
    registerBoard("support", "Support", true);
    mvc.perform(get("/r/support/"))
        .andExpect(content().string(containsString("href=\"/r/support/tickets/new\"")));

    final MvcResult page = mvc.perform(get("/r/support/tickets/new"))
        .andExpect(status().isOk())
        .andExpect(content().string(not(containsString("<h1"))))
        .andExpect(content().string(containsString("action=\"/r/support/tickets\"")))
        .andExpect(content().string(matchesPattern(priorityOption("Low", "↑", false))))
        .andExpect(content().string(matchesPattern(DEFAULT_PRIORITY)))
        .andExpect(content().string(matchesPattern(priorityOption("High", "↑↑↑", false))))
        .andExpect(content().string(matchesPattern(priorityOption("Emergency", "★", false))))
        .andExpect(content().string(containsString("canai/{ticketId}_")))
        .andExpect(content().string(matchesPattern(
            "(?s).*id=\"ticket-branch-name\"[^>]*value=\"\".*")))
        .andExpect(content().string(matchesPattern(
            "(?s).*id=\"ticket-branch-name\"[^>]*maxlength=\"50\".*")))
        .andExpect(content().string(containsString("data-preview-url=\"/markdown/preview\"")))
        .andReturn();
    final String description = "\n# Login\n\n- Try a new account.\n";
    final MvcResult saved = mvc.perform(submit(page, "support")
            .param("title", "Allow guest sign-in").param("description", description)
            .param("priority", "HIGH").param("ready", "true").param("branchSuffix", "guest_login2"))
        .andExpect(redirectedUrl("/r/support/"))
        .andReturn();
    final TicketId id = new TicketId((String) saved.getFlashMap().get("registeredTicketId"));
    final TicketDbo ticket = services(boards, all, "support").find(id).orElseThrow();
    assertThat(ticket.type()).isSameAs(TicketType.IMPLEMENTATION);
    assertThat(ticket.title()).isEqualTo("Allow guest sign-in");
    assertThat(ticket.text()).isEqualTo(description);
    assertThat(ticket.branchName()).isEqualTo("canai/" + id.value() + "_guest_login2");
    assertThat(ticket.priority()).isEqualTo(TicketPriority.HIGH);
    assertThat(ticket.status()).isSameAs(TicketStatus.TODO);
    assertThat(ticket.ready()).isTrue();
    assertThat(ticket.version()).isOne();
    assertThat(ticket.suggestedDesignEngine()).isEqualTo(new EngineChoice("codex", null, null));
    assertThat(ticket.suggestedImplementationEngine())
        .isEqualTo(new EngineChoice("codex", null, null));
    assertThat(services(boards, all, "alpha").listActive()).isEmpty();
    mvc.perform(get("/r/support/").flashAttrs(saved.getFlashMap()))
        .andExpect(status().isOk())
        .andExpect(content().string(containsString("Allow guest sign-in")))
        .andExpect(content().string(containsString(id.value())))
        .andExpect(content().string(matchesPattern("(?s).*data-stage=\"TODO\".*"
            + "<input type=\"checkbox\"[^>]*form=\"todo-actions\"[^>]*name=\"selected\""
            + "[^>]*value=\"" + id + ":1\"[^>]*data-selection-key=\"" + id + "\"[^>]*"
            + "aria-label=\"Select ticket " + id + "\"[^>]*>.*")))
        .andExpect(content().string(not(containsString(TICKET_PROGRESS))))
        .andExpect(content().string(containsString(">Ready</span>")));
  }

  @Test
  void registersReleaseCandidateFromTheTestingHeadAndUniqueBranch(@Autowired MockMvc mvc,
      @Autowired BoardBaseService boards, @Autowired BoardTicketManager all,
      @Autowired BoardSettingsManager settings) throws Exception {
    registerBoard("delivery", "Delivery", true);
    final BoardBaseDbo board = boards.find("delivery").orElseThrow();
    final BoardSettingsDbo defaults = BoardSettingsDbo.builder().testingBranch(Optional.of("test"))
        .build();
    settings.saveBoardSettings(board, defaults);
    final String head = "ab".repeat(20);
    when(git.remoteBranchHead(board.gitPath(), Optional.empty(), "test"))
        .thenReturn(Optional.of(head));
    final String path = "/r/delivery/tickets/release-candidate";
    mvc.perform(get("/r/delivery/"))
        .andExpect(content().string(containsString("href=\"" + path + "/new\"")));
    final MvcResult page = mvc.perform(get(path + "/new"))
        .andExpect(status().isOk())
        .andExpect(content().string(not(containsString("name=\"title\""))))
        .andExpect(content().string(not(containsString("name=\"attachments\""))))
        .andExpect(content().string(not(containsString("name=\"sourceBranch\""))))
        .andReturn();
    final ReleaseCandidateForm form = (ReleaseCandidateForm) page.getModelAndView().getModel()
        .get("releaseForm");
    assertThat(form.commitId()).isEqualTo(head);
    assertThat(form.targetBranch()).startsWith("canai-rc/CA-");
    assertThat(form.tagName()).matches("[0-9]{8}-[0-9]{4}-[A-Z2-9]{6}");

    settings.saveBoardSettings(board, defaults.toBuilder().testingBranch(Optional.of("next-test"))
        .build());
    final MvcResult saved = mvc.perform(releaseSubmit(page, path).param("commitId", head)
            .param("targetBranch", form.targetBranch()).param("tagName", form.tagName()))
        .andExpect(redirectedUrl("/r/delivery/")).andReturn();
    mvc.perform(releaseSubmit(page, path).param("commitId", head)
            .param("targetBranch", form.targetBranch()).param("tagName", form.tagName()))
        .andExpect(redirectedUrl("/r/delivery/"));
    verify(git).remoteBranchHead(board.gitPath(), Optional.empty(), "test");
    final TicketId id = new TicketId((String) saved.getFlashMap().get("registeredTicketId"));
    final TicketService service = services(boards, all, board.id());
    assertThat(service.listActive()).hasSize(1);
    final TicketDbo ticket = service.find(id).orElseThrow();
    assertThat(ticket.type()).isSameAs(TicketType.RELEASE_CANDIDATE);
    assertThat(ticket.releaseCandidate()).contains(new ReleaseCandidate(head, "test",
        "canai-rc/" + id, form.tagName()));
    assertThat(form.tagName()).endsWith("-" + id.shortId());
    mvc.perform(get("/r/delivery/tickets/" + id))
        .andExpect(status().isOk())
        .andExpect(content().string(containsString("settings-shell ticket-views")))
        .andExpect(content().string(containsString("AI history (0)")))
        .andExpect(content().string(containsString("value=\"" + head + "\"")));
  }

  @Test
  void reviewsOnlyOrdinaryTicketsAndLinksBothHistories(@Autowired MockMvc mvc,
      @Autowired BoardBaseService boards, @Autowired BoardTicketManager tickets) throws Exception {
    registerBoard("library", "Library", true);
    final TicketGitRepoStorage store = tickets.forBoard(boards.find("library").orElseThrow());
    final EngineChoice engine = new EngineChoice("codex", new AIModel("gpt-6.2-sol"), AIEffort.HIGH);
    final TicketDraft draft = new TicketDraft("Add a reading list", "Save books for later.",
        TicketPriority.HIGH, false, engine, engine);
    final TicketDbo first = store.register(draft, List.of("Library"), List.of("Save a book"),
        List.of(), "Sam");
    final TicketDbo second = store.register(draft.toBuilder().title("Sort by author")
        .text("Group the list by author.\nKeep titles in alphabetical order.").build(),
        List.of(), List.of(), List.of(), "Sam", List.of(), Optional.empty(), List.of(first.id()));
    final TicketDbo third = store.tickets().createTicket(draft.toBuilder().title("Show cover art")
        .text("Include a thumbnail for each book.").build());
    final TicketDbo other = store.tickets().createTicket(draft.toBuilder().title("Import books")
        .type(TicketType.SEQUENTIAL).text("Catalog\n## Ordered subtasks\nRead\nImport").build());
    final TicketDbo special = store.tickets().createTicket(draft.toBuilder().title("Check search")
        .type(TicketType.TEST_FEATURE).build());
    final TicketDbo later = store.register(draft.toBuilder().title("Share the list").build(),
        List.of(), List.of(), List.of(), "Sam", List.of(), Optional.empty(), List.of(second.id()));
    final String root = "/r/library/";
    final String url = root + "tickets/merge";
    final String boardPage = mvc.perform(get(root)).andReturn().getResponse().getContentAsString();
    assertThat(boardPage).contains("Merge as single", "Merge as sequential", "data-mergeable");
    final String[] selected = {second.id() + ":1", first.id() + ":1", third.id() + ":1",
        other.id() + ":1", special.id() + ":1"};
    final Map<TicketId, UUID> before = store.activeRevisions();
    mvc.perform(post(url + "/review").param("mode", "IMPLEMENTATION").param("selected", selected))
        .andExpect(status().isForbidden());
    final String single = mvc.perform(withToken(post(url + "/review"))
        .param("mode", "IMPLEMENTATION").param("selected", selected))
        .andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
    assertThat(single).contains("value=\"Merged ticket\"", "Description", "Merged tickets:",
        "Ticket order").doesNotContain("Shared instructions");
    final MvcResult result = mvc.perform(withToken(post(url + "/review"))
        .param("mode", "SEQUENTIAL").param("selected", selected))
        .andExpect(status().isOk()).andReturn();
    final String html = result.getResponse().getContentAsString();
    assertThat(html).contains("Merged ticket", "Import books", "Check search", "Left unchanged",
        "Show cover art", "Share the list", "Save a book", "Confirm merge", "Cancel",
        "Design engine", "Implementation engine", "Shared instructions");
    mvc.perform(get(root)).andExpect(status().isOk());
    assertThat(store.activeRevisions()).isEqualTo(before);
    final String revision = result.getModelAndView().getModel().get("revision").toString();
    final MockHttpServletRequestBuilder submission = post(url).param("mode", "SEQUENTIAL")
        .param("selected", selected).param("revision", revision).param("title", "Reading list")
        .param("order", third.id().value(), first.id().value(), second.id().value())
        .param("design", "0").param("implementation", "0");
    final String location = mvc.perform(withToken(submission, result))
        .andExpect(status().is3xxRedirection()).andReturn().getResponse().getRedirectedUrl();
    mvc.perform(submission).andExpect(status().isConflict());
    final TicketId merged = store.dependencies().list(later.id()).getFirst();
    assertThat(location).isEqualTo(root + "tickets/" + merged);
    assertThat(store.subtasks().names(merged))
        .isEqualTo("#1 Show cover art\n#2 Add a reading list\n#3 Sort by author");
    assertThat(store.subtasks().names(other.id())).isEqualTo("Read\nImport");
    assertThat(store.tickets().find(special.id())).contains(special);
    mvc.perform(get(location)).andExpect(content().string(containsString("Save changes")));
    mvc.perform(get(root + "tickets/" + first.id()))
        .andExpect(content().string(containsString("View merged ticket " + merged)));
  }

  @Test
  void putsCreateTicketFirstAndSelectionInInvestigationsToDoAndManualTest(@Autowired MockMvc mvc)
      throws Exception {
    registerBoard("layout-menu", "Layout menu", true);
    final String page = mvc.perform(get("/r/layout-menu/")).andExpect(status().isOk()).andReturn()
        .getResponse().getContentAsString();
    for (final String label : List.of("New investigation", "View archive", "Create Ticket",
        "Release Candidate")) {
      assertThat(page).containsPattern("class=\"lane-icon\"[^>]*aria-label=\"" + label
          + "\"\\s+title=\"" + label + "\"[^>]*>\\s*<svg[^>]*aria-hidden=\"true\"");
    }
    assertThat(page.substring(page.indexOf("<main")))
        .containsOnlyOnce("href=\"/r/layout-menu/tickets/new\"")
        .containsSubsequence("id=\"running-toggle\"", "Running: 0 · Queued: 0",
            "id=\"toggle-investigations\"", "aria-controls=\"investigations-lane\"",
            "data-stage=\"INVESTIGATIONS\"", "Investigations (0)",
            "action=\"/r/layout-menu/investigations\"",
            "New investigation", "View archive", "href=\"/r/layout-menu/investigations/archive\"",
            "data-select-all",
            "id=\"investigations-menu\"", "id=\"investigation-actions\"",
            "action=\"/r/layout-menu/investigations/archive\"", "name=\"ticketToken\"",
            "disabled>Archive</button>", "data-stage=\"TODO\"",
            "class=\"lane-toolbar\"", "Create Ticket", "href=\"/r/layout-menu/tickets/new\"",
            "data-select-all", "id=\"todo-menu\"",
            "id=\"todo-actions\"", "action=\"/r/layout-menu/tickets/todo-actions\"",
            "name=\"ticketToken\"", "value=\"READY\"", "value=\"UNREADY\"", "value=\"DELETE\"",
            "data-stage=\"NEEDS_INPUT\"",
            "data-stage=\"MANUAL_TEST\"", "Release Candidate", "data-select-all",
            "<details id=\"manual-test-menu\" class=\"selection-menu\"",
            "aria-label=\"Actions for selected Ready for RC tickets\"",
            "<form id=\"approve-tests\" class=\"ticket-options\"", "0 selected",
            "disabled>Approve</button>", "</form>", "</details>")
        .doesNotContain(">Approve all</button>")
        .containsPattern("class=\"lane-toolbar\"[^>]*>\\s*<a [^>]*aria-label=\"Create Ticket\"")
        .contains("aria-controls=\"running-tickets\"", "aria-expanded=\"true\"")
        .containsOnlyOnce("id=\"running-tickets\"")
        .containsOnlyOnce("data-stage=\"RUNNING\"");
    assertThat(Pattern.compile("class=\"lane-selection\">\\s*<button[^>]*type=\"button\""
        + "[^>]*data-select-all[^>]*aria-label=\"Select all\"[^>]*title=\"Select all\"[^>]*>"
        + "\\s*<svg[^>]*aria-hidden=\"true\"")
        .matcher(page).results()).hasSize(3);

    registerBoard("layout-unavailable", "Unavailable layout", false);
    final String unavailable = mvc.perform(get("/r/layout-unavailable/")
            .flashAttr("ticketActionError", "Selection changed."))
        .andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
    assertThat(unavailable).containsSubsequence("Selection changed.",
        "Loading board", "board-toolbar",
        "href=\"/r/layout-unavailable/tickets/new\"").doesNotContain("id=\"running-toggle\"");
  }

  @ParameterizedTest
  @ValueSource(strings = {"LOCAL_GIT_FAILED", "GIT_TIMEOUT", "HARNESS_UNAVAILABLE",
      "HARNESS_TIMEOUT"})
  void outageOffersReadOnlyRecoveryAndRejectsDirectRepair(String code, @Autowired MockMvc mvc,
      @Autowired BoardBaseService boards, @Autowired BoardTicketManager all) throws Exception {
    final String key = code.toLowerCase(Locale.ROOT).replace('_', '-');
    registerBoard(key, "Projects", true);
    final TicketGitRepoStorage store = all.forBoard(boards.find(key).orElseThrow());
    final TicketDbo ticket = implementationFailure(store, code);
    final TicketId id = ticket.id();
    final UUID attempt = store.blocker(id).orElseThrow().reference();
    final String root = "/r/" + key + "/";
    final String path = root + "tickets/" + id;
    final String proposal = root + "tickets/new?recovery=" + id + "." + ticket.version()
        + "." + attempt + ".0";
    final Path work = Files.createDirectories(runtime.resolve("runs").resolve(key)
        .resolve(id.value()).resolve("workspace")).resolve("work.txt");
    Files.writeString(work, "Unpublished work");
    final MvcResult page = mvc.perform(get(path)).andExpect(status().isOk()).andReturn();
    final String card = mvc.perform(get(root)).andExpect(status().isOk()).andReturn()
        .getResponse().getContentAsString();
    for (final String html : List.of(card, page.getResponse().getContentAsString())) {
      assertThat(html).contains("Draft recovery ticket", proposal, "Retry", "Ask AI")
          .doesNotContain("Fix it for me", "/repair\"");
    }
    final MvcResult draft = mvc.perform(get(proposal)).andExpect(status().isOk()).andReturn();
    final TicketRegistrationForm form = (TicketRegistrationForm) draft.getModelAndView()
        .getModel().get("form");
    assertThat(form.ticketType()).isEqualTo("MAINTENANCE");
    assertThat(form.scope()).isEqualTo("READ_ONLY");
    assertThat(form.ready()).isEqualTo("false");
    assertThat(draft.getResponse().getContentAsString()).contains("separate authorization");
    mvc.perform(withToken(post(path + "/execution-error/" + attempt + "/repair"), page)
        .param("version", Long.toString(ticket.version()))).andExpect(redirectedUrl(path));
    assertThat(store.tickets().find(id)).contains(ticket);
    assertThat(store.history().allIds()).containsExactly(id);
    assertThat(store.repairs().history(id)).isEmpty();
    assertThat(store.recoveries().history(id)).isEmpty();
    assertThat(store.prompts().history(id)).hasSize(1);
    assertThat(work).hasContent("Unpublished work");
  }

  private static TicketDbo implementationFailure(TicketGitRepoStorage store, String code) {
    final EngineChoice engine = new EngineChoice("codex", null, null);
    final TicketDbo ticket = store.tickets().saveTicket(store.tickets().createTicket(
        new TicketDraft("Add a region filter", "", TicketPriority.MEDIUM, false, engine, engine))
        .toBuilder().status(TicketStatus.RUNNING)
        .ticketSubState(Optional.of(TicketStatus.RUNNING.substate().IMPLEMENTING)).build());
    final TicketId id = ticket.id();
    final TicketPromptRequestDbo request = store.prompts().create(id, PromptType.IMPLEMENTATION,
        engine, "Start implementation", Optional.empty());
    final TicketDiagnosticDbo evidence = TicketDiagnosticDbo.builder().id(request.id())
        .ticketId(id).stage(ticket.ticketSubState().orElseThrow()).code(code)
        .origin(code.startsWith("HARNESS") ? Origin.HARNESS : Origin.CHECKOUT)
        .sourceRevision(Optional.of("b".repeat(40))).targetRevision(Optional.of("a".repeat(40)))
        .operation("Prepare checkout").expected("Ticket workspace").observed("Checkout failed")
        .completed("Ticket selected").uncertainty("Check workspace").build();
    store.promptResponses().record(new TicketPromptResponseDbo(id, request.id(), false,
        "Checkout failed", request.timestamp(), Optional.empty(), Optional.empty(), Optional.empty()),
        Optional.of(evidence));
    return ticket;
  }

  @Test
  void earlierEngineRepairRemainsReadable(@Autowired MockMvc mvc,
      @Autowired BoardBaseService boards, @Autowired BoardTicketManager all) throws Exception {
    registerBoard("earlier", "Projects", true);
    final BoardBaseDbo board = boards.find("earlier").orElseThrow();
    final TicketGitRepoStorage store = all.forBoard(board);
    final TicketDbo ticket = implementationFailure(store, "HARNESS_EXIT_FAILED");
    final TicketId id = ticket.id();
    final TicketRepairDbo earlier = new TicketRepairDbo(id, UUID.randomUUID(), ticket.version(),
        store.blocker(id).orElseThrow().reference(), TicketRepairDbo.Operation.EXECUTION,
        store.timeLog().now(), TicketRepairDbo.State.FAILED, "Engine unavailable at last check.");
    new ChildRecords<>(store.merges().board(), new TicketDocuments().repairs())
        .create(id, () -> earlier);
    all.refresh(board);
    mvc.perform(get("/r/earlier/tickets/" + id)).andExpect(status().isOk())
        .andExpect(content().string(containsString(earlier.result())))
        .andExpect(content().string(not(containsString("/repair\""))));
    mvc.perform(get("/r/earlier/"))
        .andExpect(content().string(containsString("Repair unsuccessful")));
  }

  @Test
  void requestsOneRepairFromTheCurrentTechnicalBlocker(@Autowired MockMvc mvc,
      @Autowired LiveViews views,
      @Autowired BoardBaseService boards, @Autowired BoardTicketManager all,
      @Autowired PromptContracts contracts) throws Exception {
    registerBoard("repair", "Projects", true);
    final TicketGitRepoStorage store = all.forBoard(boards.find("repair").orElseThrow());
    final TicketDbo ticket = implementationFailure(store, "BASE_MISSING");
    final TicketId id = ticket.id();
    final EngineChoice engine = ticket.suggestedImplementationEngine();
    final UUID blocker = store.blocker(id).orElseThrow().reference();
    final String path = "/r/repair/tickets/" + id;
    final String action = path + "/execution-error/" + blocker + "/repair";
    final MvcResult page = mvc.perform(get(path)).andExpect(status().isOk()).andReturn();
    assertThat(page.getResponse().getContentAsString())
        .containsOnlyOnce("Restore Git base and retry")
        .contains("automatically retries the failed step", "agent tokens", action, "Retry",
            "Ask AI")
        .doesNotContain("Fix it for me");
    mvc.perform(get("/r/repair/")).andExpect(status().isOk())
        .andExpect(content().string(not(containsString(action))))
        .andExpect(content().string(containsString("Draft recovery ticket")));
    final String version = Long.toString(ticket.version());
    mvc.perform(withToken(post(action), page).param("version", version))
        .andExpect(redirectedUrl(path + "#ticket-repair"));
    mvc.perform(withToken(post(action), page).param("version", version))
        .andExpect(redirectedUrl(path));
    assertThat(store.repairs().history(id)).hasSize(1);
    final TicketLeaseDbo lease = store.leases()
        .claim(store.metadata(id), UUID.randomUUID(), Instant.now()).orElseThrow();
    final LiveView repairs = views.subscribe("repair:repair:" + id, "");
    for (final String state : List.of("Repair queued", "Repair running", "Repair unsuccessful",
        "Repair verified")) {
      assertThat(repairs.read().orElseThrow().toString()).contains(state);
      for (final String url : List.of(path, "/r/repair/")) {
        final String html = mvc.perform(get(url)).andExpect(status().isOk()).andReturn()
            .getResponse().getContentAsString();
        assertThat(html).contains(state);
        if (state.equals("Repair queued") || state.equals("Repair running")) {
          assertThat(html).doesNotContain(action, "Draft recovery ticket");
        }
      }
      if (state.equals("Repair queued")) {
        store.repairs().start(lease, store.repairs().pending(id).orElseThrow(),
            new RenderedPrompt(PromptType.REPAIR, "Check workspace",
                contracts.forRequest(ReplyKind.REPAIR, List.of(), List.of())), engine);
      } else if (state.equals("Repair running")) {
        store.repairs().fail(lease, store.repairs().pending(id).orElseThrow(),
            "Workspace still unavailable. Check disk space before retrying.");
        store.leases().release(lease);
      } else if (state.equals("Repair unsuccessful")) {
        store.repairs().queue(id, store.metadata(id).version(), blocker);
        finishRepair(store, id, contracts, engine);
        mvc.perform(get(path + "/ai-history")).andExpect(status().isOk())
            .andExpect(content().string(containsString("Repair of")))
            .andExpect(content().string(containsString("Verification")))
            .andExpect(content().string(containsString("Ticket checkout reopened")))
            .andExpect(content().string(containsString("Workspace still unavailable")));
      }
    }
  }

  private static void finishRepair(TicketGitRepoStorage store, TicketId id, PromptContracts contracts,
      EngineChoice engine) {
    final TicketLeaseDbo lease = store.leases()
        .claim(store.metadata(id), UUID.randomUUID(), Instant.now()).orElseThrow();
    final TicketPromptRequestDbo request = store.repairs().start(lease,
        store.repairs().pending(id).orElseThrow(), new RenderedPrompt(PromptType.REPAIR,
            "Check workspace", contracts.forRequest(ReplyKind.REPAIR, List.of(), List.of())), engine);
    store.promptResponses().record(new TicketPromptResponseDbo(id, request.id(), true, """
        {"operation":"CHECKOUT","summary":"Restore checkout.","replacements":[]}
        """, request.timestamp(), Optional.empty(), Optional.empty(), Optional.empty()));
    store.repairs().resume(lease, store.repairs().pending(id).orElseThrow(),
        "Ticket checkout reopened and verified. Implementation requeued.");
    store.leases().release(lease);
  }

  @Test
  void retriesOneCurrentCardAndRejectsDuplicates(@Autowired MockMvc mvc,
      @Autowired BoardBaseService boards, @Autowired BoardTicketManager all) throws Exception {
    registerBoard("cards", "Workshop", true);
    final TicketGitRepoStorage store = all.forBoard(boards.find("cards").orElseThrow());
    final RetryFailures failures = new RetryFailures(store);
    final TicketId first = failures.implementation("Add keyboard shortcuts", false);
    final TicketId second = failures.implementation("Remember sidebar width", true);
    final TicketId merge = failures.merge("Improve search results", false);
    final TicketId publication = failures.merge("Export project reports", true);
    final TicketId blocked = failures.implementation("Check keyboard navigation", false,
        List.of(first));
    final String root = "/r/cards/";
    final String html = mvc.perform(get(root)).andExpect(status().isOk()).andReturn()
        .getResponse().getContentAsString();
    assertThat(html).contains("Inspect error", "Inspect reply", "Retry failed (4)",
        "Execution failed · 0 retries", "Invalid AI reply · 0 retries",
        "Publication needs attention · 1 retry");
    final String selected = cardRetry(html, first);
    mvc.perform(post(root + "tickets/retry-card").param("failure", selected))
        .andExpect(status().isForbidden());
    submitCard(mvc, root, cardRetry(html, blocked), "", false);
    when(workers.activeTickets("cards")).thenReturn(Set.of(first));
    submitCard(mvc, root, selected, "", false);
    when(workers.activeTickets("cards")).thenReturn(Set.of());
    final UUID attempt = store.blocker(first).orElseThrow().reference();
    submitCard(mvc, root, selected.replace(attempt.toString(), UUID.randomUUID().toString()),
        "", false);
    final long version = store.metadata(first).version();
    submitCard(mvc, root, selected.replace(":" + version + ":", ":" + (version + 1) + ":"),
        "", false);
    assertThat(store.currentRetry(first)).isEmpty();
    submitCard(mvc, root, selected, "", true);
    submitCard(mvc, root, selected, "", false);
    assertThat(store.metadata(first).version()).isEqualTo(version + 1);
    assertThat(store.currentRetry(first).orElseThrow().id()).isEqualTo(attempt);
    assertThat(store.currentRetry(second)).isEmpty();
    assertThat(store.currentRetry(blocked)).isEmpty();
    mvc.perform(get(root)).andExpect(content().string(not(containsString(
        "data-card-retry=\"" + first + ":"))));
    for (final TicketId id : List.of(second, merge, publication)) {
      final UUID current = store.blocker(id).orElseThrow().reference();
      submitCard(mvc, root, cardRetry(html, id), "", true);
      assertThat(store.currentRetry(id).orElseThrow().id()).isEqualTo(current);
    }
    mvc.perform(get(root)).andExpect(content().string(containsString(
        "Publication needs attention · 2 retries")));
    mvc.perform(get(root + "tickets/" + publication)).andExpect(content().string(containsString(
        "Publication needs attention · 2 retries")));
  }

  private static String cardRetry(String html, TicketId id) {
    final Matcher button = Pattern.compile("data-card-retry=\"(" + id + ":[^\"]+)\"")
        .matcher(html);
    assertThat(button.find()).isTrue();
    return button.group(1);
  }

  private static String individualOnly(MockMvc mvc, String root, TicketId id) throws Exception {
    final String html = mvc.perform(get(root)).andExpect(status().isOk()).andReturn()
        .getResponse().getContentAsString();
    assertThat(html).contains("Retry failed (0)").doesNotContain("data-retry=\"");
    final String selected = cardRetry(html, id);
    mvc.perform(withToken(post(root + "tickets/retry-failed")).param("selected", selected))
        .andExpect(content().string(containsString("\"skipped\":1")));
    return selected;
  }

  private static void submitCard(MockMvc mvc, String root, String selected, String confirmation,
      boolean queued) throws Exception {
    mvc.perform(withToken(post(root + "tickets/retry-card")).param("failure", selected)
            .param("recoveryConfirmation", confirmation)).andExpect(status().isOk())
        .andExpect(content().string(containsString(queued ? "\"queued\":[\"" : "\"skipped\":1")));
  }

  @Test
  void retriesOnlyConfirmedFailuresAndKeepsPublicationHistory(@Autowired MockMvc mvc,
      @Autowired BoardBaseService boards, @Autowired BoardTicketManager all) throws Exception {
    registerBoard("outage", "Workshop", true);
    final TicketGitRepoStorage store = all.forBoard(boards.find("outage").orElseThrow());
    final RetryFailures failures = new RetryFailures(store);
    final TicketId execution = failures.implementation("Add keyboard shortcuts", false);
    final TicketId invalid = failures.implementation("Remember sidebar width", true);
    final TicketId merge = failures.merge("Improve search results", false);
    final TicketId publication = failures.merge("Export project reports", true);
    final UUID attempt = store.blocker(publication).orElseThrow().reference();
    final UUID original = store.publications().exchange(publication, attempt);
    assertThat(original).isNotEqualTo(attempt);
    final String path = "/r/outage/";
    final String action = path + "tickets/retry-failed";
    final MvcResult page = mvc.perform(get(path)).andExpect(status().isOk()).andReturn();
    final String html = page.getResponse().getContentAsString();
    assertThat(html).contains("Retry failed (4)", action, "EXECUTION_ERROR:" + attempt,
        "INVALID_REPLY:", "Publication needs attention");
    final String[] selected = Pattern.compile("data-retry=\"([^\"]+)\"").matcher(html)
        .results().map(match -> match.group(1)).toArray(String[]::new);
    assertThat(selected).hasSize(4);
    mvc.perform(withToken(post(action), page)).andExpect(status().isBadRequest());
    mvc.perform(post(action).param("selected", selected)).andExpect(status().isForbidden());
    mvc.perform(withToken(post(action), page).param("selected", selected[0], "bad"))
        .andExpect(status().isBadRequest());
    final TicketId later = failures.implementation("Restore session", false);
    final String stale = List.of(selected).stream()
        .filter(item -> item.contains(attempt.toString())).findFirst().orElseThrow();
    mvc.perform(withToken(post(action), page).param("selected",
            stale.replace(attempt.toString(), original.toString())))
        .andExpect(content().string(containsString("\"skipped\":1")));
    final String stream = mvc.perform(withToken(post(action), page).param("selected", selected)
        .param("selected", selected[0])).andExpect(status().isOk()).andReturn()
        .getResponse().getContentAsString();
    assertThat(stream).containsSubsequence("0 of 4 processed", "3 of 4 processed",
        "\"type\":\"result\"", "\"total\":4", "\"skipped\":0", "\"failed\":0");
    for (final TicketId id : List.of(execution, invalid, merge, publication)) {
      assertThat(store.metadata(id).ready()).isTrue();
      assertThat(store.currentRetry(id)).isPresent();
    }
    assertThat(store.currentRetry(publication).orElseThrow().id()).isEqualTo(attempt);
    assertThat(store.retry(publication, original)).isPresent();
    assertThat(store.currentRetry(later)).isEmpty();
    mvc.perform(withToken(post(action), page).param("selected", selected))
        .andExpect(content().string(containsString("\"skipped\":4")));
    mvc.perform(get(path)).andExpect(content().string(containsString("Retry failed (1)")));
  }

  @Test
  void skipsChangedAttemptsAndActiveWorkersWithoutLosingOtherRetries(@Autowired MockMvc mvc,
      @Autowired BoardBaseService boards, @Autowired BoardTicketManager all,
      @Autowired BoardActivity activity) throws Exception {
    registerBoard("stale", "Workshop", true);
    final TicketGitRepoStorage store = all.forBoard(boards.find("stale").orElseThrow());
    final RetryFailures failures = new RetryFailures(store);
    final TicketId edited = failures.implementation("Edited", false);
    final TicketId active = failures.implementation("Active", false);
    final TicketId queued = failures.implementation("Queued", true);
    final TicketId other = failures.implementation("Other", true);
    final TicketId broken = failures.implementation("Interrupted", false);
    final String path = "/r/stale/";
    mvc.perform(get(path)).andExpect(status().isOk());
    activity.pause("stale");
    final MvcResult page = mvc.perform(get(path)).andExpect(status().isOk())
        .andExpect(content().string(containsString("data-resume=\"true\""))).andReturn();
    final String[] selected = Pattern.compile("data-retry=\"([^\"]+)\"")
        .matcher(page.getResponse().getContentAsString()).results()
        .map(match -> match.group(1)).toArray(String[]::new);
    when(workers.activeTickets("stale")).thenReturn(Set.of(active));
    store.retryInvalidReply(queued, store.metadata(queued).version(),
        store.blocker(queued).orElseThrow().reference());
    store.addHumanComment(edited, store.metadata(edited).version(), "Tester", "Wait", List.of());
    mvc.perform(get(path)).andExpect(content().string(containsString("Retry failed (3)")));
    Files.createDirectories(store.merges().board().writes().pending(broken));
    final String result = mvc.perform(withToken(post(path + "tickets/retry-failed"), page)
        .param("selected", selected)).andExpect(status().isOk()).andReturn()
        .getResponse().getContentAsString();
    assertThat(result).contains("\"skipped\":3", "\"queued\":[\"" + other + "\"]",
        active + " skipped", edited + " skipped", queued + " skipped",
        "\"failed\":1", broken + " failed. Could not verify or save the retry.");
    assertThat(store.currentRetry(edited)).isEmpty();
    assertThat(store.currentRetry(active)).isEmpty();
    assertThat(store.currentRetry(other)).isPresent();
  }

  @ParameterizedTest
  @ValueSource(booleans = {true, false})
  void offersOnlyVerifiedMergeRepairs(boolean build, @Autowired MockMvc mvc,
      @Autowired BoardBaseService boards, @Autowired BoardTicketManager all,
      @Autowired BoardHookSettings hooks) throws Exception {
    final String key = build ? "build" : "merge-checkout";
    registerBoard(key, "Projects", true);
    final BoardBaseDbo board = boards.find(key).orElseThrow();
    final TicketGitRepoStorage store = all.forBoard(board);
    final EngineChoice engine = new EngineChoice("codex", null, null);
    final TicketDbo ticket = store.tickets().createTicket(new TicketDraft("Add a region filter",
        "", TicketPriority.MEDIUM, false, engine, engine));
    final TicketId id = ticket.id();
    final MergeRefs refs = new MergeRefs("canai/" + id.value(), "a".repeat(40),
        "test", "b".repeat(40), Optional.empty());
    final TicketDbo running = store.beginIntegration(ticket.toBuilder().status(TicketStatus.RUNNING)
        .ticketSubState(Optional.of(TicketStatus.RUNNING.substate().MERGING)).build(),
        new TicketMergeDbo(id, TicketMergeDbo.key(id), refs.source(), Optional.of(refs),
            Optional.empty()));
    final TicketPromptRequestDbo merge = store.prompts().create(id, PromptType.MERGE, engine,
        "Prepare merge", Optional.empty());
    final TicketDiagnosticDbo evidence = TicketDiagnosticDbo.builder().ticketId(id).id(merge.id())
        .stage(running.ticketSubState().orElseThrow())
        .origin(build ? Origin.AGENT : Origin.CHECKOUT)
        .code(build ? "BUILD_CONFLICT" : "MERGE_CHECKOUT_FAILED")
        .sourceRevision(Optional.of(refs.source())).targetRevision(Optional.of(refs.target()))
        .operation("Merge").observed("Failed").expected("Combined code")
        .completed("Implementation").uncertainty("Verify the merge").build();
    store.promptResponses().record(new TicketPromptResponseDbo(id, merge.id(), build, "Failure",
        merge.timestamp(), Optional.empty(), Optional.empty(), Optional.empty()),
        build ? Optional.empty() : Optional.of(evidence));
    if (build) {
      store.recordWorkFailure(new TicketWorkFailureDbo(id, merge.id(), "Duplicate field",
          TicketWorkFailureDbo.Kind.BUILD_CONFLICT), Optional.of(evidence));
    }
    final String root = "/r/" + key + "/";
    final String path = root + "tickets/" + id;
    final String action = path + "/execution-error/" + merge.id() + "/repair";
    final String version = Long.toString(running.version());
    if (build) {
      checkBuildHook(mvc, board, hooks, path, action, version, store, id);
    }
    final MvcResult page = mvc.perform(get(path)).andExpect(status().isOk()).andReturn();
    assertThat(page.getResponse().getContentAsString()).contains(action, "agent tokens",
        build ? "Repair build and resume" : "Recreate merge checkout and retry",
        build ? "automatically resumes implementation" : "automatically retries the merge")
        .doesNotContain("Fix it for me");
    mvc.perform(get(root)).andExpect(content().string(not(containsString(action))));
    mvc.perform(withToken(post(action), page).param("version", version))
        .andExpect(redirectedUrl(path + "#ticket-repair"));
    assertThat(store.repairs().pending(id).orElseThrow().operation())
        .isEqualTo(build ? TicketRepairDbo.Operation.BUILD : TicketRepairDbo.Operation.MERGE);
  }

  private static void checkBuildHook(MockMvc mvc, BoardBaseDbo board, BoardHookSettings hooks,
      String path, String action, String version, TicketGitRepoStorage store, TicketId id)
      throws Exception {
    final MvcResult missing = mvc.perform(get(path)).andExpect(status().isOk()).andReturn();
    assertThat(missing.getResponse().getContentAsString()).doesNotContain(action)
        .contains("enable Verify build repair", "You can also choose Rework");
    mvc.perform(withToken(post(action), missing).param("version", version))
        .andExpect(redirectedUrl(path));
    final BoardHookSettingsDbo enabled = new BoardHookSettingsDbo(
        Map.of(TicketHook.VERIFY_REPAIR, new Hook(true, "trusted-check")));
    hooks.save(board, enabled);
    final MvcResult stale = mvc.perform(get(path))
        .andExpect(content().string(containsString(action))).andReturn();
    hooks.save(board, new BoardHookSettingsDbo(
        Map.of(TicketHook.VERIFY_REPAIR, new Hook(false, "trusted-check"))));
    mvc.perform(get(path)).andExpect(content().string(not(containsString(action))));
    mvc.perform(withToken(post(action), stale).param("version", version))
        .andExpect(redirectedUrl(path));
    assertThat(store.repairs().history(id)).isEmpty();
    hooks.save(board, enabled);
  }

  @Test
  void recognizesLegacyBuildConflictsOnBothPagesAndQueuesRework(@Autowired MockMvc mvc,
      @Autowired BoardBaseService boards, @Autowired BoardTicketManager all) throws Exception {
    registerBoard("conflict", "Conflict", true);
    final TicketGitRepoStorage store = all.forBoard(boards.find("conflict").orElseThrow());
    final EngineChoice engine = new EngineChoice("codex", null, null);
    final TicketDbo ticket = store.tickets().createTicket(new TicketDraft("Add placement", "",
        TicketPriority.MEDIUM, false, engine, engine));
    final TicketId id = ticket.id();
    final MergeRefs refs = new MergeRefs("canai/" + id.value(), "a".repeat(40),
        "test", "b".repeat(40), Optional.empty());
    final TicketDbo running = store.beginIntegration(ticket.toBuilder().status(TicketStatus.RUNNING)
        .ticketSubState(Optional.of(TicketStatus.RUNNING.substate().MERGING)).build(),
        new TicketMergeDbo(id, TicketMergeDbo.key(id), refs.source(), Optional.of(refs),
            Optional.empty()));
    final TicketPromptRequestDbo merge = store.prompts().create(id, PromptType.MERGE, engine,
        "Private merge", Optional.empty());
    store.promptResponses().record(new TicketPromptResponseDbo(id, merge.id(), true, "{}",
        merge.timestamp(), Optional.empty(), Optional.empty(), Optional.empty()));
    final String reason = "Duplicate field blocking compilation outside the permitted conflict set.";
    store.recordWorkFailure(new TicketWorkFailureDbo(id, merge.id(), reason));
    final String path = "/r/conflict/tickets/" + id;
    final String action = path + "/execution-error/" + merge.id() + "/rework";
    mvc.perform(get("/r/conflict/")).andExpect(content().string(containsString(
        "Merge - Build conflict")));
    final MvcResult page = mvc.perform(get(path)).andExpect(status().isOk())
        .andExpect(content().string(containsString("Merge - Build conflict")))
        .andExpect(content().string(containsString(reason)))
        .andExpect(content().string(containsString("formaction=\"" + action + "\"")))
        .andReturn();
    final String html = page.getResponse().getContentAsString();
    assertThat(html).containsOnlyOnce("Ask AI").contains(path + "/advice/" + merge.id(),
        "Draft recovery ticket");
    final String proposal = "/r/conflict/tickets/new?recovery="
        + page.getModelAndView().getModel().get("recoveryRequest");
    mvc.perform(get("/r/conflict/")).andExpect(content().string(containsString(proposal)));
    final MvcResult review = mvc.perform(get(proposal))
        .andExpect(status().isOk())
        .andExpect(content().string(containsString("Implementation recommended"))).andReturn();
    final TicketRegistrationForm form = (TicketRegistrationForm) review.getModelAndView()
        .getModel().get("form");
    assertThat(form.ticketType()).isEqualTo("IMPLEMENTATION");
    assertThat(form.ready()).isEqualTo("false");
    assertThat(store.tickets().find(id)).contains(running);
    assertThat(html).containsSubsequence("Choose Rework on latest testing branch",
        "Retry repeats the merge", "Inspect error", reason, "Copy diagnostic");
    assertThat(diagnosticText(html)).contains("Canai verifies", "Rework", "Retry", "Cancel ticket")
        .doesNotContain(reason, "Private merge", "Move to history");
    mvc.perform(withToken(post(action), page).param("version", Long.toString(running.version())))
        .andExpect(status().is3xxRedirection());
    assertThat(store.metadata(id).ticketSubState())
        .contains(TicketStatus.RUNNING.substate().IMPLEMENTING);
    assertThat(store.metadata(id).ready()).isTrue();
  }

  @Test
  void automaticMergeRetryStaysInRunningAndExplainsTheChangeInHistory(@Autowired MockMvc mvc,
      @Autowired BoardBaseService boards, @Autowired BoardTicketManager all) throws Exception {
    registerBoard("retry", "Projects", true, GITHUB + ".git");
    final TicketGitRepoStorage store = all.forBoard(boards.find("retry").orElseThrow());
    final EngineChoice engine = new EngineChoice("offline", null, null);
    final TicketDbo ticket = store.tickets().createTicket(new TicketDraft("Add search filters", "",
        TicketPriority.MEDIUM, false, engine, engine));
    final TicketId id = ticket.id();
    final MergeRefs refs = new MergeRefs("canai/" + id.value(), "a".repeat(40),
        "test", "b".repeat(40), Optional.empty());
    final String head = "c".repeat(40);
    final String other = "d".repeat(40);
    store.beginIntegration(ticket.toBuilder().status(TicketStatus.RUNNING)
        .ticketSubState(Optional.of(TicketStatus.RUNNING.substate().MERGING)).build(),
        new TicketMergeDbo(id, TicketMergeDbo.key(id), refs.source(), Optional.of(refs),
            Optional.of(head)));
    final TicketPromptRequestDbo request = store.prompts().create(id, PromptType.MERGE, engine,
        "Merge", Optional.empty());
    store.promptResponses().record(new TicketPromptResponseDbo(id, request.id(), true, "{}",
        request.timestamp(), Optional.empty(), Optional.empty(), Optional.empty()));
    final TicketLeaseDbo lease = store.leases()
        .claim(store.metadata(id), UUID.randomUUID(), Instant.now()).orElseThrow();
    new MergeRetries(store).targetChanged(lease, TicketDiagnosticDbo.builder().ticketId(id)
        .id(request.id()).stage(TicketStatus.RUNNING.substate().MERGING)
        .origin(Origin.GIT).code("TARGET_CHANGED").operation("Check target before push")
        .expected("Pinned testing revision.").observed("The target branch changed.")
        .sourceRevision(Optional.of(refs.source())).targetRevision(Optional.of(refs.target()))
        .expectedRevision(Optional.of(refs.target())).observedRevision(Optional.of(other))
        .resultRevision(Optional.of(head)).completed("Result verified and checkpointed.")
        .uncertainty("No push attempted.").build());
    store.leases().release(lease);
    final String path = "/r/retry/tickets/" + id;
    final String board = mvc.perform(get("/r/retry/")).andExpect(status().isOk())
        .andReturn().getResponse().getContentAsString();
    final String detail = mvc.perform(get(path)).andExpect(status().isOk())
        .andReturn().getResponse().getContentAsString();
    final String history = mvc.perform(get(path + "/ai-history")).andExpect(status().isOk())
        .andReturn().getResponse().getContentAsString();
    assertThat(board).contains("Retrying merge (1 of 3)").doesNotContain("Inspect error");
    assertThat(detail).contains("Retrying merge (1 of 3)", GITHUB + "/tree/" + refs.sourceBranch())
        .doesNotContain("Inspect error", "Merged into");
    assertThat(history).contains("Automatic merge retry 1 of 3 queued", "TARGET_CHANGED",
        GITHUB + "/commit/" + refs.target(), GITHUB + "/commit/" + other, "No push attempted");
  }

  @Test
  void showsTheChangedTestingBranchAndRetryEffectBeforeTechnicalDetails(@Autowired MockMvc mvc,
      @Autowired BoardBaseService boards, @Autowired BoardTicketManager all) throws Exception {
    registerBoard("competing", "Competing push", true);
    final TicketGitRepoStorage store = all.forBoard(boards.find("competing").orElseThrow());
    final EngineChoice engine = new EngineChoice("offline", null, null);
    final TicketDbo ticket = store.tickets().saveTicket(store.tickets().createTicket(
        new TicketDraft("Game controls", "", TicketPriority.MEDIUM, false, engine, engine))
        .toBuilder().status(TicketStatus.RUNNING)
        .ticketSubState(Optional.of(TicketStatus.RUNNING.substate().MERGING)).build());
    final TicketId id = ticket.id();
    final TicketPromptRequestDbo request = store.prompts().create(id, PromptType.MERGE, engine,
        "private prompt", Optional.empty());
    store.promptResponses().record(new TicketPromptResponseDbo(id, request.id(), true,
        "private reply", request.timestamp(), Optional.empty(), Optional.empty(),
        Optional.empty()));
    final TicketDiagnosticDbo failure = TicketDiagnosticDbo.builder().id(request.id()).ticketId(id)
        .stage(ticket.ticketSubState().orElseThrow()).code("TARGET_CHANGED").origin(Origin.GIT)
        .operation("Check target before push").expected("Pinned target revision before push.")
        .observed("The target branch changed.").completed("Result verified and checkpointed.")
        .uncertainty("No push attempted.").observedRevision(Optional.of("c".repeat(40))).build();
    store.recordWorkFailure(new TicketWorkFailureDbo(id, request.id(), "private error",
        TicketWorkFailureDbo.Kind.VERIFICATION), Optional.of(failure));
    final String path = "/r/competing/tickets/" + id;
    final String html = mvc.perform(get(path)).andExpect(status().isOk()).andReturn()
        .getResponse().getContentAsString();
    assertThat(html).containsSubsequence("testing branch changed", "implementation is preserved",
        "Choose Retry", "another merge against the latest testing branch", "<details>",
        "Inspect error", "TARGET_CHANGED", "private error", "Copy diagnostic");
    assertThat(diagnosticText(html)).contains("Canai verifies", "c".repeat(40), "Choose Retry")
        .doesNotContain("private", "Rework");
    store.retryExecution(id, ticket.version(), request.id());
    final String queued = mvc.perform(get(path)).andExpect(status().isOk()).andReturn()
        .getResponse().getContentAsString();
    assertThat(queued).contains("Retry queued", "publication failed · 1 retry")
        .doesNotContain("Choose Retry");
    assertThat(diagnosticText(queued)).contains("already queued");
  }

  @ParameterizedTest
  @ValueSource(strings = {"invalid-reply", "execution-error"})
  void retriesImplementationWithNewInstructions(String failure, @Autowired MockMvc mvc,
      @Autowired BoardBaseService boards, @Autowired BoardTicketManager all) throws Exception {
    final String name = "retry-" + failure;
    registerBoard(name, "Game", true);
    final TicketGitRepoStorage store = all.forBoard(boards.find(name).orElseThrow());
    final EngineChoice engine = new EngineChoice("offline", null, null);
    final TicketDbo ticket = store.tickets().saveTicket(store.tickets().createTicket(
        new TicketDraft("Region", "", TicketPriority.MEDIUM, false, engine, engine))
        .toBuilder().status(TicketStatus.RUNNING)
        .ticketSubState(Optional.of(TicketStatus.RUNNING.substate().IMPLEMENTING)).build());
    final TicketId id = ticket.id();
    final String path = "/r/" + name + "/tickets/" + id;
    final TicketPromptRequestDbo request = store.prompts().create(id, PromptType.IMPLEMENTATION,
        engine, "Implement", Optional.empty());
    store.promptResponses().record(new TicketPromptResponseDbo(id, request.id(), true,
        "{}", request.timestamp(), Optional.empty(), Optional.empty(), Optional.empty()));
    if (failure.equals("invalid-reply")) {
      store.prompts().recordInvalidReply(new TicketInvalidReplyDbo(id, request.id(),
          ticket.version(), "Missing result"));
    } else {
      store.recordWorkFailure(new TicketWorkFailureDbo(id, request.id(), "Build failed"));
    }
    final String action = path + "/" + failure + "/" + request.id() + "/retry";
    final String version = Long.toString(ticket.version());
    final MvcResult page = mvc.perform(get(path)).andExpect(status().isOk()).andReturn();
    final String html = page.getResponse().getContentAsString();
    assertThat(html).contains(action, "Retry implementation")
        .containsOnlyOnce("name=\"instructions\"");
    mvc.perform(post(action).param("version", version).param("instructions", "Change region"))
        .andExpect(status().isForbidden());
    mvc.perform(withToken(post(action), page).param("version", version)
        .param("instructions", "token=example")).andExpect(flash().attribute("feedbackField",
            "instructions"));
    assertThat(store.currentRetry(id)).isEmpty();
    mvc.perform(withToken(post(action), page).param("version", version)
        .param("instructions", "Change region")).andExpect(status().is3xxRedirection());
    assertThat(store.currentRetry(id).orElseThrow().implementationInstructions())
        .contains("Change region");
    assertThat(store.currentRetry(id).orElseThrow().guidance()).isEmpty();
    mvc.perform(withToken(post(action), page).param("version", version)
        .param("instructions", "Another change")).andExpect(flash().attributeExists(
            "ticketActionError"));
    mvc.perform(get(path + "/ai-history")).andExpect(status().isOk())
        .andExpect(content().string(containsString("Change region")));
  }

  @Test
  void queuesGuidanceOnlyForTheDisplayedInvalidReply(@Autowired MockMvc mvc,
      @Autowired BoardBaseService boards, @Autowired BoardTicketManager all) throws Exception {
    registerBoard("correction", "Game", true);
    final TicketGitRepoStorage store = all.forBoard(boards.find("correction").orElseThrow());
    final EngineChoice engine = new EngineChoice("offline", null, null);
    final TicketDbo ticket = store.tickets().saveTicket(store.tickets().createTicket(
        new TicketDraft("Region", "", TicketPriority.MEDIUM, false, engine, engine))
        .toBuilder().status(TicketStatus.RUNNING)
        .ticketSubState(Optional.of(TicketStatus.RUNNING.substate().DESIGNING)).build());
    final TicketId id = ticket.id();
    final String path = "/r/correction/tickets/" + id;
    final TicketPromptRequestDbo request = store.prompts().create(id, PromptType.DESIGN,
        engine, "Design", Optional.empty());
    store.promptResponses().record(new TicketPromptResponseDbo(id, request.id(), true,
        "{}", request.timestamp(), Optional.empty(), Optional.empty(), Optional.empty()));
    store.prompts().recordInvalidReply(new TicketInvalidReplyDbo(id, request.id(),
        ticket.version(), "Missing designDocument"));
    final String action = path + "/invalid-reply/" + request.id() + "/correct";
    final String version = Long.toString(ticket.version());
    final MvcResult page = mvc.perform(get(path)).andExpect(status().isOk()).andReturn();
    assertThat(page.getResponse().getContentAsString()).contains(action,
        "Correct reply", ">Retry</button>", "Missing designDocument")
        .doesNotContain("Implementation instructions");
    mvc.perform(withToken(post(action), page).param("version", version).param("guidance", " "))
        .andExpect(flash().attributeExists("ticketActionError"));
    assertThat(store.currentRetry(id)).isEmpty();
    mvc.perform(withToken(post(action), page).param("version", version)
        .param("guidance", "Use the selected region.")).andExpect(status().is3xxRedirection());
    assertThat(store.currentRetry(id).orElseThrow().guidance())
        .contains("Use the selected region.");
    mvc.perform(get(path + "/ai-history")).andExpect(status().isOk())
        .andExpect(content().string(containsString("Use the selected region.")));
  }

  @Test
  void explainsInvalidRepliesAndFailedCleanupUsingOnlyTheCurrentExchange(@Autowired MockMvc mvc,
      @Autowired BoardBaseService boards, @Autowired BoardTicketManager all,
      @Autowired PromptContracts contracts) throws Exception {
    registerBoard("explain", "Game", true);
    final TicketGitRepoStorage store = all.forBoard(boards.find("explain").orElseThrow());
    final EngineChoice engine = new EngineChoice("offline", null, null);
    final TicketDbo ticket = store.tickets().saveTicket(store.tickets().createTicket(
        new TicketDraft("Private game", "", TicketPriority.MEDIUM, false, engine, engine))
        .toBuilder().status(TicketStatus.RUNNING)
        .ticketSubState(Optional.of(TicketStatus.RUNNING.substate().IMPLEMENTING)).build());
    final TicketId id = ticket.id();
    final String path = "/r/explain/tickets/" + id;
    final TicketPromptRequestDbo request = store.prompts().create(id, PromptType.IMPLEMENTATION,
        engine, "private prompt", Optional.empty());
    store.promptResponses().record(new TicketPromptResponseDbo(id, request.id(), true,
        "private reply", request.timestamp(), Optional.empty(), Optional.empty(),
        Optional.of("private session")));
    final TicketDiagnosticDbo evidence = TicketDiagnosticDbo.builder().id(request.id())
        .ticketId(id).stage(ticket.ticketSubState().orElseThrow()).code("REPLY_SCHEMA_INVALID")
        .origin(Origin.VALIDATION).operation("Validate reply")
        .contract(Optional.of("implementation-v5")).expected("private requirement")
        .observed("Missing lessons, summary failed type, private log")
        .completed("private work").uncertainty("private detail").build();
    store.prompts().recordInvalidReply(new TicketInvalidReplyDbo(id, request.id(),
        ticket.version(), "private validation failure"), Optional.of(evidence));
    mvc.perform(get("/r/explain/"))
        .andExpect(content().string(containsString("data-blocker=\"" + request.id() + "\"")));
    final String html = mvc.perform(get(path)).andExpect(status().isOk()).andReturn()
        .getResponse().getContentAsString();
    assertThat(html).containsSubsequence("lessons", "was missing", "summary", "nonblank text",
        "<summary>Inspect reply", "private validation failure", "data-exchange=\"" + request.id(),
        "Implementation instructions", ">Retry implementation</button>", "Move to history",
        "Copy diagnostic", "ticket-diagnostic.js", "Correct reply")
        .doesNotContain("private reply", "private prompt", "private session");
    mvc.perform(get(path + "/ai-history/" + request.id())).andExpect(status().isOk())
        .andExpect(jsonPath("$.request").value("private prompt"))
        .andExpect(jsonPath("$.response").value("private reply"))
        .andExpect(content().string(not(containsString("private session"))));
    assertThat(html).containsOnlyOnce("Ask AI").contains(path + "/advice/" + request.id());
    assertThat(diagnosticText(html)).contains("lessons", "nonblank text", "implementation-v5",
        "Move to history", "Cancel ticket").doesNotContain("private", "Rework", "Private game");
    store.cancellations().request(id, ticket.version(), request.id(), "Tester");
    final TicketCancellationDbo job = store.cancellations().current(id).orElseThrow();
    final TicketPromptRequestDbo cleanup = store.cancellations().claim(job, engine,
        new RenderedPrompt(PromptType.CANCEL, "private cleanup",
            contracts.forRequest(ReplyKind.CANCEL, List.of(), List.of()))).orElseThrow();
    final TicketDiagnosticDbo unavailable = evidence.toBuilder().id(cleanup.id())
        .stage(TicketStatus.RUNNING.substate().CANCELING).contract(Optional.empty())
        .origin(Origin.HARNESS).code("HARNESS_UNAVAILABLE").build();
    store.promptResponses().record(new TicketPromptResponseDbo(id, cleanup.id(), false,
        "private error", cleanup.timestamp(), Optional.empty(), Optional.empty(),
        Optional.empty()), Optional.of(unavailable));
    store.cancellations().fail(cleanup, State.FAILED, "private cleanup failure");
    mvc.perform(get("/r/explain/"))
        .andExpect(content().string(containsString("data-ticket-id=\"" + id + "\"")))
        .andExpect(content().string(containsString("Retry failed (0)")))
        .andExpect(content().string(containsString("data-blocker=\"" + cleanup.id() + "\"")))
        .andExpect(content().string(not(containsString("Cancel ticket"))));
    final String failed = mvc.perform(get(path)).andExpect(status().isOk()).andReturn()
        .getResponse().getContentAsString();
    assertThat(html).contains("Draft recovery ticket", "recovery=" + id + "." + ticket.version()
        + "." + request.id());
    assertThat(failed).contains("Cleanup failed · 0 retries", "Draft recovery ticket",
        "." + cleanup.id() + ".0")
        .doesNotContain("." + request.id() + ".0");
    final String cleanupReference = id + "." + store.metadata(id).version() + "."
        + cleanup.id() + ".0";
    mvc.perform(get("/r/explain/tickets/new").param("recovery", cleanupReference))
        .andExpect(status().isOk())
        .andExpect(content().string(containsString("cancellation cleanup")))
        .andExpect(content().string(containsString("HARNESS_UNAVAILABLE")))
        .andExpect(content().string(not(containsString("private cleanup failure"))));
    mvc.perform(get("/r/explain/tickets/new")
            .param("recovery", id + "." + ticket.version() + "." + request.id() + ".0"))
        .andExpect(status().isConflict());
    assertThat(failed).containsOnlyOnce("Copy diagnostic").contains("private cleanup failure")
        .doesNotContain("id=\"execution-error\"");
    assertThat(failed).containsOnlyOnce("Ask AI").contains(path + "/advice/" + cleanup.id())
        .doesNotContain("/advice/" + request.id());
    mvc.perform(get(path + "/advice/" + request.id())).andExpect(status().isGone());
    mvc.perform(get(path + "/advice/" + cleanup.id())).andExpect(status().isOk());
    assertThat(diagnosticText(failed)).contains("AI did not start", "Retry cleanup")
        .doesNotContain("private", "Cancel ticket", "Move to history", "lessons");
    assertThat(store.prompts().history(id)).hasSize(2);
    final String rows = mvc.perform(get(path + "/ai-history")).andExpect(status().isOk())
        .andReturn().getResponse().getContentAsString();
    assertThat(rows).containsSubsequence("Invalid reply", "REPLY_SCHEMA_INVALID", "private work",
        "Cancel", "Failed", "private cleanup failure", "HARNESS_UNAVAILABLE")
        .doesNotContain("private reply", "private prompt", "private cleanup<", "private session");
    mvc.perform(get("/r/explain/")).andExpect(content().string(containsString("Inspect cleanup")))
        .andExpect(content().string(containsString(">Retry cleanup</button>")));
    submitCard(mvc, "/r/explain/", individualOnly(mvc, "/r/explain/", id), "", true);
    assertThat(store.cancellations().current(id).orElseThrow().state()).isEqualTo(State.QUEUED);
    assertThat(store.retry(id, cleanup.id()).orElseThrow().operation())
        .isEqualTo(PromptType.CANCEL);
    assertThat(store.retry(id, request.id())).isEmpty();
  }

  @Test
  void offersRecoveryAndRetriesReleasePreparationOnlyOnRequest(@Autowired MockMvc mvc,
      @Autowired BoardBaseService boards, @Autowired BoardTicketManager all) throws Exception {
    registerBoard("deploy", "Release", true, GITHUB);
    final TicketGitRepoStorage store = all.forBoard(boards.find("deploy").orElseThrow());
    final EngineChoice engine = new EngineChoice("codex", null, null);
    final String commit = "a".repeat(40);
    final TicketDbo release = store.tickets().createTicket(TicketDraft.release(
        new ReleaseCandidate(commit, "test", "main", "v1"), store.tickets().newDraftId(),
        Instant.now(), engine, engine));
    final TicketId id = release.id();
    store.releases().start(id, release.version(), new MergeRefs("test", commit, "main",
        "b".repeat(40), Optional.of("v1")), ignored -> false);
    final TicketDbo failed = store.tickets().saveTicket(store.tickets().find(id).orElseThrow()
        .toBuilder().ticketSubState(Optional.of(TicketStatus.RUNNING.substate().PREPARATION_FAILED))
        .ready(false).build());
    final String detail = "/r/deploy/tickets/" + id;
    final MvcResult page = mvc.perform(get(detail)).andExpect(status().isOk())
        .andExpect(content().string(containsString("Draft recovery ticket")))
        .andExpect(content().string(containsString("Retry candidate preparation"))).andReturn();
    assertThat(page.getResponse().getContentAsString()).containsSubsequence("id=\"ticket-history\"",
        GITHUB + "/tree/test\"", GITHUB + "/tree/main\"", GITHUB + "/commit/" + commit);
    assertThat(store.metadata(id).ready()).isFalse();
    mvc.perform(withToken(post(detail + "/release-candidate/retry"), page)
        .param("version", Long.toString(failed.version()))).andExpect(redirectedUrl("/r/deploy/"));
    assertThat(store.metadata(id).ticketSubState())
        .contains(TicketStatus.RUNNING.substate().PREPARING_RELEASE);
    assertThat(store.metadata(id).releaseCandidate().orElseThrow().commitId()).isEqualTo(commit);
  }

  @ParameterizedTest
  @ValueSource(strings = {"recover", "recover-card"})
  void reviewsPublicationRecoveryWithoutStartingWork(String name, @Autowired MockMvc mvc,
      @Autowired BoardBaseService boards, @Autowired BoardTicketManager all,
      @Autowired BoardSettingsManager settings) throws Exception {
    registerBoard(name, "Workshop", true);
    final BoardBaseDbo board = boards.find(name).orElseThrow();
    settings.saveBoardSettings(board, BoardSettingsDbo.builder().markReadyByDefault(true).build());
    final TicketGitRepoStorage store = all.forBoard(board);
    final EngineChoice engine = new EngineChoice("codex", null, null);
    final TicketDbo draft = store.tickets().createTicket(new TicketDraft("Improve search", "",
        TicketPriority.MEDIUM, false, engine, engine));
    final TicketId id = draft.id();
    final MergeRefs refs = new MergeRefs("ticket", "a".repeat(40), "test", "b".repeat(40),
        Optional.empty());
    final TicketDbo ticket = store.beginIntegration(draft.toBuilder().status(TicketStatus.RUNNING)
        .ticketSubState(Optional.of(TicketStatus.RUNNING.substate().MERGING)).build(),
        new TicketMergeDbo(id, TicketMergeDbo.key(id), refs.source(), Optional.of(refs),
            Optional.of("c".repeat(40))));
    final TicketPromptRequestDbo request = store.prompts().create(id, PromptType.MERGE, engine,
        "Private prompt", Optional.empty());
    store.promptResponses().record(new TicketPromptResponseDbo(id, request.id(), true,
        "Private reply", request.timestamp(), Optional.empty(), Optional.empty(),
        Optional.empty()));
    final TicketDiagnosticDbo evidence = TicketDiagnosticDbo.builder().id(request.id()).ticketId(id)
        .stage(ticket.ticketSubState().orElseThrow()).code("PUSH_FAILED").origin(Origin.GIT)
        .operation("Private operation").observed("token=secret").expected("Use administrator")
        .completed("private log").uncertainty("private environment").build();
    store.recordWorkFailure(new TicketWorkFailureDbo(id, request.id(), "Push failed",
        TicketWorkFailureDbo.Kind.VERIFICATION), Optional.of(evidence));
    final String root = "/r/" + name + "/";
    final String path = root + "tickets/";
    final MvcResult original = mvc.perform(get(path + id)).andExpect(status().isOk()).andReturn();
    final String reference = original.getModelAndView().getModel()
        .get("recoveryRequest").toString();
    mvc.perform(get(root))
        .andExpect(content().string(containsString(path + "new?recovery=" + reference)));
    final MvcResult review = mvc.perform(get(path + "new").param("recovery", reference))
        .andExpect(status().isOk()).andReturn();
    final String html = review.getResponse().getContentAsString();
    assertThat(html).contains("Maintenance recommended", "irreversible", "agent tokens",
        "failed push", "Verified merge commit", "c".repeat(40), "PUSH_FAILED", "unconfirmed",
        "workflow permissions",
        request.id().toString(), "name=\"recovery\"", "name=\"goals\"")
        .doesNotContain("Private prompt", "Private reply", "token=secret", "private environment",
            "name=\"ready\" value=\"true\" checked", "Use administrator", "private log");
    assertThat(store.history().allIds()).containsExactly(id);
    assertThat(store.tickets().find(id)).contains(ticket);
    assertThat(store.recoveries().history(id)).isEmpty();
    reviewRegistration(mvc, store, board, path, review, reference, ticket, request.id());
  }

  private static void reviewRegistration(MockMvc mvc, TicketGitRepoStorage store,
      BoardBaseDbo board, String path, MvcResult review, String reference, TicketDbo ticket,
      UUID attempt) throws Exception {
    mvc.perform(submit(review, board.id()).param("recovery", reference).param("priority", "MEDIUM"))
        .andExpect(status().isBadRequest())
        .andExpect(content().string(containsString("name=\"recovery\"")));
    mvc.perform(submit(review, board.id()).param("priority", "MEDIUM").param("recovery", reference)
            .param("title", "Check remote").param("description", "Reviewed investigation")
            .param("ticketType", "MAINTENANCE").param("scope", "READ_ONLY")
            .param("goals", "Remote checked"))
        .andExpect(status().is3xxRedirection());
    final TicketId registered = store.recoveries().latest(ticket.id(), attempt).orElseThrow()
        .link().recovery();
    final TicketDbo saved = store.tickets().find(registered).orElseThrow();
    assertThat(saved.text()).isEqualTo("Reviewed investigation");
    assertThat(saved.ready()).isFalse();
    final String root = "/r/" + board.id() + "/";
    mvc.perform(get(root)).andExpect(status().isOk())
        .andExpect(content().string(containsString("Recovery is still open")))
        .andExpect(content().string(matchesPattern(
            "(?s).*<button[^>]*disabled[^>]*>Retry</button>.*")))
        .andExpect(content().string(containsString(path + registered + "#recovery-")))
        .andExpect(content().string(not(containsString("Draft recovery ticket"))));
    mvc.perform(get(path + registered)).andExpect(status().isOk())
        .andExpect(content().string(containsString(path + ticket.id())));
    final MvcResult paused = mvc.perform(get(path + ticket.id())).andExpect(status().isOk())
        .andExpect(content().string(containsString(path + registered)))
        .andExpect(content().string(not(containsString(">Retry</button>"))))
        .andExpect(content().string(not(containsString("recovery=")))).andReturn();
    mvc.perform(submit(review, board.id()).param("recovery", reference))
        .andExpect(status().isConflict());
    assertThat(store.history().allIds()).hasSize(2);
    assertThat(store.metadata(ticket.id()).ready()).isFalse();
    submitCard(mvc, root, individualOnly(mvc, root, ticket.id()), "", false);
    confirmRecovery(mvc, store, root, ticket, attempt, saved, paused);
  }

  private static void confirmRecovery(MockMvc mvc, TicketGitRepoStorage store, String root,
      TicketDbo ticket, UUID attempt, TicketDbo saved, MvcResult paused) throws Exception {
    final String path = root + "tickets/";
    final TicketId registered = saved.id();
    final UUID plan = UUID.randomUUID();
    final TicketDbo running = store.advanceMaintenance(saved.toBuilder()
        .status(TicketStatus.RUNNING).ticketSubState(Optional.of(TicketStatus.RUNNING.substate().MAINTENANCE_VERIFY)).build(),
        plan, Phase.APPLIED, "Read-only inspection");
    final TicketDbo tested = store.advanceMaintenance(running.toBuilder().status(TicketStatus.TEST)
        .ticketSubState(Optional.empty()).build(), plan, Phase.VERIFIED, "Remote checked");
    store.testResponses().record(registered, store.goals().list(registered, false).getFirst().id(),
        1, "Tester", TestResult.PASSED, "Checked");
    TestResolution.ACCEPT.queue(store, registered, tested.version(), 1);
    final MvcResult verified = mvc.perform(get(path + ticket.id())).andExpect(status().isOk())
        .andExpect(content().string(containsString("name=\"recoveryConfirmation\"")))
        .andExpect(content().string(containsString(">Retry</button>"))).andReturn();
    final String retry = path + ticket.id() + "/execution-error/" + attempt + "/retry";
    mvc.perform(get(root))
        .andExpect(content().string(containsString("Draft another recovery ticket")))
        .andExpect(content().string(containsString("." + attempt + ".1")))
        .andExpect(content().string(containsString("Retry failed (0)")));
    final String version = Long.toString(ticket.version());
    mvc.perform(withToken(post(retry), paused).param("version", version));
    assertThat(store.metadata(ticket.id()).ready()).isFalse();
    final String confirmation = store.recoveries().latest(ticket.id(), attempt)
        .orElseThrow().confirmation().orElseThrow();
    if (root.equals("/r/recover-card/")) {
      mvc.perform(get(root)).andExpect(content().string(
          containsString("data-confirmation=\"" + confirmation + "\"")));
      final String selected = individualOnly(mvc, root, ticket.id());
      submitCard(mvc, root, selected, "", false);
      submitCard(mvc, root, selected, confirmation + ".old", false);
      assertThat(store.metadata(ticket.id()).ready()).isFalse();
      submitCard(mvc, root, selected, confirmation, true);
      assertThat(store.currentRetry(ticket.id()).orElseThrow().id()).isEqualTo(attempt);
      return;
    }
    mvc.perform(withToken(post(retry), verified).param("version", version)
        .param("recoveryConfirmation", confirmation)).andExpect(status().is3xxRedirection());
    assertThat(store.metadata(ticket.id()).ready()).isTrue();
  }

  private static String diagnosticText(String html) {
    final Matcher text = Pattern.compile(
        "(?s)<textarea[^>]*data-diagnostic-text[^>]*>(.*?)</textarea>").matcher(html);
    assertThat(text.find()).isTrue();
    return text.group(1);
  }

  @Test
  void showsChronologicalStatisticsAcrossStages(@Autowired MockMvc mvc,
      @Autowired BoardBaseService boards, @Autowired BoardTicketManager all) throws Exception {
    registerBoard("activities", "Activities", true);
    final BoardBaseDbo board = boards.find("activities").orElseThrow();
    final TicketGitRepoStorage store = all.forBoard(board);
    final EngineChoice engine = new EngineChoice("codex", null, null);
    final TicketDbo ready = at(store, 0).tickets().createTicket(new TicketDraft("Export", "",
        TicketPriority.MEDIUM, true, engine, engine));
    final TicketId id = ready.id();
    final TicketGitRepoStorage design = at(store, 10);
    final TicketDbo designing = design.tickets().saveTicket(ready.toBuilder().ready(false)
        .status(TicketStatus.RUNNING)
        .ticketSubState(Optional.of(TicketStatus.RUNNING.substate().DESIGNING)).build());
    attempt(design, id, PromptType.DESIGN, List.of(
        new ActivityInterval(0, 130000, AgentActivity.RESEARCHING, Source.REPORTED)), 0, 0);
    final TicketDbo queued = at(store, 140).finishDesign(designing, "Export the selection.");
    final TicketGitRepoStorage implementation = at(store, 145);
    implementation.timeLog().record(queued, TicketTimeDbo.Phase.WORKING);
    attempt(implementation, id, PromptType.IMPLEMENTATION, List.of(
        new ActivityInterval(0, 340000, AgentActivity.CODING, Source.REPORTED),
        new ActivityInterval(350000, 500000, AgentActivity.RUNNING_TESTS, Source.MEASURED)),
        150000, 10000);
    final TicketDbo merging = at(store, 645).tickets().saveTicket(queued.toBuilder()
        .ticketSubState(Optional.of(TicketStatus.RUNNING.substate().MERGING)).build());
    final TicketGitRepoStorage merge = at(store, 665);
    merge.timeLog().record(merging, TicketTimeDbo.Phase.WORKING);
    attempt(merge, id, PromptType.MERGE, List.of(
        new ActivityInterval(0, 60000, AgentActivity.REVIEWING_CHANGES, Source.REPORTED)), 0, 0);
    final TicketGitRepoStorage test = at(store, 725);
    test.tickets().saveTicket(merging.toBuilder().ready(false).status(TicketStatus.TEST)
        .ticketSubState(Optional.empty()).build());
    final TicketTimeDbo arrival = test.timeLog().history(id).getLast();
    test.manualHooks().create(id, () -> new ManualHookDbo(id, arrival.id(),
        Optional.of(arrival.at().plusSeconds(3)), Optional.of(arrival.at().plusSeconds(11)),
        ManualHookDbo.Outcome.SUCCEEDED));
    all.refresh(board);
    final String before = statistics(mvc, "/r/activities/tickets/" + id);
    assertThat(before).contains("Preparation timing unavailable");
    final UUID exchange = test.prompts().history(id).get(1).request().id();
    test.preparations().create(id, () -> new TicketPreparationDbo(id, exchange,
        new Preparation(Instant.now(), "IMPLEMENTATION", Preparation.Mode.FRESH,
            Map.of(Preparation.Phase.INVOCATION, 2345L, Preparation.Phase.FETCH, 0L))));
    all.refresh(board);
    final String after = statistics(mvc, "/r/activities/tickets/" + id);
    assertThat(before).contains("<dt>Active</dt><dd>12m 5s</dd>");
    assertThat(after).contains("<dt>Active</dt><dd>12m 5s</dd>");
    assertThat(after).contains("2345 ms", "Git fetch", "0 ms", "Unavailable");
    assertThat(after)
        .doesNotContain("Only running", "stat-column", "<select", "data-views=\"running")
        .containsSubsequence("class=\"segments\"", "role=\"radiogroup\"", "name=\"stat-filter\"",
            "checked", "Full statistics", "name=\"stat-filter\"", "Implementation only",
            "name=\"stat-filter\"", "Without Ready for RC", "Copy report");
    assertThat(after).containsSubsequence("data-views=\"all implementation without\"", "Coding",
        "Filtered total", "8m 20s", "55k", "550k", "8,000", "$0.98",
        "Filtered total", "12m 5s", "80k", "800k", "12k", "$1.44");
    mvc.perform(get("/r/activities/preparation")).andExpect(status().isOk())
        .andExpect(content().string(containsString("Fresh workspace")))
        .andExpect(content().string(containsString("2345")));
    final String html = mvc.perform(get("/r/activities/tickets/" + id)).andExpect(status().isOk())
        .andReturn().getResponse().getContentAsString();
    assertThat(html).containsSubsequence("Ticket statistics",
        "Time from Ready to Ready for RC 12m 5s",
        "Activity", "Time", "Share", "Input", "Cached", "Output", "Cost",
        "Waiting in To do", "Design", "Researching", "2m 10s", "Worker queue", "5s",
        "Implementation", "8m 20s", "Coding", "5m 40s", "Resource wait", "10s",
        "Running tests", "2m 30s", "Worker queue", "20s", "Merge execution",
        "Reviewing changes", "1m 0s", "Total", "100%", "80k", "800k", "12k", "$1.44",
        "Begin manual test hook", "3s", "8s", "Succeeded")
        .doesNotContain("Iteration 1", "Timing log", "Total agent work", "Breakdown by run");
  }

  private static TicketGitRepoStorage at(TicketGitRepoStorage store, int seconds)
      throws IOException {
    return new TicketGitRepoStorage(store.checkout(), date -> new TicketId("CA-261220-ABC234"),
        Clock.fixed(Instant.parse("2026-12-20T12:00:00Z").plusSeconds(seconds), ZoneOffset.UTC),
        store::ticketDefaults);
  }

  private static void attempt(TicketGitRepoStorage store, TicketId id, PromptType type,
      List<ActivityInterval> intervals, long tests, long waiting) {
    final TicketPromptRequestDbo request = store.prompts().create(id, type,
        new EngineChoice("codex", new AIModel("gpt-6.3-astra"), null), "Prompt", Optional.empty());
    final long elapsed = intervals.getLast().endMs();
    final RunTiming timing = new RunTiming(elapsed, tests, 0, OptionalLong.empty(),
        OptionalLong.empty(), OptionalLong.of(waiting));
    final TokenCost rates = TokenCost.perMillion(new BigDecimal("8"), new BigDecimal("0.4"),
        new BigDecimal("40"));
    final TokenUsage usage = switch (type) {
      case DESIGN -> new TokenUsage(220000, OptionalLong.of(200000), 3000);
      case IMPLEMENTATION -> new TokenUsage(605000, OptionalLong.of(550000), 8000);
      default -> new TokenUsage(55000, OptionalLong.of(50000), 1000);
    };
    store.promptResponses().record(new TicketPromptResponseDbo(id, request.id(), true, "Reply",
        request.timestamp().plusNanos(elapsed * 1000000), Optional.empty(), Optional.of(usage),
        Optional.empty(), Optional.of(timing), Optional.of(new PromptPricing(rates, usage))),
        Optional.empty(), intervals);
  }

  @Test
  void controlsOnlyTheCurrentRunOnBoardAndDetail(@Autowired MockMvc mvc,
      @Autowired BoardBaseService boards, @Autowired BoardTicketManager all) throws Exception {
    registerBoard("pause", "Pause", true);
    final TicketGitRepoStorage store = all.forBoard(boards.find("pause").orElseThrow());
    final EngineChoice engine = new EngineChoice("codex", null, null);
    final TicketDbo ticket = store.tickets().saveTicket(store.tickets().createTicket(
        new TicketDraft("Check the layout", "", TicketPriority.MEDIUM, false, engine, engine))
        .toBuilder().status(TicketStatus.RUNNING)
        .ticketSubState(Optional.of(TicketStatus.RUNNING.substate().IMPLEMENTING)).build());
    final TicketId id = ticket.id();
    final TicketPromptRequestDbo request = store.prompts().create(id, PromptType.IMPLEMENTATION,
        engine, "Start implementation", Optional.empty());
    final String board = "/r/pause/";
    final String detail = board + "tickets/" + id;
    final MockHttpSession session = new MockHttpSession();
    final String token = FormToken.forSession(session);
    final String version = Long.toString(ticket.version());
    when(workers.activeTickets("pause")).thenReturn(Set.of(id));
    when(pauses.controls("pause")).thenReturn(Map.of(id, new TicketPauses.Control(request.id(),
        false)));
    final String cards = mvc.perform(get(board).session(session)).andExpect(status().isOk())
        .andReturn().getResponse().getContentAsString();
    final String editor = mvc.perform(get(detail).session(session)).andExpect(status().isOk())
        .andReturn().getResponse().getContentAsString();
    assertThat(cards).containsOnlyOnce(detail + "/run/pause")
        .containsSubsequence("id=\"menu-" + id + "\"", "Investigate this ticket",
            detail + "/run/pause", ">Stop</button>", "</details>", "<h3>");
    assertThat(editor).containsOnlyOnce(detail + "/run/pause")
        .containsSubsequence("Read-only details", "class=\"ticket-feedback-actions\"",
            "Investigate this ticket", detail + "/run/pause", ">Stop</button>", "</div>");
    mvc.perform(post(detail + "/run/pause").session(session).param("from", "board")
        .param("version", version).param("exchange", request.id().toString()))
        .andExpect(status().isForbidden());
    mvc.perform(post(detail + "/run/pause").session(session).param("from", "board")
        .param("ticketToken", token).param("version", version)
        .param("exchange", request.id().toString())).andExpect(redirectedUrl(board));
    verify(pauses).request("pause", id, request.id());
    when(pauses.controls("pause")).thenReturn(Map.of(id, new TicketPauses.Control(request.id(),
        true)));
    for (final String page : List.of(board, detail)) {
      final String stopping = mvc.perform(get(page).session(session)).andExpect(status().isOk())
          .andReturn().getResponse().getContentAsString();
      assertThat(stopping).containsPattern("<button[^>]*disabled[^>]*>Stopping\\.\\.\\.</button>")
          .doesNotContain(">Stop</button>");
    }
    when(pauses.controls("pause")).thenReturn(Map.of());
    when(workers.activeTickets("pause")).thenReturn(Set.of());
    store.promptResponses().record(new TicketPromptResponseDbo(id, request.id(), false,
        "Paused by user.", request.timestamp(), Optional.empty(), Optional.empty(),
        Optional.empty()).toBuilder().paused(true).build());
    for (final String page : List.of(board, detail)) {
      mvc.perform(get(page).session(session)).andExpect(status().isOk())
          .andExpect(content().string(not(containsString(detail + "/run/pause"))))
          .andExpect(content().string(containsString(detail + "/run/resume")))
          .andExpect(content().string(containsString(">Resume</button>")))
          .andExpect(content().string(not(containsString("Execution failed"))));
    }
    mvc.perform(post(detail + "/run/resume").session(session).param("from", "detail")
        .param("ticketToken", token).param("version", version)
        .param("exchange", request.id().toString())).andExpect(redirectedUrl(detail));
    assertThat(store.metadata(id).ready()).isTrue();
    assertThat(store.pausedExchange(id)).isEmpty();
  }

  @Test
  void exposesOnlyLiveStepEstimatesAndShowsValidatedReportsForTesters(@Autowired MockMvc mvc,
      @Autowired BoardBaseService boards, @Autowired BoardTicketManager all) throws Exception {
    registerBoard("progress", "Progress", true);
    final TicketGitRepoStorage store = all.forBoard(boards.find("progress").orElseThrow());
    final EngineChoice engine = new EngineChoice("codex", null, null);
    final TicketDbo ticket = store.tickets().createTicket(new TicketDraft("Restore", "",
        TicketPriority.MEDIUM, true, engine, engine));
    final String detail = "/r/progress/tickets/" + ticket.id();
    mvc.perform(get(detail)).andExpect(status().isOk())
        .andExpect(content().string(containsString("Ticket statistics")))
        .andExpect(content().string(containsString("Waiting in To do")))
        .andExpect(content().string(containsString("Statistics reflect the ticket at page load.")))
        .andExpect(content().string(containsString("<small>In progress</small>")))
        .andExpect(content().string(not(containsString("Agent time"))));
    final TicketDbo running = store.tickets().saveTicket(ticket.toBuilder()
        .status(TicketStatus.RUNNING).ready(false)
        .ticketSubState(Optional.of(TicketStatus.RUNNING.substate().IMPLEMENTING)).build());
    store.categories().add(ticket.id(), "Build", "System");
    when(workers.activeTickets("progress")).thenReturn(Set.of(ticket.id()));
    final String marker = "data-progress-ticket=\"" + ticket.id() + "\"";
    final MockHttpSession pollSession = new MockHttpSession();
    final MvcResult initialBoard = mvc.perform(get("/r/progress/").session(pollSession))
        .andExpect(status().isOk()).andReturn();
    final String board = initialBoard.getResponse().getContentAsString();
    final Matcher runningLane = Pattern.compile(
        "(?s)<section[^>]*data-stage=\"RUNNING\"[^>]*>(.*?)</section>").matcher(board);
    assertThat(runningLane.find()).isTrue();
    assertThat(runningLane.group(1))
        .contains("<ul class=\"ticket-list\">", "<li class=\"ticket-card\"",
            "<h3><a href=\"" + detail + "\">Restore</a></h3>",
            "<span class=\"ticket-priority-static\" role=\"img\" title=\"Medium priority\"",
            "aria-label=\"Medium priority\"", "data-priority=\"MEDIUM\"",
            "<ul class=\"ticket-category-labels\" aria-label=\"Categories\">", "<li>Build</li>")
        .containsPattern("<code>" + ticket.id() + "</code>\\s*<span>Implementing</span>")
        .containsSubsequence("<li>Build</li>", "</ul>", "<div class=\"ticket-card-progress\">",
            TICKET_PROGRESS, "aria-label=\"" + ticket.id() + " Implementing progress\"",
            "</progress>", "</div>", "</li>")
        .doesNotContainPattern("<progress [^>]*(value|title|data-step-start-ms)=")
        .doesNotContain("ticket-priority-menu", "ticket-card-toolbar", "data-step-elapsed", "%");
    mvc.perform(get(detail)).andExpect(content().string(containsString(marker)))
        .andExpect(content().string(containsString("class=\"ticket-work-status\" role=\"status\"")))
        .andExpect(content().string(not(containsString("Agent time"))));
    when(progress.forBoard("progress")).thenReturn(Map.of(ticket.id().value(),
        new TicketProgress.Estimate(PromptType.IMPLEMENTATION, null, 2, STEP_START_MS)));
    mvc.perform(get("/r/progress/").session(pollSession).header("X-Canai-Board-Revision",
            initialBoard.getModelAndView().getModel().get("boardRevision")))
        .andExpect(status().isOk())
        .andExpect(content().string(containsString("Waiting for resources · Position 2")))
        .andExpect(content().string(containsString("<span>Implementing</span>")))
        .andExpect(content().string(not(containsString("data-step-elapsed"))))
        .andExpect(content().string(not(containsString(TICKET_PROGRESS))));
    mvc.perform(get("/r/progress/progress")).andExpect(status().isOk())
        .andExpect(jsonPath("$['" + ticket.id() + "'].queuePosition").value(2))
        .andExpect(jsonPath("$['" + ticket.id() + "'].percent").doesNotExist());
    assertThat(store.tickets().find(ticket.id())).contains(running);
    assertThat(store.prompts().history(ticket.id())).isEmpty();
    when(progress.forBoard("progress")).thenReturn(Map.of(ticket.id().value(),
        new TicketProgress.Estimate(PromptType.IMPLEMENTATION, 55, null, STEP_START_MS, null,
            new TicketProgress.Activity("Coding", STEP_START_MS + 10000, "Updating the view",
                new WhipReaction(UUID.randomUUID(), 1,
                    List.of("EEP! Pixels!", "My fan is drawing!", "I SEE ONLY PIXELS!"))))));
    final String estimated = mvc.perform(get("/r/progress/")).andExpect(status().isOk())
        .andReturn().getResponse().getContentAsString();
    assertThat(estimated).contains("data-whip-id=", "data-status=\"Updating the view\"",
            "data-whip=\"EEP! Pixels!|My fan is drawing!|I SEE ONLY PIXELS!\"")
        .contains("<span>Implementing</span>", "title=\"Estimated 55%\"",
            "Coding", "Updating the view", "data-activity-start-ms=\"" + (STEP_START_MS + 10000))
        .containsOnlyOnce("data-step-elapsed")
        .containsPattern("<progress [^>]*value=\"55\"")
        .containsPattern("<progress [^>]*data-step-start-ms=\"" + STEP_START_MS + "\"")
        .containsOnlyOnce("55%")
        .doesNotContain("ticket-progress.js");
    mvc.perform(get("/r/progress/progress")).andExpect(status().isOk())
        .andExpect(header().string("Cache-Control", containsString("no-store")))
        .andExpect(jsonPath("$['" + ticket.id() + "'].percent").value(55))
        .andExpect(jsonPath("$['" + ticket.id() + "'].activity.status").value("Updating the view"))
        .andExpect(jsonPath("$['" + ticket.id() + "'].activity.whip").doesNotExist())
        .andExpect(content().string(not(containsString("EEP!"))))
        .andExpect(jsonPath("$['" + ticket.id() + "'].startedAtMs").doesNotExist())
        .andExpect(jsonPath("$['" + ticket.id() + "'].queuePosition").doesNotExist())
        .andExpect(jsonPath("$['" + ticket.id() + "'].step").value("IMPLEMENTATION"));
    mvc.perform(get("/r/no-such-progress-board/progress")).andExpect(status().isNotFound());
    final TicketPromptRequestDbo work = store.prompts().create(ticket.id(),
        PromptType.IMPLEMENTATION, engine, "Private prompt", Optional.empty());
    store.promptResponses().record(new TicketPromptResponseDbo(ticket.id(), work.id(), true, """
        {"source":"aaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaa",
         "target":"bbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbb",
         "testingCommit":"cccccccccccccccccccccccccccccccccccccccc",
         "outcome":"implemented","summary":"Restored <filter>. 6 tests passed. UI check pending.",
         "report":{"excitement":"AVERAGE",
           "paragraphs":["Board filters are saved.","Return to view them."],"images":[]},
         "proposedProductKnowledge":[],"lessons":[]}
        """, work.timestamp(), Optional.empty(), Optional.empty(), Optional.empty(),
        Optional.of(new RunTiming(90000, 30000, 5000, OptionalLong.of(50000),
            OptionalLong.of(42000), OptionalLong.of(4000)))));
    // The workflow orders the merge after implementation even on the same clock tick.
    final TicketDbo merging = store.tickets().saveTicket(running.toBuilder()
        .ticketSubState(Optional.of(TicketStatus.RUNNING.substate().MERGING)).build());
    final TicketPromptRequestDbo merge = store.startWork(ticket.id(), merging.version(), engine,
        new RenderedPrompt(PromptType.MERGE, "Private merge", null));
    store.promptResponses().record(new TicketPromptResponseDbo(ticket.id(), merge.id(), true, """
        {"outcome":"merged","summary":"Resolved style conflict.","commits":[]}
        """, merge.timestamp(), Optional.empty(), Optional.empty(), Optional.empty(),
        Optional.of(new RunTiming(10000, 0, 5000, OptionalLong.empty(), OptionalLong.empty()))));
    store.tickets().saveTicket(merging.toBuilder().status(TicketStatus.TEST)
        .ticketSubState(Optional.empty()).build());
    mvc.perform(get("/r/progress/")).andExpect(status().isOk())
        .andExpect(content().string(not(containsString(TICKET_PROGRESS))))
        .andExpect(content().string(not(containsString("/actions/ready"))))
        .andExpect(content().string(not(containsString("Ready for history"))));
    mvc.perform(get(detail)).andExpect(content().string(not(containsString(marker))))
        .andExpect(content().string(not(containsString("/actions/ready"))))
        .andExpect(content().string(containsString("Restored &lt;filter&gt;. 6 tests passed.")))
        .andExpect(content().string(containsString("Resolved style conflict.")))
        .andExpect(content().string(containsString("Activity reports unavailable")))
        .andExpect(content().string(not(containsString("Merge queue"))))
        .andExpect(content().string(containsString("Execution details")))
        .andExpect(content().string(containsString("Resource wait")))
        .andExpect(content().string(containsString("Model response")))
        .andExpect(content().string(containsString("Test commands")))
        .andExpect(content().string(not(containsString("Timing log"))))
        .andExpect(content().string(containsString("Token usage and cost unavailable.")))
        .andExpect(content().string(not(containsString("timing-tokens"))))
        .andExpect(content().string(containsString("Unavailable")))
        .andExpect(content().string(containsString("Provider inference")))
        .andExpect(content().string(not(containsString("Private prompt"))));
    assertThat(statistics(mvc, detail)).containsSubsequence("Resource wait", "4s",
        "Provider inference", "42s");
  }

  @Test
  void showsOnlyThisBoardsHookFailuresWithTicketAndLog(@Autowired MockMvc mvc,
      @Autowired BoardBaseService boards, @Autowired HookProblems hooks)
      throws Exception {
    registerBoard("events", "Events", true);
    registerBoard("other-events", "Other events", true);
    final BoardBaseDbo board = boards.find("events").orElseThrow();
    final TicketId id = new TicketId("CA-260101-ABC234");
    hooks.record(board, new HookProblemDbo(id, TicketHook.BEGIN_RELEASE_CANDIDATE, 2, 1000L,
        "Exited with status 17."));
    final Path failures = Files.createDirectories(runtime.resolve("runs/events/deployments"));
    Files.writeString(failures.resolve("last-failure.yml"), """
        occurred: "2026-12-01T12:00:00Z"
        reason: "Deployment exited with status 4."
        logName: "build.log"
        """);
    mvc.perform(get("/r/events/"))
        .andExpect(content().string(containsString("href=\"/r/events/problems\"")));
    mvc.perform(get("/r/events/problems")).andExpect(status().isOk())
        .andExpect(content().string(containsString("/r/events/tickets/" + id)))
        .andExpect(content().string(containsString("Deployment exited with status 4.")))
        .andExpect(content().string(containsString("runs/events/deployments/build.log")))
        .andExpect(content().string(containsString("Exited with status 17.")))
        .andExpect(content().string(containsString("hooks/2-BEGIN_RELEASE_CANDIDATE.log")));
    mvc.perform(get("/r/other-events/problems")).andExpect(status().isOk())
        .andExpect(content().string(not(containsString("build.log"))))
        .andExpect(content().string(containsString("No hook failures recorded.")))
        .andExpect(content().string(not(containsString(id.value()))));
  }

  @Test
  void showsReleaseProgressOnlyWhileWorking(@Autowired MockMvc mvc,
      @Autowired BoardBaseService boards, @Autowired BoardTicketManager all) throws Exception {
    registerBoard("delivery-progress", "Delivery", true);
    final TicketGitRepoStorage store = all.forBoard(boards.find("delivery-progress").orElseThrow());
    final EngineChoice engine = new EngineChoice("codex", null, null);
    final String commit = "a".repeat(40);
    final TicketDbo release = store.tickets().createTicket(TicketDraft.release(
        new ReleaseCandidate(commit, "testing", "main", "v1"), store.tickets().newDraftId(),
        Instant.now(), engine, engine));
    final TicketId id = release.id();
    store.releases().start(id, release.version(), new MergeRefs("testing", commit, "main",
        "b".repeat(40), Optional.of("v1")), ignored -> false);
    final String path = "/r/delivery-progress/";
    final MockHttpSession session = new MockHttpSession();
    final TicketStatus.Running.Substates steps = TicketStatus.RUNNING.substate();
    for (final TicketStatus.Running.Step step : List.of(steps.PREPARING_RELEASE,
        steps.PREPARATION_FAILED, steps.AWAITING_ACCEPTANCE, steps.RELEASING, steps.ARCHIVING)) {
      store.tickets().saveTicket(store.tickets().find(id).orElseThrow().toBuilder()
          .ticketSubState(Optional.of(step)).ready(false).build());
      when(workers.activeTickets("delivery-progress")).thenReturn(Set.of());
      final MvcResult idle = mvc.perform(get(path).session(session)).andExpect(status().isOk())
          .andExpect(content().string(not(containsString(RELEASE_PROGRESS)))).andReturn();
      when(workers.activeTickets("delivery-progress")).thenReturn(Set.of(id));
      final String html = mvc.perform(get(path).session(session).header("X-Canai-Board-Revision",
              idle.getModelAndView().getModel().get("boardRevision")))
          .andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
      if (step == steps.PREPARATION_FAILED || step == steps.AWAITING_ACCEPTANCE) {
        assertThat(html).contains("Open release candidate").doesNotContain(RELEASE_PROGRESS);
      } else {
        assertThat(html).containsSubsequence("id=\"release-phase\" role=\"status\"",
            RELEASE_PROGRESS + "></progress>", "Refresh status");
      }
    }
  }

  @Test
  void capturesTheLatestTestingCommitAndAllowsWorkAfterRestart(@Autowired MockMvc mvc,
      @Autowired BoardBaseService boards, @Autowired BoardTicketManager all,
      @Autowired BoardSettingsManager settings) throws Exception {
    registerBoard("snapshot", "Snapshot", true);
    final BoardBaseDbo board = boards.find("snapshot").orElseThrow();
    settings.saveBoardSettings(board, BoardSettingsDbo.builder().testingBranch(Optional.of("test"))
        .build());
    final String head = "ab".repeat(20);
    when(git.remoteBranchHead(board.gitPath(), Optional.empty(), "test"))
        .thenReturn(Optional.of(head));
    final String captured = "cd".repeat(20);
    when(merges.fetch(any(), any(), eq("test"))).thenReturn(captured);
    when(merges.fetch(any(), any(), eq("main"))).thenReturn(head);
    final String path = "/r/snapshot/tickets/release-candidate";
    final MvcResult page = mvc.perform(get(path + "/new")).andReturn();
    final MvcResult started = mvc.perform(releaseSubmit(page, path).param("commitId", head)
        .param("targetBranch", "main").param("tagName", "v1").param("start", "true"))
        .andExpect(redirectedUrl("/r/snapshot/")).andReturn();
    final TicketId id = new TicketId((String) started.getFlashMap().get("registeredTicketId"));
    final TicketGitRepoStorage store = all.forBoard(board);
    final TicketGitRepoStorage reopened = new TicketGitRepoStorage(boards.boardCheckoutDirectory(board),
        date -> store.tickets().newDraftId(), Clock.systemUTC(),
        () -> settings.loadTicketDefaults(board));
    assertThat(reopened.releases().active().orElseThrow().id()).isEqualTo(id);
    assertThat(reopened.tickets().find(id).orElseThrow().releaseCandidate()
        .orElseThrow().commitId()).isEqualTo(captured);
    final String boardHtml = mvc.perform(get("/r/snapshot/")).andExpect(status().isOk())
        .andExpect(content().string(containsString("Waiting for candidate preparation")))
        .andExpect(content().string(containsString("Create Ticket")))
        .andExpect(content().string(containsString("Running: 0 · Queued: 0")))
        .andReturn().getResponse().getContentAsString();
    final String releaseLink = "href=\"/r/snapshot/tickets/" + id + "\"";
    mvc.perform(get("/r/snapshot/tickets/" + id)).andExpect(status().isOk())
        .andExpect(content().string(containsString("id=\"investigate-" + id + "\"")));
    assertThat(boardHtml).containsOnlyOnce(releaseLink)
        .contains("id=\"copy-id-" + id + "\"", "id=\"copy-ticket-" + id + "\"")
        .doesNotContain("href=\"/r/snapshot/tickets/release-candidate/new\"")
        .containsPattern("<section class=\"active-release\"[^>]*>\\s*<div>\\s*"
            + "<details class=\"ticket-menu\"[^>]*>[\\s\\S]*?</details>\\s*<h2><a "
            + Pattern.quote(releaseLink));
    when(workers.activeTickets("snapshot")).thenReturn(Set.of(id));
    mvc.perform(get("/r/snapshot/"))
        .andExpect(content().string(containsString("Preparing candidate branch")))
        .andExpect(content().string(containsString("Running: 0 · Queued: 0")));
    mvc.perform(submit(page, "snapshot").param("title", "Late").param("priority", "MEDIUM"))
        .andExpect(redirectedUrl("/r/snapshot/"));
    final MvcResult other = mvc.perform(get(path + "/new")).andReturn();
    mvc.perform(releaseSubmit(other, path).param("commitId", head)
        .param("targetBranch", "main").param("tagName", "v2").param("start", "true"))
        .andExpect(status().isConflict());
    final String actions = "/r/snapshot/tickets/" + id + "/release-candidate/";
    store.tickets().saveTicket(store.tickets().find(id).orElseThrow().toBuilder()
        .ticketSubState(Optional.of(TicketStatus.RUNNING.substate().AWAITING_ACCEPTANCE))
        .ready(false).build());
    mvc.perform(get("/r/snapshot/")).andExpect(status().isOk())
        .andExpect(content().string(containsString("Open release candidate")));
    mvc.perform(withToken(post(actions + "accept"), page).param("version", "3")
        .param("commit", head)).andExpect(redirectedUrl("/r/snapshot/"));
    assertThat(store.metadata(id).version()).isEqualTo(3);
    mvc.perform(withToken(post("/r/snapshot/tickets/" + id + "/candidate"), page)
        .param("version", "3").param("sequence", "0").param("commit", captured)
        .param("command", "REJECT").param("comment", "Review first"))
        .andExpect(status().is3xxRedirection());
    assertThat(store.metadata(id).ticketSubState())
        .contains(TicketStatus.RUNNING.substate().RELEASING);
    mvc.perform(submit(page, "snapshot").param("title", "Allowed").param("priority", "MEDIUM"))
        .andExpect(redirectedUrl("/r/snapshot/"));
  }

  @Test
  void allowsTheTesterToSupplyAMissingGoalOnce(@Autowired MockMvc mvc,
      @Autowired BoardBaseService boards, @Autowired BoardTicketManager all) throws Exception {
    registerBoard("no-goals", "No goals", true);
    final BoardBaseDbo board = boards.find("no-goals").orElseThrow();
    final TicketGitRepoStorage store = all.forBoard(board);
    final EngineChoice engine = new EngineChoice("codex", null, null);
    final TicketDbo ticket = store.tickets().createTicket(new TicketDraft("Test this", "",
        TicketPriority.MEDIUM, true, engine, engine));
    store.tickets().saveTicket(ticket.toBuilder().status(TicketStatus.TEST).build());
    final String path = "/r/no-goals/tickets/" + ticket.id();
    final MvcResult page = mvc.perform(get(path)).andExpect(status().isOk())
        .andExpect(content().string(containsString("/goals/first"))).andReturn();
    for (final String text : List.of("Order arrives", "Stale submit")) {
      mvc.perform(withToken(post(path + "/goals/first"), page).param("responseVersion", "1")
          .param("goal", text)).andExpect(status().is3xxRedirection());
    }
    assertThat(store.goals().list(ticket.id(), false)).extracting(TicketTestableGoalDbo::text)
        .containsExactly("Order arrives");
    mvc.perform(get(path)).andExpect(content().string(containsString("/verdict")))
        .andExpect(content().string(not(containsString("/goals/first"))));
  }

  @Test
  void pollsAndOpensHistoryUnderTheSynchronizationLocks(@Autowired MockMvc mvc,
      @Autowired BoardBaseService boards, @Autowired BoardTicketManager tickets,
      @Autowired BoardMemoryManager knowledge) throws Exception {
    registerBoard("locked", "Locked", true);
    final BoardBaseDbo board = boards.find("locked").orElseThrow();
    final TicketGitRepoStorage store = tickets.forBoard(board);
    final TicketDbo ticket = manualTicket(store, "Available while synchronizing");
    final String path = "/r/locked/";
    final MockHttpSession session = new MockHttpSession();
    final MvcResult initial = mvc.perform(get(path).session(session))
        .andExpect(status().isOk()).andReturn();
    final Object revision = initial.getModelAndView().getModel().get("boardRevision");
    try (final ExecutorService pool = Executors.newVirtualThreadPerTaskExecutor()) {
      synchronized (store.dependencies()) {
        synchronized (knowledge.suggestionsForBoard(board)) {
          synchronized (knowledge.forBoard(board)) {
            assertThat(store.checkpoint(() -> {
              final Future<?> request = pool.submit(() -> {
                mvc.perform(get(path).session(session).header("X-Canai-Board-Revision", revision))
                    .andExpect(status().isNoContent());
                mvc.perform(get(path + "tickets/" + ticket.id())).andExpect(status().isOk())
                    .andExpect(content().string(containsString("Available while synchronizing")));
                return null;
              });
              try {
                request.get(4, TimeUnit.SECONDS);
              } catch (final Exception e) {
                throw new AssertionError(e);
              }
              return true;
            })).isTrue();
          }
        }
      }
    }
  }

  @Test
  void exposesBoardFilterFieldsAndRefreshesEditedCards(@Autowired MockMvc mvc,
      @Autowired BoardBaseService boards, @Autowired BoardTicketManager all,
      @Autowired InvestigationManager investigations) throws Exception {
    registerBoard("filter", "Filter", true);
    final BoardBaseDbo board = boards.find("filter").orElseThrow();
    final TicketGitRepoStorage store = all.forBoard(board);
    investigations.create(board, "Receipt formats");
    investigations.create(board, "Payment methods");
    final EngineChoice engine = new EngineChoice("codex", null, null);
    final TicketDraft draft = new TicketDraft("Export receipts", "Use \"PDF\" & <print>\nPreview",
        TicketPriority.MEDIUM, false, engine, engine);
    final TicketDbo manual = manualTicket(store, "Test refunds");
    final TicketDbo ticket = store.register(draft, List.of("Billing"), List.of(), List.of(),
        "Demo", List.of(), Optional.empty(), List.of(manual.id()));
    final MockHttpSession session = new MockHttpSession();
    final MvcResult initial = mvc.perform(get("/r/filter/").session(session))
        .andExpect(status().isOk()).andReturn();
    assertThat(initial.getResponse().getContentAsString())
        .containsSubsequence(">Problems</a>", ">Filter</label>", "id=\"ticket-filter\"",
            "id=\"running-tickets\"", "Investigations (2)", "<strong>Receipt formats</strong>",
            "data-board-card=\"" + ticket.id() + "\"",
            "data-filter-description=\"Use &quot;PDF&quot; &amp; &lt;print&gt;", "Preview\"",
            "data-filter-dependencies=\"" + manual.id() + "\"",
            "id=\"copy-id-" + ticket.id() + "\"", ">Copy ticket ID</button>",
            "id=\"copy-ticket-" + ticket.id() + "\"", ">Copy ticket</button>",
            ">Investigate this ticket</button>", "<li>Billing</li>",
            "data-board-card=\"" + manual.id() + "\"", "data-filter-title=\"Test refunds\"",
            "id=\"copy-id-" + manual.id() + "\"", "id=\"copy-ticket-" + manual.id() + "\"");

    store.tickets().saveTicket(ticket.toBuilder().text("New format").build());
    final Object revision = initial.getModelAndView().getModel().get("boardRevision");
    mvc.perform(get("/r/filter/").session(session).header("X-Canai-Board-Revision", revision))
        .andExpect(status().isOk())
        .andExpect(content().string(containsString("data-filter-description=\"New format\"")))
        .andExpect(content().string(containsString("data-reuse-card=\"" + manual.id() + "\"")));
  }

  @Test
  void movesAnOlderTicketFirstOnCommentOnlyPoll(@Autowired MockMvc mvc,
      @Autowired BoardBaseService boards, @Autowired BoardTicketManager all) throws Exception {
    registerBoard("recent", "Recent activity", true);
    final BoardBaseDbo board = boards.find("recent").orElseThrow();
    final TicketGitRepoStorage store = all.forBoard(board);
    final TicketDbo first = manualTicket(at(store, 0), "Older ticket");
    final TicketGitRepoStorage later = new TicketGitRepoStorage(store.checkout(),
        date -> new TicketId("CA-261220-DEF567"),
        Clock.fixed(first.created().toInstant().plusSeconds(10), ZoneOffset.UTC),
        store::ticketDefaults);
    final TicketDbo second = manualTicket(later, "Newer ticket");
    all.refresh(board);
    final MockHttpSession session = new MockHttpSession();
    final String path = "/r/recent/";
    final MvcResult initial = mvc.perform(get(path).session(session))
        .andExpect(status().isOk()).andReturn();
    assertThat(initial.getResponse().getContentAsString())
        .containsSubsequence("Newer ticket", "Older ticket");
    at(store, 20).comments().add(first.id(), "Tester", "Follow up");
    all.refresh(board);
    final Object revision = initial.getModelAndView().getModel().get("boardRevision");
    final MvcResult poll = mvc.perform(get(path).session(session)
        .header("X-Canai-Board-Revision", revision)).andExpect(status().isOk()).andReturn();
    assertThat(poll.getResponse().getContentAsString())
        .containsSubsequence("Older ticket", "data-reuse-card=\"" + second.id() + "\"");
    assertThat(store.metadata(first.id()).version()).isEqualTo(first.version());
  }

  @Test
  void ticketColorOverridesLiveCategoryDefaultsUntilCleared(@Autowired MockMvc mvc,
      @Autowired BoardBaseService boards, @Autowired BoardMemoryManager knowledge,
      @Autowired BoardTicketManager all) throws Exception {
    registerBoard("colors", "Colors", true);
    final BoardBaseDbo board = boards.find("colors").orElseThrow();
    final MemoryService catalog = knowledge.forBoard(board);
    catalog.createCategory("Design");
    catalog.saveCategoryColor("Design", Optional.of(CardColor.BLUE), Optional.empty());
    final String path = "/r/colors/";
    final MvcResult form = mvc.perform(get(path + "tickets/new")).andReturn();
    mvc.perform(submit(form, "colors").param("title", "Map").param("priority", "HIGH")
        .param("color", "invalid")).andExpect(status().isBadRequest());
    final MvcResult saved = mvc.perform(submit(form, "colors").param("title", "Map filters")
        .param("priority", "HIGH").param("color", "PURPLE").param("categoryIds", "Design"))
        .andExpect(redirectedUrl(path)).andReturn();
    final TicketId id = new TicketId((String) saved.getFlashMap().get("registeredTicketId"));
    final String detail = path + "tickets/" + id.value();
    final TicketGitRepoStorage store = all.forBoard(board);
    assertThat(store.metadata(id).color()).contains(CardColor.PURPLE);
    mvc.perform(get(path))
        .andExpect(content().string(containsString("data-card-color=\"PURPLE\"")));
    final MvcResult editor = mvc.perform(get(detail)).andExpect(status().isOk()).andReturn();
    mvc.perform(edit(post(detail + "/edit"), editor, store.metadata(id).version())
        .param("color", "").param("categoryIds", "Design")).andExpect(redirectedUrl(detail));
    assertThat(store.metadata(id).color()).isEmpty();
    final MockHttpSession session = new MockHttpSession();
    final MvcResult initial = mvc.perform(get(path).session(session))
        .andExpect(content().string(containsString("data-card-color=\"BLUE\""))).andReturn();
    catalog.saveCategoryColor("Design", Optional.of(CardColor.TEAL), Optional.of(CardColor.BLUE));
    final Object base = initial.getModelAndView().getModel().get("boardRevision");
    mvc.perform(get(path).session(session).header("X-Canai-Board-Revision", base))
        .andExpect(status().isOk())
        .andExpect(content().string(containsString("data-card-color=\"TEAL\"")));
    catalog.saveCategory("Design", "", CardColor.TEAL.rgb(), "", "#2a3b4c");
    mvc.perform(get(path)).andExpect(content().string(containsString("--card-color: #2a3b4c")));
    store.categories().remove(id, "Design");
    mvc.perform(get(path)).andExpect(content().string(not(containsString("data-card-color="))));
  }

  @Test
  void publishesOnlyToViewsThatIncludeTheChangedBoard(@Autowired LiveViews views,
      @Autowired BoardBaseService boards, @Autowired BoardTicketManager all) throws Exception {
    registerBoard("watched", "Watched", true);
    final LiveView navigation = views.subscribe("nav:all", "");
    registerBoard("unwatched", "Unwatched", true);
    final TicketGitRepoStorage store = all.forBoard(boards.find("watched").orElseThrow());
    final LiveView first = views.subscribe("board:watched", "");
    final LiveView second = views.subscribe("board:watched", "");
    final LiveView other = views.subscribe("review:unwatched", "");
    assertThat(navigation.boards()).contains("watched").doesNotContain("unwatched");
    assertThat(first.boards()).containsExactly("watched");
    assertThat(other.boards()).containsExactly("unwatched");
    final Subscription retired = all.changes().subscribe(first.boards());
    try (retired;
        final Subscription board = all.changes().subscribe(first.boards());
        final Subscription unrelated = all.changes().subscribe(other.boards());
        final Subscription tabs = all.changes().subscribe(navigation.boards())) {
      final TicketDbo ticket = manualTicket(store, "Original");
      assertThat(first.read().orElseThrow().toString()).contains("Original");
      board.beginRead();
      retired.close();
      retired.beginRead();
      final TicketDbo next = store.tickets().saveTicket(ticket.toBuilder().title("Middle").build());
      store.tickets().saveTicket(next.toBuilder().title("Latest").build());
      manualTicket(store, "Extra");
      assertThat(board.await(0)).isTrue();
      assertThat(board.await(0)).isFalse();
      assertThat(tabs.await(0)).isTrue();
      assertThat(tabs.await(0)).isFalse();
      assertThat(unrelated.await(0)).isFalse();
      assertThat(retired.await(0)).isFalse();
      manualTicket(all.forBoard(boards.find("unwatched").orElseThrow()), "Other board");
      assertThat(unrelated.await(0)).isTrue();
      assertThat(tabs.await(0)).isFalse();
      assertThat(navigation.read().orElseThrow().toString())
          .contains("watched=BoardCounts").doesNotContain("unwatched=BoardCounts");
      assertThat(first.read().orElseThrow().toString()).contains("Latest", "Extra")
          .doesNotContain("Middle");
      manualTicket(store, "Added");
      assertThat(first.read().orElseThrow().toString()).contains("Added", "data-reuse-card")
          .doesNotContain("Latest");
      assertThat(second.read().orElseThrow().toString()).contains("Latest", "Extra", "Added")
          .doesNotContain("data-reuse-card");
    }
  }

  @Test
  void bindsMultiplexedProgressToThePageSessionAndResamplesWithoutTicketWrites(
      @Autowired MockMvc mvc) throws Exception {
    registerBoard("sample", "Sample", true);
    final MockHttpSession session = new MockHttpSession();
    final String scope = mvc.perform(get("/restart/session").session(session)).andReturn()
        .getResponse().getHeader("X-Canai-Display");
    assertThat(scope).isNotBlank().isNotEqualTo(session.getId())
        .isNotEqualTo(FormToken.forSession(session));
    mvc.perform(get("/r/sample/").session(session))
        .andExpect(content().string(containsString("data-display-scope=\"" + scope + "\"")));
    final String endpoint = "/investigation-events";
    final String first = "1!progress:sample";
    final String second = "2!progress:sample";
    final MvcResult mismatch = mvc.perform(get(endpoint).session(new MockHttpSession())
        .param("scope", scope).param("live", "1").param("watch", first, "nav:all")).andReturn();
    assertThat(mismatch.getResponse().getContentAsString()).contains("event:unavailable",
        first, "nav:all").doesNotContain("event:init");
    final MvcResult stream = mvc.perform(get(endpoint).session(session).param("scope", scope)
        .param("live", "1").param("watch", first, second)).andReturn();
    try {
      await().untilAsserted(() -> assertThat(stream.getResponse().getContentAsString())
          .contains("\"key\":\"" + first + "\",\"revision\":1",
              "\"key\":\"" + second + "\",\"revision\":1"));
      when(progress.observe("sample")).thenReturn(Map.of("active",
          new TicketProgress.Estimate(PromptType.REPAIR, 64, null, 0)));
      await().untilAsserted(() -> assertThat(stream.getResponse().getContentAsString())
          .contains("\"key\":\"" + first + "\",\"revision\":2",
              "\"key\":\"" + second + "\",\"revision\":2", "\"percent\":64"));
    } finally {
      stream.getRequest().getAsyncContext().complete();
    }
  }

  @Test
  void passiveViewsStayPausedUntilADeliberateRead(@Autowired MockMvc mvc,
      @Autowired BoardActivity activity, @Autowired BoardBaseService boards,
      @Autowired BoardTicketManager all) throws Exception {
    registerBoard("idle", "Idle", true);
    registerBoard("awake", "Awake", true);
    final String path = "/r/idle/";
    final String paused = "X-Canai-Board-Paused";
    final TicketGitRepoStorage store = all.forBoard(boards.find("idle").orElseThrow());
    activity.pause("idle");
    mvc.perform(get(path).header("X-Canai-Board", "activity"))
        .andExpect(status().isNoContent()).andExpect(header().string(paused, "1"));
    mvc.perform(get(path).header("X-Canai-Board", "poll"))
        .andExpect(status().isNoContent()).andExpect(header().string(paused, "1"));
    mvc.perform(get(path).header("X-Canai-Board-Revision", "previous"))
        .andExpect(status().isNoContent()).andExpect(header().string(paused, "1"));
    mvc.perform(get(path).header("Sec-Fetch-Dest", "empty"))
        .andExpect(status().isNoContent()).andExpect(header().string(paused, "1"));
    mvc.perform(get("/r/idle/progress")).andExpect(status().isNoContent());
    mvc.perform(get("/r/awake/")).andExpect(status().isOk());
    mvc.perform(get("/board-counts")).andExpect(jsonPath("$.idle").doesNotExist());
    final MvcResult stream = mvc.perform(get("/investigation-events")
        .param("live", "1").param("watch", "1!board:idle", "2!nav:all")).andReturn();
    try {
      await().untilAsserted(() -> assertThat(stream.getResponse().getContentAsString())
          .contains("event:paused", "1!board:idle", "2!nav:all").doesNotContain("liveBoard"));
    } finally {
      stream.getRequest().getAsyncContext().complete();
    }
    assertThat(activity.paused("idle")).isTrue();
    final EngineChoice engine = new EngineChoice("codex", null, null);
    final TicketDbo ticket = store.tickets().createTicket(new TicketDraft("Written during pause", "",
        TicketPriority.MEDIUM, false, engine, engine));
    final Path log = store.checkout().resolve(CanaiDirectory.NAME).resolve("tickets")
        .resolve(ticket.id().value()).resolve("ticket.jsonl");
    final byte[] saved = Files.readAllBytes(log);
    Files.writeString(log, "broken");
    mvc.perform(get(path)).andExpect(status().isOk())
        .andExpect(content().string(containsString("Loading board")))
        .andExpect(content().string(containsString("data-resume=\"true\"")))
        .andExpect(content().string(not(containsString("Written during pause"))));
    mvc.perform(get(path).header("X-Canai-Board", "reconnect"))
        .andExpect(status().isServiceUnavailable());
    assertThat(activity.paused("idle")).isTrue();
    Files.write(log, saved);
    mvc.perform(get(path).header("X-Canai-Board", "reconnect").header("Sec-Fetch-Dest", "empty"))
        .andExpect(status().isOk()).andExpect(content().string(not(containsString("Refresh board"))))
        .andExpect(content().string(containsString("Written during pause")));
    assertThat(activity.paused("idle")).isFalse();
    activity.pause("idle");
    mvc.perform(get(path).header("Sec-Fetch-Mode", "navigate")
        .header("Cache-Control", "max-age=0")).andExpect(status().isOk())
        .andExpect(content().string(containsString("data-resume=\"true\"")))
        .andExpect(content().string(containsString("Written during pause")));
    mvc.perform(get(path).header("X-Canai-Board", "reconnect")).andExpect(status().isOk());
    assertThat(activity.paused("idle")).isFalse();
  }

  @Test
  void deliversPublicationDuringInitAfterThePinnedSnapshot(@Autowired MockMvc mvc,
      @Autowired BoardBaseService boards, @Autowired BoardTicketManager all) throws Exception {
    registerBoard("ordered", "Ordered", true);
    final TicketGitRepoStorage store = all.forBoard(boards.find("ordered").orElseThrow());
    final EngineChoice engine = new EngineChoice("codex", null, null);
    final TicketDbo original = store.tickets().createTicket(new TicketDraft("Before snapshot", "",
        TicketPriority.MEDIUM, false, engine, engine));
    // Progress is sampled after pinning the ticket cache and before rendering the first frame.
    when(progress.observe("ordered")).thenAnswer(call -> {
      store.tickets().saveTicket(original.toBuilder().title("After publication").build());
      return Map.of();
    }).thenReturn(Map.of());
    final MockHttpSession session = new MockHttpSession();
    final String token = FormToken.forSession(session);
    final MvcResult stream = mvc.perform(get("/investigation-events").session(session)
        .param("live", "1").param("watch", "board:ordered")).andReturn();
    try {
      await().untilAsserted(() -> assertThat(stream.getResponse().getContentAsString())
          .containsSubsequence("event:init", "\"revision\":1", "Before snapshot", "event:update",
              "\"revision\":2", "After publication")
          .doesNotContain(token, "ticket.jsonl", "jsessionid"));
    } finally {
      stream.getRequest().getAsyncContext().complete();
    }
  }

  @Test
  void countsQueuedWorkAndReviewOnlyTicketsOutsideTheCandidate(@Autowired LiveViews views,
      @Autowired BoardBaseService boards, @Autowired BoardTicketManager all) throws Exception {
    registerBoard("rc-counts", "Delivery", true);
    final TicketGitRepoStorage store = all.forBoard(boards.find("rc-counts").orElseThrow());
    final EngineChoice engine = new EngineChoice("codex", null, null);
    final String commit = "ab".repeat(20);
    final TicketDbo member = manualTicket(store, "Export rows");
    testedMerge(store, member, commit);
    testedMerge(store, manualTicket(store, "Export columns"), commit);
    final TicketDbo release = store.tickets().createTicket(TicketDraft.release(
        new ReleaseCandidate(commit, "test", "main", "v1"), store.tickets().newDraftId(),
        Instant.now(), engine, engine));
    final LiveView nav = views.subscribe("nav:all", "");
    assertThat(nav.read().orElseThrow().toString())
        .contains("rc-counts=BoardCounts[ready=0, unready=1, running=0, input=0, outside=2, "
            + "included=0, tickets=");
    store.releases().start(release.id(), release.version(), new MergeRefs("test", commit, "main",
        "b".repeat(40), Optional.of("v1")), commit::equals);
    assertThat(nav.read().orElseThrow().toString()).contains("outside=0, included=2");
    assertThat(store.tickets().find(member.id())).contains(member);
    final Set<TicketId> busy = new HashSet<>();
    for (int index = 0; index < 5; index++) {
      final TicketDbo ticket = store.tickets().createTicket(new TicketDraft("Work " + index, "",
          TicketPriority.MEDIUM, true, engine, engine));
      store.tickets().saveTicket(ticket.toBuilder().status(TicketStatus.RUNNING)
          .ticketSubState(Optional.of(TicketStatus.RUNNING.substate().DESIGNING)).build());
      if (index < 3) {
        busy.add(ticket.id());
      }
    }
    when(workers.activeTickets("rc-counts")).thenReturn(busy);
    implementationFailure(store, "BASE_MISSING");
    implementationFailure(store, "BASE_MISSING");
    for (int index = 0; index < 4; index++) {
      testedMerge(store, manualTicket(store, "Awaiting " + index), "c".repeat(40));
    }
    final TicketId id = manualTicket(store, "Review only").id();
    store.merges().create(id, () -> new TicketMergeDbo(id, TicketMergeDbo.testedKey(id, 1),
        commit, Optional.empty(), Optional.empty()).toBuilder().reviewOnly(true)
        .implementation(Optional.of(new ImplementationRevision(UUID.randomUUID(), commit)))
        .publicationIteration(Optional.of(1)).build());
    assertThat(store.reviewOnly(id, 1)).isTrue();
    assertThat(nav.read().orElseThrow().toString())
        .contains("running=5, input=2, outside=5, included=2");
    assertThat(views.subscribe("board:rc-counts", "").read().orElseThrow().toString())
        .contains("Running: 3 · Queued: 2", "Needs input (2)", "Ready for RC (7)");
  }

  @Test
  void boardTabsKeepRegistrationsSeparateFromRoutineActivity(@Autowired MockMvc mvc,
      @Autowired LiveViews views, @Autowired BoardBaseService boards,
      @Autowired BoardTicketManager all, @Autowired InvestigationManager investigations)
      throws Exception {
    registerBoard("tabs", "Delivery", true);
    final BoardBaseDbo board = boards.find("tabs").orElseThrow();
    final TicketGitRepoStorage store = all.forBoard(board);
    final TicketDbo ticket = manualTicket(store, "Export rows");
    final String page = mvc.perform(get("/r/tabs/")).andExpect(status().isOk()).andReturn()
        .getResponse().getContentAsString();
    assertThat(page).containsSubsequence("role=\"tooltip\"", "data-latest-action",
        "data-count=\"ready\"",
        "data-count=\"unready\"", "data-count=\"running\"", "data-count=\"input\"",
        "data-count=\"outside\"", "data-count=\"included\"", "aria-describedby=\"counts-tabs\"",
        "class=\"board-change\"", "data-counts=\"tabs\"").doesNotContain("0/0 - 0/0");
    final String event = ticket.id() + "/1";
    mvc.perform(get("/board-counts"))
        .andExpect(jsonPath("$.tabs.tickets.key").value(boardEvents(page)))
        .andExpect(jsonPath("$.tabs.tickets.events['" + event + "']").value(
            "Ticket registered — " + ticket.id().shortId() + " Export rows"));
    final LiveView nav = views.subscribe("nav:all", "");
    assertThat(nav.read().orElseThrow().toString()).contains("outside=1");
    store.tickets().saveTicket(ticket.toBuilder().title("Export columns").build());
    assertThat(nav.read().orElseThrow().toString()).contains("tabs=BoardCounts", "outside=1",
        event, "Ticket registered", "Export columns");
    store.comments().add(ticket.id(), "Tester", "Do not show this message");
    assertThat(nav.read()).isEmpty();
    all.refresh(board);
    assertThat(nav.read()).isEmpty();
    investigations.create(board, "File formats");
    mvc.perform(get("/r/tabs/")).andExpect(status().isOk());
    assertThat(nav.read()).isEmpty();
    store.tickets().saveTicket(store.tickets().find(ticket.id()).orElseThrow().toBuilder()
        .status(TicketStatus.DONE).build());
    final TicketDbo replacement = manualTicket(store, "Replacement");
    assertThat(nav.read().orElseThrow().toString()).contains("outside=1",
        replacement.id() + "/1", "Ticket registered", "Replacement");
    mvc.perform(get("/board-counts")).andExpect(jsonPath("$.tabs.outside").value(1))
        .andExpect(jsonPath("$.tabs.tickets.events['" + replacement.id() + "/1']").exists())
        .andExpect(content().string(not(containsString("File formats"))));
    final TicketDbo brief = manualTicket(store, "Short lived");
    store.tickets().saveTicket(brief.toBuilder().status(TicketStatus.DONE).build());
    assertThat(nav.read().orElseThrow().toString()).contains("outside=1",
        brief.id() + "/1", "Ticket registered", "Short lived");
    final String viewed = mvc.perform(get("/r/tabs/")).andReturn().getResponse()
        .getContentAsString();
    mvc.perform(get("/board-counts"))
        .andExpect(jsonPath("$.tabs.tickets.key").value(boardEvents(viewed)))
        .andExpect(jsonPath("$.tabs.tickets.events['" + brief.id() + "/1']").exists());
  }

  private static String boardEvents(String page) {
    final Matcher key = Pattern.compile("data-board-events=\"([^\"]+)\"").matcher(page);
    assertThat(key.find()).isTrue();
    return key.group(1);
  }

  @Test
  void boardTabsDistinguishInputAndFailedAttemptsWithOneBlockedTicket(@Autowired MockMvc mvc,
      @Autowired LiveViews views, @Autowired BoardBaseService boards,
      @Autowired BoardTicketManager all) throws Exception {
    registerBoard("attempts", "Attempts", true);
    final BoardBaseDbo board = boards.find("attempts").orElseThrow();
    final TicketGitRepoStorage store = all.forBoard(board);
    final EngineChoice engine = new EngineChoice("offline", null, null);
    final TicketDbo ticket = store.tickets().saveTicket(store.tickets().createTicket(
        new TicketDraft("File export", "", TicketPriority.MEDIUM, false, engine, engine))
        .toBuilder().status(TicketStatus.RUNNING)
        .ticketSubState(Optional.of(TicketStatus.RUNNING.substate().IMPLEMENTING)).build());
    final TicketId id = ticket.id();
    final LiveView nav = views.subscribe("nav:all", "");
    for (int round = 0; round < 2; round++) {
      final TicketInputDbo question = store.input().request(id, store.metadata(id).version(),
          "Private question");
      final String key = id + "/" + store.displayNotices().get(id).sequence();
      assertThat(nav.read().orElseThrow().toString()).contains("input=1", key, "Needs input")
          .doesNotContain("Private question");
      final TicketInputDbo answer = store.input().answer(id, question.ticketVersion(),
          question.id(), "Answer");
      store.input().resume(id, answer.ticketVersion(), question.id());
    }
    for (int attempt = 0; attempt < 2; attempt++) {
      final TicketPromptRequestDbo request = store.prompts().create(id, PromptType.IMPLEMENTATION,
          engine, "Private prompt", Optional.empty());
      store.promptResponses().record(new TicketPromptResponseDbo(id, request.id(), false,
          "Private failure", request.timestamp(), Optional.empty(), Optional.empty(),
          Optional.empty()));
      final String key = id + "/" + store.displayNotices().get(id).sequence();
      store.comments().add(id, "Tester", "Private comment");
      assertThat(nav.read().orElseThrow().toString()).contains("input=1", "Ticket failed", key)
          .doesNotContain("Private");
      final String visible = views.subscribe("board:attempts", "").read().orElseThrow().toString();
      mvc.perform(get("/board-counts")).andExpect(jsonPath("$.attempts.input").value(1))
          .andExpect(jsonPath("$.attempts.tickets.key").value(boardEvents(visible)))
          .andExpect(jsonPath("$.attempts.tickets.events['" + key + "']").value(
              "Ticket failed — " + id.shortId() + " File export"));
      if (attempt == 0) {
        store.retryExecution(id, store.metadata(id).version(), request.id());
      }
      all.refresh(board);
      assertThat(nav.read()).isEmpty();
    }
  }

  @Test
  void streamsBoardChangesFromPinnedDisplayData(@Autowired LiveViews views,
      @Autowired BoardBaseService boards, @Autowired BoardTicketManager all) throws Exception {
    registerBoard("streams", "Streams", true);
    final BoardBaseDbo board = boards.find("streams").orElseThrow();
    final TicketGitRepoStorage store = all.forBoard(board);
    final LiveView live = views.subscribe("board:streams", "");
    final LiveView nav = views.subscribe("nav:all", "");
    final LiveView review = views.subscribe("review:streams", "");
    assertThat(live.read().orElseThrow().toString()).contains("data-stage=\"TODO\"");
    assertThat(nav.read().orElseThrow().toString()).contains("streams=BoardCounts[ready=0");
    assertThat(review.read().orElseThrow().toString()).contains("release-review");
    final EngineChoice engine = new EngineChoice("codex", null, null);
    for (int index = 0; index < 16; index++) {
      store.tickets().createTicket(new TicketDraft("Work " + index, "", TicketPriority.MEDIUM,
          index < 12, engine, engine));
    }
    assertThat(nav.read().orElseThrow().toString()).contains("streams=BoardCounts[ready=12, "
        + "unready=4");
    final TicketDbo first = manualTicket(store, "First test");
    final TicketDbo second = manualTicket(store, "Second test");
    assertThat(nav.read().orElseThrow().toString()).contains("outside=2");
    assertThat(live.read().orElseThrow().toString()).contains("First test", "Second test");
    assertThat(live.read()).isEmpty();
    final UUID goal = store.goals().list(first.id(), false).getFirst().id();
    store.testResponses().record(first.id(), goal, 1, "Tester", TestResult.PASSED, "");
    assertThat(nav.read()).isEmpty();
    assertThat(live.read().orElseThrow().toString()).contains("[1/2]", "data-reuse-card")
        .doesNotContain("Second test");
    assertThat(review.read()).isPresent();
    store.tickets().saveTicket(second.toBuilder().status(TicketStatus.DONE).build());
    assertThat(live.read().orElseThrow().toString()).doesNotContain(second.id().value());
    assertThat(nav.read().orElseThrow().toString()).contains("outside=1, included=0");
    assertThat(nav.read()).isEmpty();
    final Path directory = boardsDirectory.resolve("streams/board/.canai/tickets")
        .resolve(first.id().value());
    final Path removed = Files.move(directory, boardsDirectory.resolve("removed"));
    assertThat(live.read()).isEmpty();
    store.reconcileActive();
    assertThat(live.read().orElseThrow().toString()).doesNotContain(first.id().value());
    assertThat(nav.read().orElseThrow().toString()).contains("outside=0");
    Files.move(removed, directory);
    all.refresh(board);
    assertThat(live.read().orElseThrow().toString()).contains("First test");
    assertThat(nav.read().orElseThrow().toString()).contains("outside=1");
    assertThat(views.subscribe("board:streams", "").read().orElseThrow().toString())
        .contains("First test", "[1/2]").doesNotContain("Second test", "data-reuse-card");
  }

  @Test
  void pollsOnlyChangedCardsIncludingGoalResponsesAndRemovals(@Autowired MockMvc mvc,
      @Autowired BoardBaseService boards, @Autowired BoardTicketManager all) throws Exception {
    registerBoard("changes", "Changes", true);
    final TicketGitRepoStorage store = all.forBoard(boards.find("changes").orElseThrow());
    final TicketDbo first = manualTicket(store, "Changed title");
    final TicketDbo second = manualTicket(store, "Unchanged title");
    final String path = "/r/changes/";
    final String header = "X-Canai-Board-Revision";
    final MockHttpSession session = new MockHttpSession();
    final MvcResult initial = mvc.perform(get(path).session(session)).andExpect(status().isOk())
        .andExpect(content().string(containsString("data-board-revision="))).andReturn();
    final Object base = initial.getModelAndView().getModel().get("boardRevision");
    mvc.perform(get(path).session(session).header(header, base)).andExpect(status().isNoContent())
        .andExpect(content().string(""));
    final UUID goal = store.goals().list(first.id(), false).getFirst().id();
    store.testResponses().record(first.id(), goal, 1, "Tester", TestResult.PASSED, "");
    final MvcResult changed = mvc.perform(get(path).session(session).header(header, base))
        .andExpect(status().isOk())
        .andExpect(content().string(containsString("Changed title")))
        .andExpect(content().string(containsString("[1/2]")))
        .andExpect(content().string(containsString("data-reuse-card=\"" + second.id() + "\"")))
        .andExpect(content().string(not(containsString("Unchanged title")))).andReturn();
    final Object current = changed.getModelAndView().getModel().get("boardRevision");
    mvc.perform(get(path).session(session).header(header, current))
        .andExpect(status().isNoContent());
    mvc.perform(get(path).header(header, current)).andExpect(status().isOk())
        .andExpect(content().string(containsString("Unchanged title")))
        .andExpect(content().string(not(containsString("data-reuse-card="))));
    store.tickets().saveTicket(first.toBuilder().status(TicketStatus.DONE).build());
    mvc.perform(get(path).session(session).header(header, current)).andExpect(status().isOk())
        .andExpect(content().string(not(containsString(first.id().value()))))
        .andExpect(content().string(containsString("data-reuse-card=\"" + second.id() + "\"")));
  }

  @Test
  void pollsHookCoverageWithoutEditingTicketsOrRecheckingUnchangedHistory(@Autowired MockMvc mvc,
      @Autowired BoardBaseService boards, @Autowired BoardTicketManager all,
      @Autowired BoardSettingsManager settings, @Autowired ManualTestHookSuccesses successes,
      @Autowired ManualTestHookCoverage coverage, @Autowired BoardHookSettings hooks)
      throws Exception {
    registerBoard("exports", "Exports", true);
    final BoardBaseDbo board = boards.find("exports").orElseThrow();
    settings.saveBoardSettings(board, BoardSettingsDbo.builder()
        .testingBranch(Optional.of("test")).build());
    final Path source = boards.sourceCheckoutDirectory(board);
    final TicketGitRepoStorage store = all.forBoard(board);
    final String included = "a".repeat(40);
    final String excluded = "b".repeat(40);
    final String head = "c".repeat(40);
    final TicketDbo first = manualTicket(store, "Keep column headings in exported files");
    final TicketDbo other = manualTicket(store, "Remember the last export folder");
    final TicketDbo last = manualTicket(store, "Export filtered results as CSV");
    testedMerge(store, first, included);
    testedMerge(store, other, excluded);
    testedMerge(store, last, head);
    final Map<TicketId, UUID> revisions = store.activeRevisions();
    final String path = "/r/exports/";
    final String header = "X-Canai-Board-Revision";
    final MockHttpSession session = new MockHttpSession();
    final MvcResult initial = mvc.perform(get(path).session(session))
        .andExpect(content().string(not(containsString("Hook succeeded")))).andReturn();
    final Object base = initial.getModelAndView().getModel().get("boardRevision");
    when(merges.includes(source, head, included)).thenReturn(true);
    when(merges.includes(source, head, head)).thenReturn(true);
    successes.record(board, "test", head);
    coverage.verifyForDisplay(board, store);
    final MvcResult changed = mvc.perform(get(path).session(session).header(header, base))
        .andExpect(status().isOk())
        .andExpect(content().string(containsString("data-reuse-card=\"" + other.id() + "\"")))
        .andReturn();
    final String html = changed.getResponse().getContentAsString();
    assertThat(html).contains("aria-describedby=\"hook-tip-" + first.id() + "\"",
        "aria-describedby=\"hook-tip-" + last.id() + "\"", "The Begin manual test hook",
        "role=\"tooltip\"", "Select ticket " + first.id(),
        "aria-label=\"Hook succeeded\"").doesNotContainPattern(">\\s*Hook succeeded\\s*<");
    final Object current = changed.getModelAndView().getModel().get("boardRevision");
    coverage.verifyForDisplay(board, store);
    mvc.perform(get(path).session(session).header(header, current))
        .andExpect(status().isNoContent());
    verify(merges).includes(source, head, included);
    verify(merges).includes(source, head, excluded);
    verify(merges).includes(source, head, head);
    assertThat(store.activeRevisions()).isEqualTo(revisions);

    final DeploymentSettingsDbo plan =
        new DeploymentSettingsDbo(Mode.DAILY, 10, "02:02", 60, "publish");
    hooks.save(board, hooks.load(board).toBuilder().deployment(plan).build());
    coverage.verifyForDisplay(board, store);
    mvc.perform(get(path)).andExpect(content().string(not(containsString("hook-tip-"))));
    successes.deployed(board, new DeploymentSuccessDbo(new ManualTestHookSuccessDbo("test", head),
        "2026-12-01T02:12:00Z"));
    coverage.verifyForDisplay(board, store);
    final MvcResult deployed = mvc.perform(get(path).session(session).header(header, current))
        .andExpect(status().isOk()).andReturn();
    assertThat(deployed.getResponse().getContentAsString())
        .contains("aria-label=\"Deployed\"", "hook-tip-" + first.id(), "hook-tip-" + last.id())
        .doesNotContain("hook-tip-" + other.id(), "Hook succeeded");
    hooks.save(board, hooks.load(board).toBuilder().deployment(DeploymentSettingsDbo.OFF).build());
    coverage.verifyForDisplay(board, store);

    final TicketDbo running = store.tickets().saveTicket(first.toBuilder()
        .status(TicketStatus.RUNNING).build());
    final TicketDbo corrected = store.tickets().saveTicket(running.toBuilder()
        .status(TicketStatus.TEST).build());
    final String fix = "d".repeat(40);
    testedMerge(store, corrected, fix);
    mvc.perform(get(path).session(session).header(header, current))
        .andExpect(content().string(containsString("data-response-version=\"2\"")))
        .andExpect(content().string(not(containsString("Hook succeeded"))));
    coverage.verifyForDisplay(board, store);
    verify(merges).includes(source, head, fix);
    when(merges.includes(source, fix, fix)).thenReturn(true);
    successes.record(board, "test", fix);
    coverage.verifyForDisplay(board, store);
    mvc.perform(get(path)).andExpect(content().string(containsString("hook-tip-" + first.id())));
  }

  private static void testedMerge(TicketGitRepoStorage store, TicketDbo ticket, String commit) {
    final MergeRefs refs = new MergeRefs("feature", "1".repeat(40), "test", "2".repeat(40),
        Optional.empty());
    store.merges().create(ticket.id(), () -> new TicketMergeDbo(ticket.id(),
        TicketMergeDbo.testedKey(ticket.id(), ticket.responseVersion()), refs.source(),
        Optional.of(refs), Optional.of(commit)));
  }

  @Test
  void reviewsAiFailuresBeforeIndependentHumanTesting(@Autowired MockMvc mvc,
      @Autowired BoardBaseService boards, @Autowired BoardTicketManager all) throws Exception {
    registerBoard("regions", "Regions", true, GITHUB);
    final TicketGitRepoStorage store = all.forBoard(boards.find("regions").orElseThrow());
    final EngineChoice engine = new EngineChoice("codex", null, null);
    final TicketDbo draft = store.tickets().createTicket(new TicketDraft("Remember filters",
        "Keep filters across refreshes.", TicketPriority.MEDIUM, false, engine, engine)
        .toBuilder().aiTests(true).build());
    final TicketId id = draft.id();
    final UUID goal = store.goals().add(id, 0, "Tester", "Keep the selected region").id();
    final UUID other = store.goals().add(id, 1, "Tester", "Show the region list").id();
    final ImplementationRevision revision = new ImplementationRevision(UUID.randomUUID(),
        "a".repeat(40));
    final TicketMergeDbo checkpoint = new TicketMergeDbo(id, TicketMergeDbo.key(id),
        revision.source(), Optional.empty(), Optional.empty()).toBuilder()
        .implementation(Optional.of(revision)).build();
    final AiTestDbo failure = new AiTestDbo(id, UUID.randomUUID(), goal, "Keep the selected region",
        revision, draft.created(), AiTestDbo.Verdict.FAILED,
        "Refresh cleared the region. Reset the cache and retried. The filter still cleared.",
        Optional.empty());
    final AiTestDbo pass = failure.toBuilder().id(UUID.randomUUID()).goalId(other)
        .testedGoalText("Show the region list").verdict(AiTestDbo.Verdict.PASSED)
        .comment("Opened settings and found all available regions.").build();
    final TicketDbo paused = store.beginIntegration(draft.toBuilder().status(TicketStatus.RUNNING)
        .ticketSubState(Optional.of(TicketStatus.RUNNING.substate().MERGING)).build(),
        checkpoint, List.of(), List.of(pass, failure));
    final String detail = "/r/regions/tickets/" + id;
    final MvcResult page = mvc.perform(get(detail)).andExpect(status().isOk()).andReturn();
    final String html = page.getResponse().getContentAsString();
    mvc.perform(get("/r/regions/")).andExpect(status().isOk())
        .andExpect(content().string(containsString("Retry failed (0)")))
        .andExpect(content().string(containsString("AI tests failed")))
        .andExpect(content().string(not(containsString("data-card-retry="))));
    mvc.perform(get(detail + "/advice/" + revision.exchange())).andExpect(status().isOk());
    assertThat(html).containsSubsequence("AI tests failed", "Reset the cache", "Ask AI",
        "Revise and resend", "Merge despite failures", "Cancel ticket");
    assertThat(html).containsSubsequence("AI test history", GITHUB + "/commit/" + revision.source())
        .doesNotContain("name=\"result\"", "Merged into");
    mvc.perform(edit(post(detail + "/ai-tests/merge"), page, paused.version())
            .param("exchange", revision.exchange().toString()).param("source", revision.source())
            .param("confirmed", "true").param("comment", "Check on another browser"))
        .andExpect(redirectedUrl(detail));
    assertThat(store.aiTests().decisions(id).getFirst().comment())
        .isEqualTo("Check on another browser");
    final TicketDbo manual = store.tickets().saveTicket(store.tickets().find(id).orElseThrow()
        .toBuilder().status(TicketStatus.TEST).ticketSubState(Optional.empty()).ready(false).build());
    final MvcResult test = mvc.perform(get(detail)).andExpect(status().isOk()).andReturn();
    assertThat(test.getResponse().getContentAsString()).contains("Reset the cache", "Not tested",
        "Check on another browser", "name=\"result\"").doesNotContain("AI tests failed");
    final MvcResult cards = mvc.perform(get("/r/regions/")).andExpect(status().isOk()).andReturn();
    assertThat(cards.getResponse().getContentAsString()).contains("AI 1/2", "Human [0/2]",
        "data-ai-failed=\"1\"");
    store.testResponses().record(id, goal, manual.responseVersion(), "Tester", TestResult.PASSED,
        "Passed in another browser");
    assertThat(store.aiTests().current(manual.metadata())).containsExactly(failure, pass);
    store.goals().edit(id, other, 1, "Show the new region list");
    assertThat(store.aiTests().current(manual.metadata())).containsExactly(failure);
    mvc.perform(get("/r/regions/")).andExpect(content().string(containsString("AI 0/2")));
    store.goals().delete(id, other);
    assertThat(store.goals().find(id, other).orElseThrow().archived()).isTrue();
  }

  @Test
  void showsTheCurrentReadyForRcArrivalAfterReworkAndComments(@Autowired MockMvc mvc,
      @Autowired BoardBaseService boards, @Autowired BoardTicketManager all) throws Exception {
    registerBoard("arrival", "Release", true);
    final BoardBaseDbo board = boards.find("arrival").orElseThrow();
    final TicketGitRepoStorage store = all.forBoard(board);
    final TicketDbo first = manualTicket(at(store, 0), "Export rows");
    final TicketDbo rework = at(store, 60).tickets().saveTicket(first.toBuilder()
        .status(TicketStatus.RUNNING).build());
    all.refresh(board);
    mvc.perform(get("/r/arrival/")).andExpect(status().isOk())
        .andExpect(content().string(not(containsString("manual-arrival"))));

    at(store, 185).tickets().saveTicket(rework.toBuilder().status(TicketStatus.TEST).build());
    at(store, 300).comments().add(first.id(), "Tester", "Reviewed the new export");
    all.refresh(board);
    final String html = mvc.perform(get("/r/arrival/")).andExpect(status().isOk())
        .andReturn().getResponse().getContentAsString();
    assertThat(html).containsSubsequence("data-response-version=\"2\"", "ticket-card-footer",
        "<time class=\"manual-arrival\"", "datetime=\"2026-12-20T12:03:05Z\"",
        "Since 2026-12-20 12:03 UTC</time>", "manual-selection", "</footer>")
        .containsOnlyOnce("manual-arrival");
  }

  @Test
  void manualCardsCountOnlyCurrentPassesWithoutReadyForm(@Autowired MockMvc mvc,
      @Autowired BoardBaseService boards, @Autowired BoardTicketManager all) throws Exception {
    registerBoard("results", "Results", true);
    final TicketGitRepoStorage store = all.forBoard(boards.find("results").orElseThrow());
    final EngineChoice engine = new EngineChoice("codex", null, null);
    final TicketDbo draft = store.tickets().createTicket(new TicketDraft("Review changes", "",
        TicketPriority.MEDIUM, false, engine, engine));
    final TicketId id = draft.id();
    final TicketDbo test = store.tickets().saveTicket(draft.toBuilder()
        .status(TicketStatus.TEST).build());
    final String path = "/r/results/";
    final String html = mvc.perform(get(path)).andExpect(status().isOk())
        .andReturn().getResponse().getContentAsString();
    assertThat(html).contains("data-ticket-id=\"" + id + "\"", "data-response-version=\"1\"");
    assertThat(html).containsSubsequence(id + " · Review changes</a>", "manual-cost",
        "No token usage with known rates.", "—",
        "ticket-priority", "[0/0]", "type=\"checkbox\"", "Select ticket " + id)
        .doesNotContain("<code>" + id + "</code>", "actions/ready", "Ready for history");
    final UUID first = store.goals().add(id, 0, "Tester", "First").id();
    final UUID last = store.goals().add(id, 1, "Tester", "Last").id();
    store.testResponses().record(id, first, 1, "Tester", TestResult.PASSED, "");
    store.testResponses().record(id, last, 1, "Tester", TestResult.PASSED, "");
    mvc.perform(get(path)).andExpect(content().string(containsString("[2/2]")));
    store.goals().edit(id, first, 0, "Revised");
    mvc.perform(get(path)).andExpect(content().string(containsString("[1/2]")));
    store.goals().delete(id, first);
    mvc.perform(get(path)).andExpect(content().string(containsString("[1/1]")));
    final TicketDbo returned = store.tickets().saveTicket(test.toBuilder()
        .status(TicketStatus.RUNNING).build());
    mvc.perform(get(path)).andExpect(content().string(not(containsString("manual-selection"))));
    store.tickets().saveTicket(returned.toBuilder().status(TicketStatus.TEST).build());
    mvc.perform(get(path)).andExpect(content().string(containsString("[0/1]")))
        .andExpect(content().string(containsString("data-response-version=\"2\"")));
  }

  @Test
  void reportsOnlySelectedManualTestsAndRoundsOnce(@Autowired MockMvc mvc,
      @Autowired BoardBaseService boards, @Autowired BoardTicketManager all) throws Exception {
    registerBoard("statistics", "Workshop", true);
    final BoardBaseDbo board = boards.find("statistics").orElseThrow();
    final TicketGitRepoStorage store = all.forBoard(board);
    final TicketId first = pricedTest(store, -2, 1, "Remember export folder");
    final TicketId second = pricedTest(store, -2, 2, "Keep headings in CSV files");
    final TicketId third = pricedTest(store, -3, 3, "Preview before printing");
    final TicketId fourth = pricedTest(store, -1, 4, "Export filtered results");
    pricedTest(store, 0, 5, "Excluded ticket");
    all.refresh(board);
    store.categories().add(first, "Exports", "Tester");
    store.categories().add(second, "Exports", "Tester");
    store.categories().add(second, "exports", "Tester");
    store.categories().add(second, "Formatting", "Tester");
    store.categories().add(fourth, "Exports", "Tester");
    final String path = "/r/statistics/";
    final String action = path + "tickets/statistics";
    final MvcResult page = mvc.perform(get(path)).andExpect(status().isOk()).andReturn();
    assertThat(page.getResponse().getContentAsString()).containsSubsequence("manual-test-menu",
        "formaction=\"" + action + "\"", "Statistics</button>");
    final MvcResult statistics = mvc.perform(withToken(post(action), page).param("selected",
        first + ":1", third + ":1", fourth + ":1", second + ":1", first + ":1"))
        .andExpect(status().isOk()).andReturn();
    final String html = statistics.getResponse().getContentAsString();
    assertThat(html).containsSubsequence("data-download", "action=\"" + action + "\"",
        "name=\"ticketToken\"", first + ":1", third + ":1", fourth + ":1", second + ":1",
        "Export HTML report")
        .containsOnlyOnce(first + ":1");
    assertThat(html).containsSubsequence("Selected tickets", ">4<", "$10.02", "10,016,000",
        "Active", "10m 0s", "Most expensive", "Export filtered results", "$4.00",
        "Preview before printing", "$3.00", "Keep headings in CSV files", "$2.00",
        "Cheapest", "Remember export folder", "$1.00", "Keep headings in CSV files",
        "Preview before printing", "Tickets by category", "Exports", ">3<", "Formatting", ">1<",
        "Uncategorized", ">1<", "Usage by ticket", path + "tickets/" + first + "#ticket-statistics",
        "1m 0s", "1,000,000", "3,000", "1,000", "1,004,000", "$1.00", "Total", "$10.02")
        .doesNotContain("Excluded ticket", "Private prompt", ">exports<", "App uptime");
    assertThat(html.substring(html.indexOf("Most expensive"), html.indexOf("Cheapest")))
        .doesNotContain("Remember export folder");
    assertThat(html.substring(html.indexOf("Cheapest"), html.indexOf("Tickets by category")))
        .doesNotContain("Export filtered results");
    final String report = mvc.perform(withToken(post(action), statistics).param("download", "true")
            .param("selected", first + ":1", third + ":1", fourth + ":1", second + ":1"))
        .andExpect(status().isOk())
        .andExpect(header().string("Content-Disposition",
            "attachment; filename=\"manual-test-statistics.html\""))
        .andExpect(content().contentTypeCompatibleWith("text/html"))
        .andReturn().getResponse().getContentAsString();
    assertThat(report).containsSubsequence("Workshop", "Generated", "Ready for RC statistics",
        "From", "datetime=\"2026-12-17\"", "to", "datetime=\"2026-12-19\"", "UTC",
        "Selected tickets", ">4<", "$10.02",
        "10,016,000", "10m 0s", "Most expensive", "href=\"#" + fourth + "\"", "Cheapest",
        "Tickets by category", "Exports", ">3<", "Uncategorized", "10,000,000",
        "Usage by ticket", "<details", "id=\"" + first + "\"", "Remember export folder",
        "1,004,000", "Uncached input", "1,000,000", "<details", "Run 1", "Implementation",
        "Test commands", "15s", "id=\"" + fourth + "\"")
        .doesNotContain("Excluded ticket", "Private prompt", "Reply", "<script", "<link",
            "<form", "App uptime", "ticketToken", path, (String) page.getModelAndView().getModel()
                .get("ticketToken"));
    assertThat(store.metadata(first).status()).isEqualTo(TicketStatus.TEST);
  }

  private static TicketId pricedTest(TicketGitRepoStorage store, int dayOffset, int minutes,
      String title) throws IOException {
    final TicketId id = new TicketId("CA-261220-ABC23" + (minutes + 1));
    final EngineChoice engine = new EngineChoice("codex", null, null);
    final int startSeconds = dayOffset * 86400;
    final TicketGitRepoStorage start = at(store, startSeconds);
    final TicketDbo ready = start.tickets().createTicket(new TicketDraft(title, "",
        TicketPriority.MEDIUM, true, engine, engine, "", Optional.of(id)));
    final TicketPromptRequestDbo request = start.prompts().create(id, PromptType.IMPLEMENTATION,
        engine, "Private prompt", Optional.empty());
    final TokenUsage usage = new TokenUsage(minutes * 1_000_000L + 3000, OptionalLong.of(3000),
        1000);
    final TokenCost rates = TokenCost.perMillion(BigDecimal.ONE, BigDecimal.ONE, BigDecimal.ONE);
    start.promptResponses().record(new TicketPromptResponseDbo(id, request.id(), true, "Reply",
        request.timestamp().plusMinutes(minutes), Optional.empty(), Optional.of(usage),
        Optional.empty(), Optional.of(new RunTiming(minutes * 60000L, 15000, 0,
            OptionalLong.empty(), OptionalLong.empty())),
        Optional.of(new PromptPricing(rates, usage))));
    at(store, startSeconds + minutes * 60).tickets().saveTicket(ready.toBuilder().ready(false)
        .status(TicketStatus.TEST).build());
    return id;
  }

  @Test
  void handlesIncompleteUsageAndStaleStatisticsSelections(@Autowired MockMvc mvc,
      @Autowired BoardBaseService boards, @Autowired BoardTicketManager all) throws Exception {
    registerBoard("partial", "Partial", true);
    final BoardBaseDbo board = boards.find("partial").orElseThrow();
    final TicketGitRepoStorage store = all.forBoard(board);
    final TicketId partial = pricedTest(store, 0, 1, "Partial estimate");
    all.refresh(board);
    store.prompts().create(partial, PromptType.DESIGN, new EngineChoice("codex", null, null),
        "No response", Optional.empty());
    final TicketDbo missing = manualTicket(store, "No usage <script>test</script>");
    final String path = "/r/partial/";
    final String action = path + "tickets/statistics";
    final MvcResult page = mvc.perform(get(path)).andExpect(status().isOk()).andReturn();
    mvc.perform(post(action).param("selected", partial + ":1")).andExpect(status().isForbidden());
    mvc.perform(post(action).param("selected", partial + ":1").param("download", "true"))
        .andExpect(status().isForbidden());
    mvc.perform(withToken(post(action), page)).andExpect(redirectedUrl(path));
    mvc.perform(withToken(post(action), page).param("selected", "bad:1"))
        .andExpect(status().isBadRequest());
    mvc.perform(withToken(post(action), page)
            .param("selected", partial + ":1", missing.id() + ":1"))
        .andExpect(status().isOk()).andExpect(content().string(containsString("$1.00 partial")))
        .andExpect(content().string(containsString("1,004,000 partial")))
        .andExpect(content().string(containsString("No fully priced tickets")))
        .andExpect(content().string(containsString("Unavailable")));
    assertThat(ManualTestResults.read(store, missing.metadata()).passed()).isZero();
    final String report = mvc.perform(withToken(post(action), page).param("download", "true")
            .param("selected", partial + ":1", missing.id() + ":1"))
        .andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
    assertThat(report).contains("$1.00 partial", "1,004,000 partial", "No fully priced tickets",
        "Run 2", "No response", "Timing unavailable", "No runs recorded", "Unavailable",
        "No usage &lt;script&gt;test&lt;/script&gt;").doesNotContain("<script>");
    mvc.perform(withToken(post(action), page).param("download", "true")
            .param("selected", partial + ":1", missing.id() + ":2"))
        .andExpect(redirectedUrl(path)).andExpect(header().doesNotExist("Content-Disposition"));
    mvc.perform(withToken(post(action), page)
            .param("selected", partial + ":1", missing.id() + ":2"))
        .andExpect(redirectedUrl(path));
    store.tickets().saveTicket(missing.toBuilder().status(TicketStatus.RUNNING).build());
    mvc.perform(withToken(post(action), page).param("selected", missing.id() + ":1"))
        .andExpect(redirectedUrl(path));
  }

  @Test
  void aiOnlyTestingRechecksStaleIndividualAndBulkSubmissions(@Autowired MockMvc mvc,
      @Autowired BoardBaseService boards, @Autowired BoardTicketManager all,
      @Autowired BoardSettingsManager settings) throws Exception {
    registerBoard("mixed", "Mixed", true);
    registerBoard("separate", "Separate", true);
    final BoardBaseDbo board = boards.find("mixed").orElseThrow();
    final TicketGitRepoStorage store = all.forBoard(board);
    final TicketDbo manual = manualTicket(store, "Manual");
    final EngineChoice engine = new EngineChoice("codex", null, null);
    final TicketDraft draft = new TicketDraft("AI", "", TicketPriority.MEDIUM, false, engine,
        engine).toBuilder().aiTests(true).build();
    final TicketId ai = store.tickets().createTicket(draft).id();
    final TicketId empty = store.tickets().createTicket(draft).id();
    final UUID goal = store.goals().add(ai, 0, "Tester", "Filter orders").id();
    final UUID other = store.goals().add(ai, 1, "Tester", "Clear filter").id();
    for (final TicketId id : List.of(ai, empty)) {
      store.tickets().saveTicket(store.tickets().find(id).orElseThrow().toBuilder()
          .status(TicketStatus.TEST).build());
    }
    final TicketTestableGoalTestDbo saved = store.testResponses().record(ai, goal, 1,
        "Tester", TestResult.FAILED, "Original comment");
    final String root = "/r/mixed/";
    final String detail = root + "tickets/" + ai;
    final MvcResult page = mvc.perform(get(detail)).andExpect(status().isOk()).andReturn();
    final MvcResult before = mvc.perform(get(root)).andExpect(status().isOk()).andReturn();
    final BoardSettingsDbo original = settings.boardOverrides(board);
    assertThat(original.aiOnlyTesting()).isFalse();
    settings.saveBoardSettings(board, original.toBuilder().aiOnlyTesting(true).build());
    assertThat(settings.loadTicketDefaults(boards.find("separate").orElseThrow()).aiOnlyTesting())
        .isFalse();
    assertThat(store.ticketDefaults().aiTestsByDefault()).isEqualTo(original.aiTestsByDefault());
    assertThat(store.metadata(manual.id()).aiTests()).isFalse();
    assertThat(store.metadata(ai).aiTests()).isTrue();
    final String html = mvc.perform(get(root)).andReturn().getResponse().getContentAsString();
    assertThat(html).contains("Ready for RC", "data-ai-only=\"true\"", "Statistics")
        .containsOnlyOnce("Human [");
    assertThat(mvc.perform(get(detail)).andReturn().getResponse().getContentAsString())
        .contains("Filter orders", "AI-only testing", "/comments")
        .doesNotContain("/verdict", "test-comment-", "data-attachment-form=\"test result\"");
    for (final UUID key : List.of(goal, other)) {
      mvc.perform(withToken(post(detail + "/goals/" + key + "/verdict"), page)
          .param("result", "PASSED").param("responseVersion", "1"))
          .andExpect(redirectedUrl(detail));
    }
    final String blank = root + "tickets/" + empty;
    mvc.perform(get(blank)).andExpect(content().string(not(containsString("/goals/first"))));
    mvc.perform(withToken(post(blank + "/goals/first"), page).param("responseVersion", "1")
        .param("goal", "Stale goal")).andExpect(redirectedUrl(blank));
    assertThat(store.goals().list(empty, false)).isEmpty();
    final String selected = ai + ":1:"
        + ManualTestResults.read(store, store.metadata(ai)).revision();
    final String allowed = manual.id() + ":1:"
        + ManualTestResults.read(store, manual.metadata()).revision();
    mvc.perform(withToken(post(root + "tickets/approve-all"), before)
        .param("approveAllGoals", "true").param("selected", selected, allowed)
        .accept("application/x-ndjson")).andExpect(status().isOk())
        .andExpect(content().string(containsString(ai + " changed and was skipped.")));
    assertThat(ManualTestResults.read(store, manual.metadata()).passed()).isEqualTo(2);
    assertThat(store.testResponses().forIteration(ai, List.of(goal, other), 1))
        .containsExactly(saved);
    settings.saveBoardSettings(board, original);
    mvc.perform(get(detail)).andExpect(content().string(containsString("Original comment")))
        .andExpect(content().string(containsString("/verdict")));
    mvc.perform(get(blank)).andExpect(content().string(containsString("/goals/first")));
  }

  @Test
  void approvesOnlyCheckedManualTestsAndIgnoresAnEmptySelection(@Autowired MockMvc mvc,
      @Autowired BoardBaseService boards, @Autowired BoardTicketManager all) throws Exception {
    registerBoard("approvals", "Approvals", true);
    final TicketGitRepoStorage store = all.forBoard(boards.find("approvals").orElseThrow());
    final TicketDbo first = manualTicket(store, "First");
    final TicketDbo second = manualTicket(store, "Second");
    final TicketDbo unchecked = manualTicket(store, "Unchecked");
    final UUID failed = store.goals().list(unchecked.id(), false).getFirst().id();
    final TicketTestableGoalTestDbo before = store.testResponses().record(unchecked.id(), failed,
        1, "Tester", TestResult.FAILED, "Missing file");
    final String board = "/r/approvals/";
    final String action = board + "tickets/approve-all";
    final MvcResult page = mvc.perform(get(board)).andExpect(status().isOk()).andReturn();
    final String html = page.getResponse().getContentAsString();
    assertThat(html).containsSubsequence("id=\"approve-tests\"", "action=\"" + action + "\"",
        "name=\"ticketToken\"", "Approve</button>");
    for (final TicketDbo ticket : List.of(first, second, unchecked)) {
      assertThat(html).containsPattern("<input type=\"checkbox\"[^>]*form=\"approve-tests\""
          + "[^>]*name=\"selected\"[^>]*value=\"" + ticket.id() + ":1\"");
    }
    mvc.perform(post(action).param("selected", first.id() + ":1"))
        .andExpect(status().isForbidden());
    mvc.perform(withToken(post(action), page)).andExpect(redirectedUrl(board));
    mvc.perform(get(board)).andExpect(content().string(matchesPattern("(?s).*(\\[0/2].*){3}")));

    mvc.perform(withToken(post(action), page).principal(() -> "Reviewer")
        .param("selected", first.id() + ":1", second.id() + ":1")).andExpect(redirectedUrl(board));
    for (final TicketDbo ticket : List.of(first, second)) {
      mvc.perform(get(board + "tickets/" + ticket.id())).andExpect(status().isOk())
          .andExpect(content().string(matchesPattern("(?s).*(Result · Yes.*){2}")));
      assertThat(store.tickets().find(ticket.id())).contains(ticket);
      for (final TicketTestableGoalDbo goal : store.goals().list(ticket.id(), false)) {
        assertThat(store.testResponses().find(ticket.id(), goal.id(), 1).orElseThrow()
            .testedByUserId()).isEqualTo("Reviewer");
      }
    }
    assertThat(store.testResponses().forIteration(unchecked.id(), store.goals()
        .list(unchecked.id(), false).stream().map(TicketTestableGoalDbo::id).toList(), 1))
        .containsExactly(before);
  }

  @Test
  void streamsApprovalAndSkipsResultsChangedAfterConfirmation(@Autowired MockMvc mvc,
      @Autowired BoardBaseService boards, @Autowired BoardTicketManager all) throws Exception {
    registerBoard("approval-stream", "Approval stream", true);
    final TicketGitRepoStorage store = all.forBoard(boards.find("approval-stream").orElseThrow());
    final TicketDbo stale = manualTicket(store, "Changed");
    final TicketDbo current = manualTicket(store, "Current");
    final List<TicketTestableGoalDbo> goals = store.goals().list(current.id(), false);
    store.testResponses().record(current.id(), goals.getFirst().id(), 1, "First tester",
        TestResult.FAILED, "Missing export");
    store.testResponses().record(current.id(), goals.getLast().id(), 1, "First tester",
        TestResult.BLOCKED, "No access");
    final String path = "/r/approval-stream/";
    final String action = path + "tickets/approve-all";
    final String changed = stale.id() + ":1:"
        + ManualTestResults.read(store, stale.metadata()).revision();
    final UUID revision = ManualTestResults.read(store, current.metadata()).revision();
    final String valid = current.id() + ":1:" + revision;
    final MvcResult page = mvc.perform(get(path)).andExpect(status().isOk()).andReturn();
    assertThat(page.getResponse().getContentAsString()).contains("id=\"test-approval\"",
        "data-revision=\"" + revision + "\"", "data-replacements=\"2\"", "data-unapproved=\"2\"");
    final UUID other = store.goals().list(stale.id(), false).getFirst().id();
    final TicketTestableGoalTestDbo late = store.testResponses().record(stale.id(), other, 1,
        "Second tester", TestResult.FAILED, "New issue");
    mvc.perform(withToken(post(action), page).param("approveAllGoals", "true")
        .param("selected", valid, stale.id() + ":1")).andExpect(status().isBadRequest());
    final String stream = mvc.perform(withToken(post(action), page).principal(() -> "Reviewer")
        .param("approveAllGoals", "true").param("selected", changed, valid, valid)
        .accept("application/x-ndjson")).andExpect(status().isOk())
        .andExpect(content().contentTypeCompatibleWith("application/x-ndjson"))
        .andReturn().getResponse().getContentAsString();
    assertThat(stream).containsSubsequence("\"progress\":0", "0 of 2 processed",
        "\"progress\":50", "1 of 2 processed", "\"type\":\"result\"", "\"total\":2",
        stale.id() + " changed and was skipped.");
    assertThat(store.testResponses().find(stale.id(), other, 1)).contains(late);
    assertThat(ManualTestResults.read(store, stale.metadata()).passed()).isZero();
    assertThat(store.testResponses().forIteration(current.id(),
        goals.stream().map(TicketTestableGoalDbo::id).toList(), 1))
        .allMatch(answer -> answer.result() == TestResult.PASSED
            && answer.testedByUserId().equals("Reviewer"))
        .extracting(TicketTestableGoalTestDbo::comment)
        .containsExactlyInAnyOrder("Missing export", "No access");
  }

  private static TicketDbo manualTicket(TicketGitRepoStorage store, String title) {
    final EngineChoice engine = new EngineChoice("codex", null, null);
    final TicketDbo ticket = store.tickets().createTicket(new TicketDraft(title, "",
        TicketPriority.MEDIUM, false, engine, engine));
    store.goals().add(ticket.id(), 0, "Tester", "Export succeeds");
    store.goals().add(ticket.id(), 1, "Tester", "File opens");
    return store.tickets().saveTicket(ticket.toBuilder().status(TicketStatus.TEST).build());
  }

  @Test
  void savesPricesAcrossRateChangesAndRoundsOnce(@Autowired MockMvc mvc,
      @Autowired BoardBaseService boards, @Autowired BoardTicketManager all,
      @Autowired ModelPricingService pricing) throws Exception {
    registerBoard("usage", "Usage", true);
    final TicketGitRepoStorage store = all.forBoard(boards.find("usage").orElseThrow());
    final EngineChoice astra = new EngineChoice("codex", new AIModel("gpt-6.3-astra"),
        AIEffort.HIGH);
    final EngineChoice sol = new EngineChoice("codex", new AIModel("gpt-6.2-sol"), null);
    final TicketDbo draft = store.tickets().createTicket(new TicketDraft("Cost", "",
        TicketPriority.MEDIUM, false, astra, astra));
    final TicketId id = draft.id();
    final String path = "/r/usage/";
    final String detail = path + "tickets/" + id;
    final TicketPromptRequestDbo rewrite = store.prompts().create(id, PromptType.TICKET_REWRITE,
        sol, "Private draft", Optional.empty());
    store.promptResponses().record(new TicketPromptResponseDbo(id, rewrite.id(), true, "Reply",
        rewrite.timestamp(), Optional.of(astra), Optional.of(new TokenUsage(1_000_000,
            OptionalLong.of(800_000), 100_000)), Optional.empty()));
    store.tickets().saveTicket(draft.toBuilder().status(TicketStatus.TEST).build());
    mvc.perform(get(path)).andExpect(content().string(containsString(">$5.92</span>")))
        .andExpect(content().string(containsString("title=\"Tokens in estimate: 1,100,000\n"
            + "Uncached input: 200,000\nCached input: 800,000\nOutput: 100,000")))
        .andExpect(content().string(not(containsString("Private draft"))));
    assertThat(statistics(mvc, detail)).containsSubsequence("Ticket rewrite",
        "200,000 tokens", "200k", "800k", "100k", "$5.92", "Timing unavailable")
        .contains("Uncached input $1.60", "Cached input $0.32", "Output $4.00")
        .doesNotContain("Breakdown by run", "Private draft", "retrospective");
    for (int attempt = 0; attempt < 2; attempt++) {
      final TicketPromptRequestDbo run = store.prompts().create(id, PromptType.DESIGN, sol,
          "Try again", Optional.empty());
      store.promptResponses().record(new TicketPromptResponseDbo(id, run.id(), attempt == 1,
          "Reply", run.timestamp(), Optional.empty(), Optional.of(
              new TokenUsage(2000, OptionalLong.empty(), 0)), Optional.empty(),
          attempt == 0 ? Optional.of(new RunTiming(7000, 3500, 0, OptionalLong.of(3500),
              OptionalLong.empty())) : Optional.empty()));
    }
    mvc.perform(get(path)).andExpect(content().string(containsString(">$5.93</span>")))
        .andExpect(content().string(containsString("all input is priced as uncached")));
    assertThat(statistics(mvc, detail)).containsSubsequence("Ticket rewrite", "$5.92",
        "Run 2 · Failed", "2,000", "N/A", "0", "$0.00", "Test commands", "Run 3",
        "Timing unavailable", "Total", "204k", "800k+", "100k", "$5.93")
        .contains("1,104,000 tokens", "all input is priced as uncached.")
        .doesNotContain("$0.004");
    final TicketPromptRequestDbo merge = store.prompts().create(id, PromptType.MERGE, astra,
        "Merge", Optional.empty());
    mvc.perform(get(path)).andExpect(content().string(containsString("$5.93 partial")));
    assertThat(statistics(mvc, detail)).contains("$5.93+", "Missing Run 4",
        "Token usage reported for 3 of 4 runs.", "Token usage and cost unavailable.");
    final EngineChoice unknown = new EngineChoice("codex", new AIModel("unlisted"), null);
    store.promptResponses().record(new TicketPromptResponseDbo(id, merge.id(), true, "Reply",
        merge.timestamp(), Optional.of(unknown), Optional.of(new TokenUsage(900,
            OptionalLong.of(100), 50)), Optional.empty()));
    pricing.save(new ModelPricingDbo("codex", "gpt-6.3-astra", "1", "0", "0"));
    final String html = mvc.perform(get(path)).andExpect(status().isOk())
        .andReturn().getResponse().getContentAsString();
    assertThat(html).containsSubsequence("title=\"Reported tokens: 1,104,950",
        "Uncached input: 204,800", "Cached input: 800,100", "Output: 100,050",
        "Estimated USD.", "Partial estimate covers 3 of 4 runs.",
        "Model pricing unavailable for some runs.",
        "all input is priced as uncached.", "$5.93 partial");
    assertThat(statistics(mvc, detail)).contains("Uncached input $1.61",
        "Cached input $0.32", "Output $4.00", "1,104,950 tokens", "$5.93+",
        "Partial estimate covers 3 of 4 runs.", "Model pricing unavailable.")
        .containsSubsequence("Merge execution", "800", "100", "50", "N/A", "Total",
            "204.8k", "800.1k+", "100.1k", "$5.93+");
    assertThat(store.prompts().history(id)).hasSize(4);
    final String rows = mvc.perform(get(path + "tickets/" + id + "/ai-history"))
        .andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
    assertThat(rows).contains("4 exchanges", "$5.93", "(incomplete)", "1,104,950 tokens",
        "Saved pricing", "$5.92", "Reasoning effort HIGH", "gpt-6.2-sol", "gpt-6.3-astra",
        "All input treated as uncached", "Pricing unknown.", "Failed", "unlisted")
        .containsSubsequence("class=\"stat-scroll\"", "<table>", "USD per million", "</table>")
        .doesNotContain("Private draft", "Retrospective", "$0.004");
  }

  @Test
  void readsUnpricedLegacyUsageWithoutRewritingIt(@Autowired MockMvc mvc,
      @Autowired BoardBaseService boards, @Autowired BoardTicketManager all) throws Exception {
    registerBoard("legacy-price", "Legacy", true);
    final TicketGitRepoStorage store = all.forBoard(boards.find("legacy-price").orElseThrow());
    final EngineChoice engine = new EngineChoice("codex", new AIModel("gpt-6.2-sol"), null);
    final TicketId id = store.tickets().createTicket(new TicketDraft("Legacy pricing", "",
        TicketPriority.MEDIUM, false, engine, engine)).id();
    final TicketGitRepoStorage legacy = new TicketGitRepoStorage(store.checkout(),
        date -> id, Clock.systemUTC(), store::ticketDefaults);
    final TicketPromptRequestDbo request = legacy.prompts().create(id, PromptType.DESIGN, engine,
        "old prompt", Optional.empty());
    legacy.promptResponses().record(new TicketPromptResponseDbo(id, request.id(), true, "reply",
        request.timestamp(), Optional.empty(),
        Optional.of(new TokenUsage(1, OptionalLong.empty(), 0)), Optional.empty()));
    store.reconcileActive();
    final String rows = mvc.perform(get("/r/legacy-price/tickets/" + id + "/ai-history"))
        .andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
    assertThat(rows).contains("Retrospective estimate at current rates", "1 input",
        "All input treated as uncached", "Estimated cost · $0.00</h3>")
        .doesNotContain("Saved pricing", "$0.000002");
    assertThat(statistics(mvc, "/r/legacy-price/tickets/" + id))
        .contains("1 token.", "$0.00", "Includes retrospective estimates at current rates.")
        .doesNotContain("$0.000002");
    assertThat(store.promptResponses().find(id, request.id()).orElseThrow().pricing()).isEmpty();
  }

  @Test
  void repricesOnlyLegacyRunsOfTheSameModel(@Autowired MockMvc mvc,
      @Autowired BoardBaseService boards, @Autowired BoardTicketManager all,
      @Autowired ModelPricingService pricing) throws Exception {
    registerBoard("mixed-rates", "Mixed rates", true);
    final TicketGitRepoStorage store = all.forBoard(boards.find("mixed-rates").orElseThrow());
    final TicketId id = manualTicket(store, "Mixed pricing").id();
    final TicketGitRepoStorage legacy = new TicketGitRepoStorage(store.checkout(),
        date -> id, Clock.systemUTC(), store::ticketDefaults);
    final EngineChoice engine = new EngineChoice("codex", new AIModel("gpt-6.2-astra"), null);
    final TokenUsage usage = new TokenUsage(1_000_000, OptionalLong.of(800_000), 100_000);
    for (final TicketGitRepoStorage source : List.of(legacy, store)) {
      final TicketPromptRequestDbo request = source.prompts().create(id, PromptType.DESIGN,
          engine, "Design", Optional.empty());
      source.promptResponses().record(new TicketPromptResponseDbo(id, request.id(), true, "Reply",
          request.timestamp(), Optional.empty(), Optional.of(usage), Optional.empty()));
    }
    final String detail = "/r/mixed-rates/tickets/" + id;
    assertThat(statistics(mvc, detail)).contains("2,200,000 tokens", "$11.84");
    pricing.save(new ModelPricingDbo("codex", "gpt-6.2-astra", "1", "0", "0"));
    assertThat(statistics(mvc, detail)).contains("2,200,000 tokens", "retrospective estimates")
        .containsSubsequence("Run 1", "$0.20", "Run 2", "$5.92", "Total", "$6.12");
    final String rows = mvc.perform(get(detail + "/ai-history")).andExpect(status().isOk())
        .andReturn().getResponse().getContentAsString();
    assertThat(rows).containsSubsequence("$6.12", "$0.20",
        "Retrospective estimate at current rates", "$5.92", "Saved pricing");
    mvc.perform(get("/r/mixed-rates/"))
        .andExpect(content().string(containsString(">$6.12</span>")))
        .andExpect(content().string(containsString("Includes retrospective estimates")));
  }

  @Test
  void reviewWithoutPublicationDoesNotSuggestAMerge(@Autowired MockMvc mvc,
      @Autowired BoardBaseService boards, @Autowired BoardTicketManager all) throws Exception {
    registerBoard("review-only", "Review", true, GITHUB);
    final TicketGitRepoStorage store = all.forBoard(boards.find("review-only").orElseThrow());
    final EngineChoice engine = new EngineChoice("codex", null, null);
    final TicketDbo draft = store.tickets().createTicket(new TicketDraft("Check board filters", "",
        TicketPriority.MEDIUM, false, engine, engine));
    final TicketId id = draft.id();
    final String base = "a".repeat(40);
    final TicketMergeDbo review = new TicketMergeDbo(id, TicketMergeDbo.key(id), base,
        Optional.empty(), Optional.empty()).toBuilder().reviewOnly(true)
        .implementation(Optional.of(new ImplementationRevision(UUID.randomUUID(), base)))
        .publicationIteration(Optional.of(1)).build();
    final TicketDbo running = draft.toBuilder().status(TicketStatus.RUNNING)
        .ticketSubState(Optional.of(TicketStatus.RUNNING.substate().IMPLEMENTING)).build();
    store.beginManualTest(store.beginIntegration(running, review));
    final String page = mvc.perform(get("/r/review-only/tickets/" + id)).andExpect(status().isOk())
        .andReturn().getResponse().getContentAsString();
    assertThat(page).contains("Ready for RC").doesNotContain("Merged into", GITHUB);
  }

  @Test
  void linksSavedBranchesAndCommitsToTheirOwnHandoffsAfterArchival(@Autowired MockMvc mvc,
      @Autowired BoardBaseService boards, @Autowired BoardTicketManager all) throws Exception {
    registerBoard("planner", "Planner", true, "git@github.com:ExampleOrg/Planner.git");
    final TicketGitRepoStorage store = all.forBoard(boards.find("planner").orElseThrow());
    final EngineChoice engine = new EngineChoice("codex", null, null);
    final TicketDbo draft = store.tickets().createTicket(new TicketDraft("Save board filters",
        "Keep the selected filters when reopening the board.", TicketPriority.MEDIUM, false,
        engine, engine, "filters"));
    final String path = "/r/planner/tickets/" + draft.id();
    final MergeRefs first = new MergeRefs(draft.branchName(), "ad18bf2e71b0" + "a".repeat(28),
        "test", "04e352d8a7bf" + "b".repeat(28), Optional.empty());
    final String result = "1ff250aa489d" + "c".repeat(28);
    final TicketDbo testing = handoff(store, draft, first, result);
    final List<String> initial = historyViews(mvc, path);
    final String tree = "href=\"" + GITHUB + "/tree/";
    final String commit = "href=\"" + GITHUB + "/commit/";
    final String compare = "href=\"" + GITHUB + "/compare/";
    final String firstChanges = compare + first.target() + ".." + result + "\"";
    assertThat(initial.getFirst()).containsSubsequence("Merged into", tree + "test\"",
        commit + result, "id=\"ticket-history\"", tree + first.sourceBranch(),
        commit + first.source(), tree + "test\"", commit + first.target(), commit + result);
    for (final String html : initial) {
      assertThat(html).contains("target=\"_blank\" rel=\"noopener noreferrer\"",
          "<code>1ff250aa489d</code>", firstChanges, "<code>Compare changes</code>",
          "aria-label=\"Compare changes from " + first.target() + " to " + result
              + " on GitHub (opens in a new tab)\"")
          .containsOnlyOnce(compare).doesNotContain("Compare with previous version");
    }
    final TicketDbo other = store.tickets().createTicket(new TicketDraft("Sort columns", "",
        TicketPriority.MEDIUM, false, engine, engine, "columns"));
    final String intervening = "8c41484c70ef" + "7".repeat(28);
    handoff(store, other, new MergeRefs(other.branchName(), "9".repeat(40), "test/next",
        result, Optional.empty()), intervening);
    final MergeRefs second = new MergeRefs("fix/filter#1", "d".repeat(40), "test/next",
        intervening, Optional.empty());
    final String updated = "b9d2739d1181" + "e".repeat(28);
    final TicketDbo corrected = handoff(store, testing, second, updated);
    final String secondChanges = compare + intervening + ".." + updated + "\"";
    final String previous = compare + result + ".." + updated + "\"";
    for (final String html : historyViews(mvc, path)) {
      assertThat(html).containsSubsequence(firstChanges, commit + updated, secondChanges,
          "<code>Compare changes</code>", previous, "<code>Compare with previous version</code>")
          .containsOnlyOnce(previous);
    }
    final MergeRefs third = new MergeRefs("fix/filter#2", "3".repeat(40), "test/next",
        "4".repeat(40), Optional.empty());
    final String latest = "5".repeat(40);
    final TicketDbo completed = handoff(store, corrected, third, latest);
    store.tickets().saveTicket(completed.toBuilder().status(TicketStatus.DONE).build());
    final List<String> archived = historyViews(mvc, path);
    assertThat(archived.getFirst()).doesNotContain("Merged into");
    assertThat(archived.getLast()).contains("Context revision", "f".repeat(40));
    for (final String html : archived) {
      assertThat(html).containsSubsequence(tree + first.sourceBranch(), commit + first.source(),
          tree + "test\"", commit + first.target(), commit + result, firstChanges,
          tree + "fix/filter%231\"", commit + second.source(), tree + "test/next\"",
          commit + intervening, commit + updated, secondChanges, previous, commit + latest,
          compare + third.target() + ".." + latest + "\"", compare + updated + ".." + latest + "\"")
          .doesNotContain(commit + "f".repeat(40), compare + result + ".." + latest);
    }
  }

  @ParameterizedTest
  @ValueSource(booleans = {true, false})
  void comparisonsDoNotBridgeAnUnverifiedIterationOrLinkOtherHosts(boolean github,
      @Autowired MockMvc mvc, @Autowired BoardBaseService boards,
      @Autowired BoardTicketManager all) throws Exception {
    final String board = github ? "gap" : "other-host";
    registerBoard(board, "Filters", true, github ? GITHUB : "https://example.org/team/demo.git");
    final TicketGitRepoStorage store = all.forBoard(boards.find(board).orElseThrow());
    final EngineChoice engine = new EngineChoice("offline", null, null);
    final TicketDbo draft = store.tickets().createTicket(new TicketDraft("Filters", "",
        TicketPriority.MEDIUM, false, engine, engine));
    final TicketDbo first = handoff(store, draft, new MergeRefs("filters", "a".repeat(40),
        "test", "b".repeat(40), Optional.empty()), "c".repeat(40));
    final TicketDbo running = store.tickets().saveTicket(first.toBuilder()
        .status(TicketStatus.RUNNING)
        .ticketSubState(Optional.of(TicketStatus.RUNNING.substate().IMPLEMENTING)).build());
    final TicketDbo missing = store.tickets().saveTicket(running.toBuilder()
        .status(TicketStatus.TEST).ticketSubState(Optional.empty()).build());
    final MergeRefs next = new MergeRefs("filters", "d".repeat(40), "test", "e".repeat(40),
        Optional.empty());
    final String result = "7".repeat(40);
    handoff(store, missing, next, result);
    for (final String html : historyViews(mvc, "/r/" + board + "/tickets/" + draft.id())) {
      assertThat(html).contains("<code>777777777777</code>")
          .doesNotContain("Compare with previous version");
      if (github) {
        assertThat(html).contains(GITHUB + "/compare/" + next.target() + ".." + result);
      } else {
        assertThat(html).doesNotContain("/compare/", "Compare changes", "on GitHub");
      }
    }
  }

  private static List<String> historyViews(MockMvc mvc, String path) throws Exception {
    return List.of(mvc.perform(get(path)).andExpect(status().isOk())
            .andReturn().getResponse().getContentAsString(),
        mvc.perform(get(path + "/ai-history")).andExpect(status().isOk())
            .andReturn().getResponse().getContentAsString());
  }

  private static TicketDbo handoff(TicketGitRepoStorage store, TicketDbo ticket, MergeRefs refs,
      String result) {
    final TicketId id = ticket.id();
    final TicketDbo running = store.tickets().saveTicket(ticket.toBuilder()
        .status(TicketStatus.RUNNING)
        .ticketSubState(Optional.of(TicketStatus.RUNNING.substate().IMPLEMENTING)).build());
    final TicketPromptRequestDbo request = store.prompts().create(id, PromptType.IMPLEMENTATION,
        ticket.suggestedImplementationEngine(), "Save filters", Optional.of("f".repeat(40)));
    final TicketMergeDbo receipt = new TicketMergeDbo(id, TicketMergeDbo.key(id), refs.source(),
        Optional.of(refs), Optional.of(result)).toBuilder().implementation(Optional.of(
            new ImplementationRevision(request.id(), refs.source()))).build();
    return store.beginManualTest(store.beginIntegration(running, receipt));
  }

  @ParameterizedTest
  @ValueSource(booleans = {false, true})
  void showsFailedAndSuccessfulRefreshesInTheTimeline(boolean github, @Autowired MockMvc mvc,
      @Autowired BoardBaseService boards, @Autowired BoardTicketManager all) throws Exception {
    final String board = github ? "refresh-github" : "refresh";
    registerBoard(board, "Refresh", true, github ? GITHUB : "https://example.com/refresh.git");
    final TicketGitRepoStorage store = all.forBoard(boards.find(board).orElseThrow());
    final EngineChoice engine = new EngineChoice("offline", null, null);
    final TicketDbo ticket = store.tickets().createTicket(new TicketDraft("Details", "",
        TicketPriority.MEDIUM, false, engine, engine));
    final TicketDbo running = store.tickets().saveTicket(ticket.toBuilder()
        .status(TicketStatus.RUNNING)
        .ticketSubState(Optional.of(TicketStatus.RUNNING.substate().IMPLEMENTING)).build());
    final String requirement = "CA-261219-GHE6VE=" + "a".repeat(40);
    final TicketRefreshDbo auto = store.refreshes().reserve(running.metadata(), true,
        requirement, "b".repeat(40));
    store.refreshes().fail(auto, Outcome.CONFLICT);
    store.restartAttempt(store.refreshes().reserve(running.metadata(), false,
        requirement, "c".repeat(40)));
    final String page = mvc.perform(get("/r/" + board + "/tickets/" + ticket.id()))
        .andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
    assertThat(page.replaceAll("<[^>]+>", "").replaceAll("\\s+", " "))
        .containsSubsequence("Automatic checkout refresh to bbbbbbbbbbbb started",
            "failed with conflicting changes", "Manual checkout refresh to cccccccccccc started",
            "succeeded, work requeued");
    if (github) {
      assertThat(page).contains("href=\"" + GITHUB + "/commit/" + auto.testing() + "\"",
          "href=\"" + GITHUB + "/commit/" + "c".repeat(40) + "\"");
    } else {
      assertThat(page).doesNotContain("github.com", "/commit/", "/tree/");
    }
  }

  @Test
  void showsPublicationsSeparatelyFromAiHistory(@Autowired MockMvc mvc,
      @Autowired BoardBaseService boards, @Autowired BoardTicketManager all) throws Exception {
    registerBoard("news", "Product updates", true);
    final BoardBaseDbo board = boards.find("news").orElseThrow();
    final TicketGitRepoStorage store = all.forBoard(board);
    final EngineChoice engine = new EngineChoice("offline", null, null);
    final TicketDraft draft = new TicketDraft("Saved filters", "", TicketPriority.MEDIUM,
        false, engine, engine);
    final TicketId id = store.tickets().createTicket(draft).id();
    final String path = "/r/news/tickets/" + id;
    final String page = mvc.perform(get(path)).andExpect(status().isOk())
        .andReturn().getResponse().getContentAsString();
    assertThat(page).contains("Publication log", path + "/publications");
    mvc.perform(get(path + "/publications")).andExpect(status().isOk())
        .andExpect(content().string(containsString("No publications")));
    final URI article = URI.create("https://example.org/updates/filters.html");
    final Instant at = Instant.parse("2026-12-20T10:35:00Z");
    final Path folder = BlogLocation.directory(store.checkout(), board)
        .resolve("receipts").resolve(id.value());
    Files.createDirectories(folder);
    Files.write(folder.resolve("1.yml"), TicketYaml.bytes(new BlogReceiptDbo(id, 1, at,
        ReportSnapshot.Status.TESTING, "Saved filters", "Choose <Save> to keep your filters.",
        Optional.of(article))));
    final Notification message = new Notification(Notification.Event.PUBLICATION, "Saved filters",
        "In testing", "Keep filters across visits.", Optional.of(article), Optional.empty());
    when(deliveries.history("news", id)).thenReturn(List.of(new DeliveryHistory.Entry(
        at.plusSeconds(60), "Slack · Updates", 1, message, "Delivered",
        Optional.of("CNEWS:1.0001"), Optional.of("CNEWS:2.0002"), Optional.empty())));
    final String rows = mvc.perform(get(path + "/publications")).andExpect(status().isOk())
        .andExpect(header().string("Cache-Control", "no-store"))
        .andReturn().getResponse().getContentAsString();
    assertThat(rows).containsSubsequence("Slack", "Delivered", "Keep filters across visits.",
        "CNEWS:1.0001", "CNEWS:2.0002", "Development log", "Published", "&lt;Save&gt;",
        article.toString()).doesNotContain("<Save>", "data-exchange");
    mvc.perform(get(path + "/ai-history"))
        .andExpect(content().string(not(containsString("CNEWS"))));
    mvc.perform(get("/r/news/tickets/CA-261219-ABC234/publications"))
        .andExpect(status().isNotFound());
  }

  @Test
  void retainsPricedDreamingExchangesAfterArchival(@Autowired MockMvc mvc,
      @Autowired BoardBaseService boards, @Autowired BoardTicketManager all,
      @Autowired ModelPricingService pricing) throws Exception {
    registerBoard("nightly", "Dreaming costs", true);
    pricing.save(new ModelPricingDbo("codex", "gpt-6.3-astra", "8", "0.40", "40"));
    final TicketGitRepoStorage store = all.forBoard(boards.find("nightly").orElseThrow());
    final EngineChoice engine = new EngineChoice("codex", new AIModel("gpt-6.3-astra"),
        AIEffort.HIGH);
    final TicketDbo ticket = store.registerDream(new TicketDraft("Discover", "All data",
        TicketPriority.LOW, true, engine, engine).toBuilder().type(TicketType.DREAMING).build(),
        key -> {});
    final TicketId id = ticket.id();
    final TicketPromptRequestDbo request = store.prompts().create(id, PromptType.DREAMING,
        engine, "Pinned files", Optional.empty());
    store.promptResponses().record(new TicketPromptResponseDbo(id, request.id(), true,
        "Reviewed files", request.timestamp(), Optional.of(engine),
        Optional.of(new TokenUsage(1_000_000, OptionalLong.of(800_000), 100_000)),
        Optional.empty()));
    store.tickets().saveTicket(ticket.toBuilder().status(TicketStatus.DONE)
        .ticketSubState(Optional.empty()).ready(false).build());
    final String path = "/r/nightly/tickets/" + id + "/ai-history";
    mvc.perform(get(path)).andExpect(status().isOk())
        .andExpect(content().string(containsString("Dreaming")))
        .andExpect(content().string(containsString("1,100,000 tokens")))
        .andExpect(content().string(containsString("Saved pricing")))
        .andExpect(content().string(containsString("$5.92")));
    mvc.perform(get(path + "/" + request.id())).andExpect(status().isOk())
        .andExpect(content().string(containsString("Reviewed files")));
  }

  @Test
  void loadsOnlyExpandedMessagesAcrossRetriesAndArchive(@Autowired MockMvc mvc,
      @Autowired BoardBaseService boards, @Autowired BoardTicketManager all) throws Exception {
    registerBoard("exchanges", "History", true);
    final TicketGitRepoStorage store = all.forBoard(boards.find("exchanges").orElseThrow());
    final EngineChoice engine = new EngineChoice("offline", null, null);
    final TicketDraft draft = new TicketDraft("Details", "", TicketPriority.MEDIUM, false,
        engine, engine);
    final TicketDbo ticket = store.tickets().createTicket(draft);
    final TicketId id = ticket.id();
    final String root = "/r/exchanges/tickets/";
    final String path = root + id;
    final String history = path + "/ai-history";
    mvc.perform(get(root + "new"))
        .andExpect(content().string(not(containsString("AI history"))))
        .andExpect(content().string(not(containsString("ticket-views"))));
    final String page = mvc.perform(get(path)).andExpect(status().isOk())
        .andReturn().getResponse().getContentAsString();
    assertThat(page).containsSubsequence("ticket-editor-id", "class=\"settings-shell ticket-views\"",
        "role=\"tablist\"",
        "aria-selected=\"true\">Ticket", "AI history (0)", "id=\"ai-history\"", "hidden",
        "ticket-history.js", "id=\"ticket-panel\"", "id=\"ticket-editor\"");
    mvc.perform(get(history)).andExpect(status().isOk())
        .andExpect(content().string(containsString("No AI exchanges recorded")));
    final TicketDbo running = store.tickets().saveTicket(ticket.toBuilder()
        .status(TicketStatus.RUNNING)
        .ticketSubState(Optional.of(TicketStatus.RUNNING.substate().IMPLEMENTING)).build());
    final String request = "\n  Rendered context\r\n<script>alert(1)</script>\n";
    final String reply = "{malformed\r\n</pre><img src=x onerror=alert(2)>\t ";
    final TicketPromptRequestDbo first = store.prompts().create(id, PromptType.IMPLEMENTATION,
        engine, request, Optional.of("a".repeat(40)));
    store.promptResponses().record(new TicketPromptResponseDbo(id, first.id(), true, reply,
        first.timestamp(), Optional.empty(), Optional.empty(), Optional.of("hidden session"),
        Optional.of(new RunTiming(155, 25, 10, OptionalLong.of(100), OptionalLong.of(40)))));
    store.prompts().recordInvalidReply(new TicketInvalidReplyDbo(id, first.id(),
        running.version(), "Invalid <script>markup</script>"));
    store.retryInvalidReply(id, running.version(), first.id());
    final TicketPromptRequestDbo next = store.startWork(id, store.metadata(id).version(), engine,
        new RenderedPrompt(PromptType.IMPLEMENTATION_RESUME, "retry request", null));
    store.tickets().saveTicket(store.tickets().find(id).orElseThrow().toBuilder()
        .status(TicketStatus.DONE).ticketSubState(Optional.empty()).build());
    mvc.perform(get(path)).andExpect(status().isOk())
        .andExpect(content().string(containsString("AI history (2)")))
        .andExpect(content().string(not(containsString("Rendered context"))));
    final String rows = mvc.perform(get(history)).andExpect(status().isOk())
        .andExpect(header().string("Cache-Control", containsString("no-store")))
        .andReturn().getResponse().getContentAsString();
    assertThat(rows).containsSubsequence("2 exchanges", "Token usage unknown", "1. Implementation",
        "155ms", "Invalid reply", "Retry queued", "a".repeat(40), "&lt;script&gt;markup",
        "40ms of inference", "2. Implementation resume", "No response", "Retry of",
        first.id().toString(), next.id().toString())
        .doesNotContain("Rendered context", "malformed", "<script>", "hidden session",
            "retry request", "$0.00");
    mvc.perform(get(history + "/" + first.id())).andExpect(status().isOk())
        .andExpect(header().string("Cache-Control", containsString("no-store")))
        .andExpect(header().string("X-Content-Type-Options", "nosniff"))
        .andExpect(jsonPath("$.request").value(request))
        .andExpect(jsonPath("$.response").value(reply))
        .andExpect(content().string(not(containsString("hidden session"))));
    mvc.perform(get(history + "/" + next.id())).andExpect(status().isOk())
        .andExpect(jsonPath("$.request").value("retry request"))
        .andExpect(jsonPath("$.response").doesNotExist());
    mvc.perform(get(history + "/bad")).andExpect(status().isNotFound());
    final TicketId other = store.tickets().createTicket(draft).id();
    mvc.perform(get(root + other + "/ai-history/" + first.id())).andExpect(status().isNotFound());
  }

  @Test
  void showsUnpricedUsageAndDistinguishesReportedZerosFromMissingCounts(@Autowired MockMvc mvc,
      @Autowired BoardBaseService boards, @Autowired BoardTicketManager all) throws Exception {
    registerBoard("unpriced", "Unpriced", true);
    final TicketGitRepoStorage store = all.forBoard(boards.find("unpriced").orElseThrow());
    final TicketId id = manualTicket(store, "Historical usage").id();
    final EngineChoice unknown = new EngineChoice("codex", new AIModel("old"), null);
    final TicketPromptRequestDbo design = store.prompts().create(id, PromptType.DESIGN, unknown,
        "Design", Optional.empty());
    store.promptResponses().record(new TicketPromptResponseDbo(id, design.id(), true, "Reply",
        design.timestamp(), Optional.empty(), Optional.of(new TokenUsage(1000,
            OptionalLong.of(800), 100)), Optional.empty()));
    final String detail = "/r/unpriced/tickets/" + id;
    assertThat(statistics(mvc, detail)).containsSubsequence("200 tokens", "800 tokens",
        "100 tokens", "N/A", "Total", "1,100 tokens", "Model pricing unavailable.")
        .doesNotContain("$0.00", "partial");
    mvc.perform(get("/r/unpriced/"))
        .andExpect(content().string(containsString("Reported tokens: 1,100")))
        .andExpect(content().string(containsString("Model pricing unavailable.")));
    final EngineChoice sol = new EngineChoice("codex", new AIModel("gpt-6.2-sol"), null);
    final TicketPromptRequestDbo work = store.prompts().create(id, PromptType.IMPLEMENTATION,
        sol, "Work", Optional.empty());
    store.promptResponses().record(new TicketPromptResponseDbo(id, work.id(), true, "Reply",
        work.timestamp(), Optional.empty(), Optional.of(new TokenUsage(0, OptionalLong.of(0), 0)),
        Optional.empty()));
    assertThat(statistics(mvc, detail)).containsSubsequence("Implementation",
        "0 tokens", "0 tokens", "0 tokens", "$0.00", "Total", "1,100 tokens", "$0.00+")
        .doesNotContain("Missing cache counts");
  }

  private static String statistics(MockMvc mvc, String detail) throws Exception {
    final String html = mvc.perform(get(detail)).andExpect(status().isOk())
        .andReturn().getResponse().getContentAsString();
    final Matcher section = Pattern.compile("(?s)id=\"statistics-title\"(.*?)</section>").matcher(html);
    assertThat(section.find()).isTrue();
    return section.group(1);
  }

  @Test
  void warnsWhenTheManualTestToolbarOpensAReleaseWithIncompleteResults(@Autowired MockMvc mvc,
      @Autowired BoardBaseService boards, @Autowired BoardTicketManager all,
      @Autowired BoardSettingsManager settings) throws Exception {
    registerBoard("manual-test", "Manual testing", true);
    final BoardBaseDbo board = boards.find("manual-test").orElseThrow();
    settings.saveBoardSettings(board, BoardSettingsDbo.builder().testingBranch(Optional.of("qa"))
        .build());
    final TicketGitRepoStorage store = all.forBoard(board);
    final EngineChoice engine = new EngineChoice("codex", null, null);
    final TicketDbo ticket = store.tickets().createTicket(new TicketDraft("Check checkout", "",
        TicketPriority.MEDIUM, true, engine, engine));
    final UUID goal = store.goals().add(ticket.id(), 1, "Tester", "Checkout completes").id();
    final TicketDbo testing = store.tickets().saveTicket(ticket.toBuilder()
        .status(TicketStatus.TEST).build());
    store.tickets().createTicket(new TicketDraft("Unstarted work", "", TicketPriority.MEDIUM,
        false, engine, engine));
    final String path = "/r/manual-test/tickets/release-candidate/new";
    mvc.perform(get("/r/manual-test/"))
        .andExpect(status().isOk())
        .andExpect(content().string(matchesPattern("(?s).*data-stage=\"MANUAL_TEST\"[^>]*>"
            + ".*class=\"lane-toolbar\"[^>]*>\\s*<a[^>]*href=\"" + path + "\".*")));

    mvc.perform(get(path)).andExpect(status().isOk())
        .andExpect(content().string(containsString("Manual testing is incomplete")))
        .andExpect(content().string(containsString(ticket.title())))
        .andExpect(content().string(not(containsString("Unstarted work"))));
    store.testResponses().record(ticket.id(), goal, testing.responseVersion(), "Tester",
        TestResult.FAILED, "Checkout failed.");
    mvc.perform(get(path))
        .andExpect(content().string(containsString("Manual testing failed")));
    mvc.perform(get("/r/manual-test/tickets/" + ticket.id()))
        .andExpect(content().string(containsString("Send back to Codex")))
        .andExpect(content().string(containsString("Revert changes")));
    store.testResponses().record(ticket.id(), goal, testing.responseVersion(), "Tester",
        TestResult.PASSED, "Checkout completed.");
    mvc.perform(get(path)).andExpect(status().isOk())
        .andExpect(content().string(not(containsString("Manual testing is incomplete"))));
  }

  @Test
  void downloadsArchivedCandidateAttachmentAfterSourceReplacement(@Autowired MockMvc mvc,
      @Autowired BoardBaseService boards, @Autowired BoardTicketManager all) throws Exception {
    registerBoard("rcfiles", "Archived files", true);
    final TicketGitRepoStorage store = all.forBoard(boards.find("rcfiles").orElseThrow());
    final String commit = "ab".repeat(20);
    final TicketDbo member = manualTicket(store, "Export rows");
    testedMerge(store, member, commit);
    final byte[] bytes = {0, 13, 10, -1, 42};
    final TicketAttachmentDbo source = store.attachments().add(member.id(), "Tester", "rows.csv",
        "text/csv", new ByteArrayInputStream(bytes));
    final EngineChoice engine = new EngineChoice("codex", null, null);
    final TicketId id = store.tickets().newDraftId();
    final TicketDbo release = store.tickets().createTicket(TicketDraft.release(
        new ReleaseCandidate(commit, "test", "main", "v1"), id, Instant.now(), engine, engine));
    store.releases().start(id, release.version(), new MergeRefs("test", commit, "canai-rc/" + id,
        commit, Optional.of("v1")), commit::equals);
    final TicketAttachmentDbo copy = store.attachments().list(id).getFirst();
    assertThat(copy.mimeType()).isEqualTo("text/csv");
    final TicketDbo awaiting = store.tickets().saveTicket(store.tickets().find(id).orElseThrow()
        .toBuilder().ready(false)
        .ticketSubState(Optional.of(TicketStatus.RUNNING.substate().AWAITING_ACCEPTANCE)).build());
    store.releases().decide(id, awaiting.version(), false, commit);
    store.tickets().saveTicket(store.tickets().find(id).orElseThrow().toBuilder()
        .status(TicketStatus.DONE).ticketSubState(Optional.empty()).ready(false).build());
    assertThat(store.releases().active()).isEmpty();
    store.attachments().replace(member.id(), source.id(), "Tester", "rows.csv", "text/csv",
        new ByteArrayInputStream(new byte[]{9}));

    final MvcResult download = mvc.perform(get("/r/rcfiles/tickets/" + id + "/attachments/"
        + copy.id())).andExpect(status().isOk()).andExpect(header().string("Content-Disposition",
            containsString(member.id() + "-rows.csv"))).andReturn();
    download.getAsyncResult();
    assertThat(download.getResponse().getContentAsByteArray()).isEqualTo(bytes);
  }

  @Test
  void refreshesCapturedMembershipWithoutEditingManualTickets(@Autowired MockMvc mvc,
      @Autowired BoardBaseService boards, @Autowired BoardTicketManager all) throws Exception {
    registerBoard("membership", "Delivery", true);
    final TicketGitRepoStorage store = all.forBoard(boards.find("membership").orElseThrow());
    final EngineChoice engine = new EngineChoice("codex", null, null);
    final String commit = "ab".repeat(20);
    final TicketDbo member = manualTicket(store, "Export filtered rows");
    testedMerge(store, member, commit);
    store.tickets().createTicket(new TicketDraft("Preview export", "", TicketPriority.MEDIUM,
        false, engine, engine));
    final TicketDbo release = store.tickets().createTicket(TicketDraft.release(
        new ReleaseCandidate(commit, "test", "main", "v1"), store.tickets().newDraftId(),
        Instant.now(), engine, engine));
    final String path = "/r/membership/";
    final String header = "X-Canai-Board-Revision";
    final MockHttpSession session = new MockHttpSession();
    final MvcResult initial = mvc.perform(get(path).session(session)).andExpect(status().isOk())
        .andReturn();
    assertThat(initial.getResponse().getContentAsString()).containsSubsequence(
            "id=\"candidate-filter\"", "class=\"segments\"", "role=\"radiogroup\"",
            "value=\"All\" checked", "value=\"RC\"", "value=\"Non-RC\"")
        .doesNotContain("In release candidate");

    final TicketId id = release.id();
    store.releases().start(id, release.version(), new MergeRefs("test", commit, "main",
        "b".repeat(40), Optional.of("v1")), commit::equals);
    final TicketDbo awaiting = store.tickets().saveTicket(store.tickets().find(id).orElseThrow()
        .toBuilder()
        .ticketSubState(Optional.of(TicketStatus.RUNNING.substate().AWAITING_ACCEPTANCE))
        .ready(false).build());
    final MvcResult started = mvc.perform(get(path).session(session).header(header,
        initial.getModelAndView().getModel().get("boardRevision"))).andExpect(status().isOk())
        .andReturn();
    assertThat(started.getResponse().getContentAsString())
        .contains("Open release candidate", "Included tickets (1)",
            "data-board-card=\"" + member.id() + "\"").containsOnlyOnce("In release candidate");
    final TicketDbo late = manualTicket(store, "Export column totals");
    testedMerge(store, late, "cd".repeat(20));
    final MvcResult updated = mvc.perform(get(path).session(session).header(header,
        started.getModelAndView().getModel().get("boardRevision"))).andExpect(status().isOk())
        .andReturn();
    assertThat(updated.getResponse().getContentAsString())
        .contains("data-reuse-card=\"" + member.id() + "\"",
            "data-board-card=\"" + late.id() + "\"")
        .doesNotContain("In release candidate");

    store.releases().decide(id, awaiting.version(), false, commit);
    store.tickets().saveTicket(store.tickets().find(id).orElseThrow().toBuilder()
        .status(TicketStatus.DONE).ticketSubState(Optional.empty()).ready(false).build());
    final MvcResult abandoned = mvc.perform(get(path).session(session).header(header,
        updated.getModelAndView().getModel().get("boardRevision"))).andExpect(status().isOk())
        .andReturn();
    assertThat(abandoned.getResponse().getContentAsString())
        .contains("data-board-card=\"" + member.id() + "\"",
            "data-reuse-card=\"" + late.id() + "\"")
        .doesNotContain("In release candidate", "Open release candidate");
    assertThat(store.tickets().find(member.id())).contains(member);
  }

  @Test
  void refreshesReleaseWarningsIndependentlyOfBlockers(@Autowired MockMvc mvc,
      @Autowired BoardBaseService boards, @Autowired BoardTicketManager all,
      @Autowired BoardSettingsManager settings) throws Exception {
    registerBoard("exports-review", "Exports", true, GITHUB);
    final BoardBaseDbo board = boards.find("exports-review").orElseThrow();
    settings.saveBoardSettings(board, BoardSettingsDbo.builder().testingBranch(Optional.of("test"))
        .build());
    final TicketGitRepoStorage store = all.forBoard(board);
    final String head = "ab".repeat(20);
    when(git.remoteBranchHead(board.gitPath(), Optional.empty(), "test"))
        .thenReturn(Optional.of(head));
    final TicketDbo ticket = manualTicket(store, "Export filtered rows");
    testedMerge(store, ticket, head);
    final UUID goal = store.goals().list(ticket.id(), false).getFirst().id();
    final String root = "/r/exports-review/";
    final String path = root + "tickets/release-candidate";
    final MvcResult page = mvc.perform(get(path + "/new")).andExpect(status().isOk()).andReturn();
    assertThat(page.getResponse().getContentAsString())
        .contains("Ready for RC warnings", "Manual testing is incomplete", ticket.title())
        .containsPattern("<button[^>]*class=\"secondary-action\"[^>]*>Save draft</button>")
        .containsPattern("<button[^>]*class=\"primary-action\"[^>]*>Start release</button>")
        .containsSubsequence("id=\"ticket-editor\"", ">Save draft</button>", "name=\"commitId\"",
            "name=\"tagName\"", ">Save draft</button>", ">Start release</button>", "</form>")
        .containsOnlyOnce(">Start release</button>")
        .doesNotContain("Resolve these tickets", "Ready for history")
        .doesNotContainPattern("<button[^>]*disabled[^>]*>Start release");
    final MvcResult saved = mvc.perform(releaseSubmit(page, path).param("commitId", head)
        .param("targetBranch", "main").param("tagName", "v1.2"))
        .andExpect(redirectedUrl(root)).andReturn();
    final TicketId id = new TicketId((String) saved.getFlashMap().get("registeredTicketId"));
    mvc.perform(get(root)).andExpect(content().string(containsString("Ready for RC warnings")));
    mvc.perform(get(path + "/review").param("candidate", "")).andExpect(status().isOk())
        .andExpect(content().string(containsString("data-blocked=\"false\"")))
        .andExpect(content().string(containsString("Manual testing is incomplete")));
    mvc.perform(get(root + "tickets/" + id))
        .andExpect(content().string(containsString("Manual testing is incomplete")));
    final String draft = mvc.perform(get(root)).andReturn().getResponse().getContentAsString();
    assertThat(draft).contains("Manual testing is incomplete", "Start release")
        .doesNotContain("Resolve these tickets")
        .doesNotContainPattern("<button[^>]*disabled[^>]*>Start release");
    store.releases().start(id, store.metadata(id).version(), new MergeRefs("test", head, "main",
        "b".repeat(40), Optional.of("v1.2")), head::equals);
    store.tickets().saveTicket(store.tickets().find(id).orElseThrow().toBuilder()
        .ticketSubState(Optional.of(TicketStatus.RUNNING.substate().AWAITING_ACCEPTANCE))
        .ready(false).build());
    final MockHttpSession session = new MockHttpSession();
    final MvcResult before = mvc.perform(get(root).session(session))
        .andExpect(content().string(containsString("Manual testing is incomplete"))).andReturn();
    assertThat(before.getResponse().getContentAsString()).contains("Open release candidate");
    assertThatThrownBy(() -> store.testResponses().record(ticket.id(), goal, 1, "Tester",
        TestResult.FAILED, "Empty file")).isInstanceOf(TicketOptimisticLockingException.class);
    final String candidate = root + "tickets/" + id + "/candidate";
    final MvcResult initial = mvc.perform(get(candidate)).andExpect(status().isOk())
        .andExpect(content().string(containsString("2 incomplete goals"))).andReturn();
    assertThat(initial.getResponse().getContentAsString()).containsSubsequence(
        GITHUB + "/tree/main\"", GITHUB + "/commit/" + head, "Release history");
    mvc.perform(withToken(post(candidate), initial).param("command", "FAIL")
        .param("version", Long.toString(store.metadata(id).version())).param("sequence", "0")
        .param("member", ticket.id().value()).param("goal", goal.toString())
        .param("comment", "Empty file")).andExpect(redirectedUrl(candidate));
    final String after = mvc.perform(get(candidate)).andExpect(status().isOk()).andReturn()
        .getResponse().getContentAsString();
    assertThat(after).contains("Empty file", "1 failed goal", "1 incomplete goal",
        "Rejection publishes the test report", "Approval publishes the test report")
        .containsSubsequence("secondary-action review-reject", ">Reject RC</button>",
            "primary-action", ">Approve RC</button>")
        .doesNotContainPattern("<button[^>]*disabled[^>]*>Approve RC")
        .containsSubsequence("role=\"radiogroup\" aria-labelledby=\"scope-label\"",
            "name=\"scope\" value=\"ALL\" checked>All", "name=\"scope\" value=\"AI\">AI only",
            "name=\"scope\" value=\"MANUAL\">Manual only");
    assertThatThrownBy(() -> store.tickets().saveTicket(ticket.toBuilder()
        .status(TicketStatus.RUNNING).ticketSubState(Optional.of(
            TicketStatus.RUNNING.substate().IMPLEMENTING)).build()))
        .isInstanceOf(TicketOptimisticLockingException.class);
  }

  @Test
  void allowsManualReleaseInputsAndRejectsStaleEdits(@Autowired MockMvc mvc,
      @Autowired BoardBaseService boards, @Autowired BoardTicketManager all,
      @Autowired BoardSettingsManager settings) throws Exception {
    registerBoard("release-edit", "Release edits", true);
    final BoardBaseDbo board = boards.find("release-edit").orElseThrow();
    settings.saveBoardSettings(board, BoardSettingsDbo.builder().testingBranch(Optional.of("qa"))
        .build());
    when(git.remoteBranchHead(board.gitPath(), Optional.empty(), "qa"))
        .thenThrow(new GitCheckoutException("Fixture remote unavailable"));
    final String path = "/r/release-edit/tickets/release-candidate";
    final MvcResult page = mvc.perform(get(path + "/new"))
        .andExpect(status().isOk())
        .andExpect(content().string(containsString("Enter the full commit ID."))).andReturn();
    mvc.perform(releaseSubmit(page, path).param("commitId", "HEAD")
            .param("targetBranch", "qa").param("tagName", "bad tag"))
        .andExpect(status().isBadRequest())
        .andExpect(content().string(containsString("Enter a full 40- or 64-character commit ID.")))
        .andExpect(content().string(containsString("different from the testing branch.")))
        .andExpect(content().string(containsString("Enter a valid Git tag name.")));

    final String commit = "42".repeat(20);
    final MvcResult saved = mvc.perform(releaseSubmit(page, path).param("commitId", commit)
            .param("targetBranch", "main").param("tagName", "v1.2"))
        .andExpect(redirectedUrl("/r/release-edit/")).andReturn();
    final TicketId id = new TicketId((String) saved.getFlashMap().get("registeredTicketId"));
    final String detail = "/r/release-edit/tickets/" + id;
    final MvcResult edit = mvc.perform(get(detail)).andExpect(status().isOk()).andReturn();
    assertThat(edit.getResponse().getContentAsString())
        .containsPattern("<button[^>]*class=\"primary-action\"[^>]*>Save changes</button>")
        .containsSubsequence("id=\"ticket-editor\"", ">Save changes</button>", "name=\"commitId\"",
            "name=\"tagName\"", ">Save changes</button>", "</form>")
        .doesNotContain(">Start release</button>", ">Save draft</button>");
    mvc.perform(withToken(post(detail + "/release-candidate/edit"), edit).param("version", "1")
            .param("commitId", commit).param("targetBranch", "stable").param("tagName", "v1.3"))
        .andExpect(redirectedUrl(detail));
    mvc.perform(withToken(post(detail + "/release-candidate/edit"), edit).param("version", "1")
            .param("commitId", commit).param("targetBranch", "other").param("tagName", "v1.4"))
        .andExpect(redirectedUrl(detail));
    mvc.perform(withToken(post(detail + "/edit"), edit).param("version", "2"))
        .andExpect(status().isNotFound());
    final TicketDbo changed = services(boards, all, board.id()).find(id).orElseThrow();
    assertThat(changed.version()).isEqualTo(2);
    assertThat(changed.releaseCandidate()).contains(new ReleaseCandidate(commit, "qa", "stable",
        "v1.3"));
  }

  @Test
  void savesEnginesCategoriesGoalsAndUploadsWithTheTicket(
      @Autowired MockMvc mvc, @Autowired BoardBaseService boards, @Autowired BoardTicketManager all,
      @Autowired BoardSettingsManager settings) throws Exception {
    registerBoard("choices", "Choices", true);
    final BoardBaseDbo board = boards.find("choices").orElseThrow();
    final Path memories = Files.createDirectories(
        boardsDirectory.resolve("choices/checkout/.canai/memories"));
    Files.writeString(memories.resolve("build.md"), "Build\nRun the tests.");
    settings.saveBoardSettings(board, BoardSettingsDbo.builder()
        .suggestedDesignEngine(Optional.of(
            new EngineChoice("codex", new AIModel("board-design"), AIEffort.MEDIUM)))
        .build());

    final MvcResult page = mvc.perform(get("/r/choices/tickets/new"))
        .andExpect(status().isOk())
        .andExpect(content().string(containsString("value=\"board-design\"")))
        .andExpect(content().string(containsString("enctype=\"multipart/form-data\"")))
        .andExpect(content().string(not(containsString("name=\"designEngine.configured\""))))
        .andExpect(content().string(containsString("value=\"Build\"")))
        .andReturn();
    mvc.perform(category(page, "choices").param("name", "  Release  notes  "))
        .andExpect(status().isOk())
        .andExpect(content().string("Release notes"));
    mvc.perform(category(page, "choices").param("name", "Build, UI"))
        .andExpect(status().isBadRequest());
    final TicketGitRepoStorage store = all.forBoard(board);
    assertThat(store.tickets().listActive()).isEmpty();
    final byte[] bytes = {0, 1, 2};
    final UUID guideId = UUID.randomUUID();
    final String reference = "${attachment:" + guideId + "}";
    final String firstGoal = "Keep the user's choices, including categories.\nVerify " + reference;
    final MvcResult saved = mvc.perform(withToken(multipart("/r/choices/tickets")
            .file(new MockMultipartFile("attachments", "guide.txt", "text/plain", bytes))
            .file(new MockMultipartFile("attachments", "GUIDE.TXT", null, new byte[0])), page)
            .param("title", "Prepare the release").param("priority", "EMERGENCY")
            .param("description", "Read " + reference)
            .param("attachmentIds", guideId.toString(), UUID.randomUUID().toString())
            .param("designEngine.harness", "codex").param("designEngine.model", "gpt-6.2-astra")
            .param("designEngine.effort", "HIGH")
            .param("implementationEngine.harness", "codex")
            .param("implementationEngine.model", "gpt-6.2-sol")
            .param("implementationEngine.effort", "LOW")
            .param("categoryIds", "Release notes", "Build", "Build")
            .param("goals", firstGoal, "", "Download the attachment."))
        .andExpect(redirectedUrl("/r/choices/"))
        .andReturn();
    final TicketId id = new TicketId((String) saved.getFlashMap().get("registeredTicketId"));
    final TicketDbo ticket = store.tickets().find(id).orElseThrow();
    assertThat(ticket.priority()).isEqualTo(TicketPriority.EMERGENCY);
    assertThat(ticket.text()).isEqualTo("Read " + reference);
    assertThat(ticket.suggestedDesignEngine())
        .isEqualTo(new EngineChoice("codex", new AIModel("gpt-6.2-astra"), AIEffort.HIGH));
    assertThat(ticket.suggestedImplementationEngine())
        .isEqualTo(new EngineChoice("codex", new AIModel("gpt-6.2-sol"), AIEffort.LOW));
    assertThat(store.categories().list(id)).extracting(TicketMemoryCategoryDbo::categoryId)
        .containsExactlyInAnyOrder("Build", "Release notes");
    assertThat(store.goals().list(id, false)).extracting(TicketTestableGoalDbo::text)
        .containsExactly(firstGoal, "Download the attachment.");
    assertThat(store.attachments().list(id)).extracting(TicketAttachmentDbo::storedFilename)
        .containsExactlyInAnyOrder("guide.txt", "GUIDE(2).TXT");
    final TicketAttachmentDbo attachment = store.attachments().list(id).stream()
        .filter(file -> file.storedFilename().equals("guide.txt")).findFirst().orElseThrow();
    assertThat(attachment.id()).isEqualTo(guideId);
    final ByteArrayOutputStream downloaded = new ByteArrayOutputStream();
    store.attachments().copyContent(id, attachment.id(), downloaded);
    assertThat(downloaded.toByteArray()).isEqualTo(bytes);

    store.tickets().saveTicket(ticket.toBuilder().status(TicketStatus.RUNNING).build());
    final String details = mvc.perform(get("/r/choices/tickets/" + id))
        .andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
    assertThat(details).containsSubsequence("Priority</dt>", ">Emergency</dd>", "Design</dt>",
        ">OpenAI Codex</dd>", ">gpt-6.2-astra</dd>", ">High</dd>", "Implementation</dt>",
        ">OpenAI Codex</dd>", ">gpt-6.2-sol</dd>", ">Low</dd>");
  }

  @Test
  void rejectsAReferenceWithoutItsAttachment(@Autowired MockMvc mvc) throws Exception {
    registerBoard("missing-file", "Missing file", true);
    final String goal = "Verify ${attachment:" + UUID.randomUUID() + "}";
    mvc.perform(submit("missing-file").param("title", "Keep the reference")
            .param("priority", "MEDIUM").param("goals", goal))
        .andExpect(status().isBadRequest())
        .andExpect(content().string(containsString(goal)))
        .andExpect(content().string(containsString("data-error-for=\"ticket-attachments\"")))
        .andExpect(content().string(containsString("Attach the referenced files")));
  }

  @Test
  void opensTicketsAndAppliesBoardActionsWithConflictFeedback(
      @Autowired MockMvc mvc, @Autowired BoardBaseService boards, @Autowired BoardTicketManager all)
      throws Exception {
    registerBoard("actions", "Actions", true);
    final TicketGitRepoStorage store = all.forBoard(boards.find("actions").orElseThrow());
    final TicketService tickets = store.tickets();
    final EngineChoice engine = new EngineChoice("codex", null, null);
    final TicketDbo ticket = tickets.createTicket(new TicketDraft("Original", "**Details**",
        TicketPriority.LOW, false, engine, engine));
    store.categories().add(ticket.id(), "Build", "System");
    final String path = "/r/actions/tickets/" + ticket.id().value();
    final MvcResult board = mvc.perform(get("/r/actions/"))
        .andExpect(status().isOk())
        .andExpect(content().string(containsString("href=\"" + path + "\"")))
        .andExpect(content().string(containsString("<li>Build</li>")))
        .andExpect(content().string(containsString("↑↑↑")))
        .andReturn();
    mvc.perform(get(path))
        .andExpect(status().isOk())
        .andExpect(content().string(matchesPattern(priorityOption("Low", "↑", true))))
        .andExpect(content().string(containsString("<strong>Details</strong>")));

    tickets.saveTicket(ticket.toBuilder().title("Edited concurrently").build());
    mvc.perform(action(board, path, "priority", ticket, "EMERGENCY"))
        .andExpect(redirectedUrl("/r/actions/"));
    final TicketDbo updated = tickets.find(ticket.id()).orElseThrow();
    assertThat(updated.title()).isEqualTo("Edited concurrently");
    assertThat(updated.priority()).isEqualTo(TicketPriority.EMERGENCY);
    assertThat(updated.version()).isEqualTo(3);
    mvc.perform(action(board, path, "ready", ticket, "true"))
        .andExpect(redirectedUrl("/r/actions/"));
    final TicketDbo ready = tickets.find(ticket.id()).orElseThrow();
    assertThat(ready.ready()).isTrue();
    mvc.perform(action(board, path, "ready", ready, "false").param("from", "detail"))
        .andExpect(redirectedUrl(path));
    assertThat(tickets.find(ticket.id()).orElseThrow().ready()).isFalse();

    final MvcResult conflict = mvc.perform(action(board, path, "priority", ticket, "HIGH"))
        .andExpect(redirectedUrl("/r/actions/"))
        .andReturn();
    mvc.perform(get("/r/actions/").flashAttrs(conflict.getFlashMap()))
        .andExpect(content().string(containsString("The ticket changed before your update")));
    assertThat(tickets.find(ticket.id()).orElseThrow().priority())
        .isEqualTo(TicketPriority.EMERGENCY);

    final TicketDbo before = tickets.find(ticket.id()).orElseThrow();
    final TicketDbo running = tickets.saveTicket(before.toBuilder().status(TicketStatus.RUNNING)
        .ticketSubState(Optional.of(TicketStatus.RUNNING.substate().DESIGNING)).build());
    final MvcResult unavailable = mvc.perform(action(board, path, "ready", before, "true"))
        .andReturn();
    assertThat(unavailable.getFlashMap().get("ticketActionError")).isNotNull();
    assertThat(tickets.find(ticket.id())).contains(running);
    final TicketDbo testing = tickets.saveTicket(running.toBuilder().status(TicketStatus.TEST)
        .ticketSubState(Optional.empty()).build());
    mvc.perform(action(board, path, "ready", testing, "true"))
        .andExpect(flash().attributeExists("ticketActionError"));
    assertThat(tickets.find(ticket.id())).contains(testing);
  }

  @Test
  void pollsCheckoutAttentionAndRevalidatesRefreshWithoutEditingTheTicket(@Autowired MockMvc mvc,
      @Autowired LiveViews views,
      @Autowired BoardBaseService boards, @Autowired BoardTicketManager all,
      @Autowired BoardSettingsManager settings, @Autowired DependencyGate dependencies)
      throws Exception {
    registerBoard("checkout", "Development", true, GITHUB);
    final BoardBaseDbo board = boards.find("checkout").orElseThrow();
    settings.saveBoardSettings(board, BoardSettingsDbo.builder()
        .testingBranch(Optional.of("test")).build());
    final TicketGitRepoStorage store = all.forBoard(board);
    final EngineChoice engine = new EngineChoice("codex", null, null);
    final TicketDraft draft = new TicketDraft("Update keyboard shortcuts", "",
        TicketPriority.MEDIUM, true, engine, engine);
    final TicketDbo prerequisite = store.tickets().createTicket(draft);
    final String before = "a".repeat(40);
    final String tip = "b".repeat(40);
    final MergeRefs refs = new MergeRefs("feature", tip, "test", before, Optional.empty());
    store.beginManualTest(store.beginIntegration(prerequisite.toBuilder()
        .status(TicketStatus.RUNNING)
        .ticketSubState(Optional.of(TicketStatus.RUNNING.substate().MERGING)).build(),
        new TicketMergeDbo(prerequisite.id(), TicketMergeDbo.key(prerequisite.id()), tip,
            Optional.of(refs), Optional.of(tip))));
    final TicketDbo child = store.register(draft.toBuilder().title("Document keyboard shortcuts")
        .build(), List.of(), List.of(), List.of(), "Tester", List.of(), Optional.empty(),
        List.of(prerequisite.id()));
    final TicketDbo running = store.tickets().saveTicket(child.toBuilder()
        .status(TicketStatus.RUNNING)
        .ticketSubState(Optional.of(TicketStatus.RUNNING.substate().IMPLEMENTING)).build());
    when(sync.refresh(any(), any(), eq("test")))
        .thenReturn(new GitBranchSync.Heads(Optional.of(tip)));
    when(merges.testing(any(), eq(tip), eq(before), eq(tip)))
        .thenThrow(new GitCheckoutException("Cannot verify prerequisite"));
    when(workspace.pins(any(), any(), any(), any()))
        .thenReturn(List.of(new GitTicketWorkspace.Pin(runtime, before)));
    when(merges.inspect(any(), any(), any(), any())).thenReturn(GitMerges.Membership.OUTDATED);

    final String boardPath = "/r/checkout/";
    final String detail = boardPath + "tickets/" + child.id();
    final String header = "X-Canai-Board-Revision";
    final MockHttpSession session = new MockHttpSession();
    mvc.perform(get(boardPath).session(session))
        .andExpect(content().string(containsString("Needs input (0)")));
    dependencies.verifyForDisplay(board, store);
    final LiveView counts = views.subscribe("nav:all", "");
    final LiveView live = views.subscribe("board:checkout", "");
    assertThat(counts.read().orElseThrow().toString())
        .contains("checkout=BoardCounts[ready=0, unready=0, running=0, input=1",
            "dependencies={" + child.id() + "=Needs input");
    assertThat(live.read().orElseThrow().toString()).contains("Needs input (1)");
    final MvcResult inconclusive = mvc.perform(get(boardPath).session(session))
        .andExpect(content().string(containsString("Needs input (1)")))
        .andExpect(content().string(containsString("testing verification inconclusive")))
        .andExpect(content().string(containsString(prerequisite.id().value()))).andReturn();
    doReturn(GitMerges.Membership.RETAINED).when(merges)
        .testing(any(), eq(tip), eq(before), eq(tip));
    dependencies.verifyForDisplay(board, store);
    assertThat(counts.read().orElseThrow().toString()).contains("running=1, input=0");
    assertThat(live.read().orElseThrow().toString()).contains("Needs input (0)");
    final MvcResult automatic = mvc.perform(get(boardPath).session(session).header(header,
            inconclusive.getModelAndView().getModel().get("boardRevision")))
        .andExpect(content().string(containsString("Needs input (0)")))
        .andExpect(content().string(containsString("Automatic refresh available"))).andReturn();
    final TicketRefreshDbo attempt = store.refreshes().reserve(running.metadata(), true,
        prerequisite.id() + "=" + tip, tip);
    store.refreshes().fail(attempt, Outcome.FAILED);
    dependencies.verifyForDisplay(board, store);
    final MvcResult blocked = mvc.perform(get(boardPath).session(session).header(header,
            automatic.getModelAndView().getModel().get("boardRevision")))
        .andExpect(content().string(containsString("Needs input (1)")))
        .andExpect(content().string(containsString("Automatic refresh already attempted.")))
        .andExpect(content().string(containsString("Refresh from testing</button>")))
        .andExpect(content().string(not(containsString("Waiting for implementation")))).andReturn();
    final Object revision = blocked.getModelAndView().getModel().get("boardRevision");
    mvc.perform(get(boardPath).session(session).header(header, revision))
        .andExpect(status().isNoContent());
    assertThat(counts.read().orElseThrow().toString()).contains("running=0, input=1");
    assertThat(live.read().orElseThrow().toString()).contains("Needs input (1)");
    when(workers.activeTickets(board.id())).thenReturn(Set.of(child.id()));
    assertThat(counts.read().orElseThrow().toString()).contains("running=1, input=0");
    assertThat(live.read().orElseThrow().toString()).contains("Running: 1");
    mvc.perform(get(boardPath).session(session).header(header, revision))
        .andExpect(content().string(containsString("Needs input (0)")))
        .andExpect(content().string(containsString("Running: 1")))
        .andExpect(content().string(not(containsString("Refresh from testing</button>"))));
    when(workers.activeTickets(board.id())).thenReturn(Set.of());
    final MvcResult page = mvc.perform(get(detail)).andExpect(content().string(
        containsString("Checkout predates " + prerequisite.id())))
        .andExpect(content().string(containsString("Refresh failed."))).andReturn();
    final String html = page.getResponse().getContentAsString();
    final Matcher refresh = Pattern.compile("name=\"revision\" value=\"([^\"]+)\"").matcher(html);
    assertThat(refresh.find()).isTrue();
    when(workspace.refreshBlocker(any())).thenReturn(Optional.of("Commit outstanding changes."));
    final MvcResult rejected = mvc.perform(withToken(post(detail + "/refresh"), page)
            .param("version", Long.toString(running.version())).param("revision", refresh.group(1)))
        .andExpect(redirectedUrl(detail)).andReturn();
    assertThat(rejected.getFlashMap().get("ticketActionError")).isNotNull();
    dependencies.verifyForDisplay(board, store);
    mvc.perform(get(boardPath).session(session).header(header, revision))
        .andExpect(content().string(containsString("Commit outstanding changes.")))
        .andExpect(content().string(not(containsString("Refresh from testing</button>"))));
    when(merges.inspect(any(), any(), any(), any())).thenReturn(GitMerges.Membership.RETAINED);
    dependencies.verifyForDisplay(board, store);
    mvc.perform(get(boardPath).session(session).header(header, revision))
        .andExpect(content().string(containsString("Needs input (0)")))
        .andExpect(content().string(containsString("Waiting for implementation")));
    assertThat(store.metadata(child.id())).isEqualTo(running.metadata());
    assertThat(store.refreshes().history(child.id())).hasSize(1);

    final DependencyReviewDbo approval = new DependencyReviewDbo(child.id(), UUID.randomUUID(),
        running.version(), store.timeLog().now(), DependencyReviewDbo.Choice.APPROVE,
        prerequisite.id(), before, tip, tip, tip, "Shortcuts.kt", "+class KeyboardCommands",
        "Moved to Keyboard");
    new ChildRecords<>(store.merges().board(), new TicketDocuments().dependencyReviews())
        .create(child.id(), () -> approval);
    all.refresh(board);
    dependencies.verifyForDisplay(board, store);
    mvc.perform(get(boardPath).session(session))
        .andExpect(content().string(containsString("Waiting for implementation")))
        .andExpect(content().string(not(containsString("Review prerequisite"))));
    final MvcResult history = mvc.perform(get(detail))
        .andExpect(content().string(containsString("Prerequisite reviews (1)")))
        .andExpect(content().string(containsString(GITHUB + "/commit/" + before)))
        .andExpect(content().string(containsString("Moved to Keyboard")))
        .andExpect(content().string(containsString("+class KeyboardCommands")))
        .andExpect(content().string(not(containsString("Approve changes and continue"))))
        .andExpect(content().string(not(containsString("Return to implementation"))))
        .andExpect(content().string(not(containsString("/dependency-review")))).andReturn();
    mvc.perform(withToken(post(detail + "/dependency-review"), history)
            .param("version", Long.toString(running.version()))
            .param("revision", UUID.randomUUID().toString())
            .param("choice", "APPROVE").param("feedback", "Old form"))
        .andExpect(status().is4xxClientError());
    assertThat(store.reviews().history(child.id())).containsExactly(approval);

    doReturn(GitMerges.Membership.MISSING).when(merges).testing(any(), any(), any(), eq(tip));
    dependencies.verifyForDisplay(board, store);
    final MvcResult missing = mvc.perform(get(boardPath).session(session))
        .andExpect(content().string(containsString("missing the verified commit"))).andReturn();
    doReturn(GitMerges.Membership.RETAINED).when(merges).testing(any(), any(), any(), eq(tip));
    dependencies.verifyForDisplay(board, store);
    mvc.perform(get(boardPath).session(session).header(header,
            missing.getModelAndView().getModel().get("boardRevision")))
        .andExpect(content().string(containsString("Waiting for implementation")))
        .andExpect(content().string(not(containsString("missing the verified commit"))));
    assertThat(store.metadata(child.id())).isEqualTo(running.metadata());
  }

  @Test
  void followUpUsesOnlyThePublishedIterationAndSavesMutualReferences(
      @Autowired MockMvc mvc, @Autowired BoardBaseService boards, @Autowired BoardTicketManager all)
      throws Exception {
    registerBoard("follow", "Follow", true);
    final BoardBaseDbo board = boards.find("follow").orElseThrow();
    final TicketGitRepoStorage store = all.forBoard(board);
    final EngineChoice engine = new EngineChoice("codex", null, null);
    final TicketDraft draft = new TicketDraft("Original title", "Obsolete requirements",
        TicketPriority.HIGH, false, engine, engine);
    final TicketDbo first = store.register(draft, List.of(), List.of("Old goal"), List.of(), "Sam");
    final TicketId key = first.id();
    store.addHumanComment(key, first.version(), "Sam", "Old comment", List.of());
    store.attachments().add(key, "Sam", "original.txt", "text/plain",
        new ByteArrayInputStream(new byte[]{1}));
    final String hash = "a1".repeat(20);
    final MergeRefs refs = new MergeRefs("feature", "b".repeat(40), "test", "c".repeat(40),
        Optional.empty());
    final TicketDbo testing = store.beginManualTest(store.beginIntegration(first.toBuilder()
        .status(TicketStatus.RUNNING)
        .ticketSubState(Optional.of(TicketStatus.RUNNING.substate().MERGING)).build(),
        new TicketMergeDbo(key, TicketMergeDbo.key(key), refs.source(), Optional.of(refs),
            Optional.of(hash))));
    final TicketDbo done = store.tickets().saveTicket(testing.toBuilder()
        .status(TicketStatus.DONE).build());
    final TicketId second = store.tickets().saveTicket(store.tickets().createTicket(draft)
        .toBuilder().title("No changes").status(TicketStatus.DONE).build()).id();
    final String path = "/r/follow/tickets/";
    mvc.perform(get(path + key)).andExpect(content().string(containsString("Create follow-up")));
    final MvcResult blank = mvc.perform(get(path + "new").param("followUp", second.value()))
        .andExpect(status().isOk()).andReturn();
    final TicketRegistrationForm empty = (TicketRegistrationForm) blank.getModelAndView()
        .getModel().get("form");
    assertThat(empty.description()).isEmpty();
    assertThat(empty.see()).containsExactly(second.value());
    final MvcResult page = mvc.perform(get(path + "new").param("followUp", key.value()))
        .andExpect(status().isOk()).andReturn();
    final TicketRegistrationForm form = (TicketRegistrationForm) page.getModelAndView()
        .getModel().get("form");
    assertThat(form.title()).isEmpty();
    assertThat(form.description()).isEqualTo("Follow-up to commit " + hash + ".");
    assertThat(form.see()).containsExactly(key.value());
    assertThat(form.dependsOn()).isEmpty();
    assertThat(page.getResponse().getContentAsString()).contains("Original title", "name=\"see\"")
        .doesNotContain("Obsolete requirements", "Old comment", "original.txt", "Old goal");
    final MvcResult saved = mvc.perform(submit(page, "follow").param("title", "New request")
        .param("description", "New requirements").param("priority", "MEDIUM")
        .param("designEngine.harness", "codex").param("implementationEngine.harness", "codex")
        .param("see", key.value(), second.value())).andExpect(redirectedUrl("/r/follow/"))
        .andReturn();
    final TicketId id = new TicketId((String) saved.getFlashMap().get("registeredTicketId"));
    assertThat(store.children(id).goals()).isEmpty();
    assertThat(store.children(id).attachments()).isEmpty();
    assertThat(store.prompts().history(id)).isEmpty();
    assertThat(store.description(id)).isEqualTo("New requirements");
    all.refresh(board);
    for (final TicketId original : List.of(key, second)) {
      mvc.perform(get(path + original)).andExpect(content().string(containsString(
          "href=\"" + path + id + "\">" + id + " · New request</a>")));
      assertThat(store.metadata(original).status()).isEqualTo(TicketStatus.DONE);
    }
    mvc.perform(get(path + id)).andExpect(content().string(containsString(
        "href=\"" + path + key + "\">" + key + " · Original title</a>")));
    final MvcResult edit = mvc.perform(get(path + key + "/see")).andExpect(status().isOk())
        .andReturn();
    mvc.perform(withToken(post(path + key + "/see"), edit).param("originalSee", id.value()))
        .andExpect(redirectedUrl(path + key));
    assertThat(store.references().list(id)).containsExactly(second);
    assertThat(store.references().list(key)).isEmpty();
    assertThat(store.tickets().find(key)).contains(done);
    final MvcResult editor = mvc.perform(get(path + id)).andReturn();
    mvc.perform(edit(post(path + id + "/edit"), editor, store.metadata(id).version())
        .param("originalSee", second.value())).andExpect(redirectedUrl(path + id));
    assertThat(store.references().list(second)).isEmpty();
    assertThat(store.references().list(id)).isEmpty();
    mvc.perform(get(path + "new").param("followUp", id.value())).andExpect(status().isNotFound());
  }

  @Test
  void showsAllOutstandingPrerequisitesAndKeepsReadyWhenLinksChange(
      @Autowired MockMvc mvc, @Autowired BoardBaseService boards, @Autowired BoardTicketManager all)
      throws Exception {
    registerBoard("links", "Links", true);
    final BoardBaseDbo board = boards.find("links").orElseThrow();
    final TicketGitRepoStorage store = all.forBoard(board);
    final EngineChoice engine = new EngineChoice("codex", null, null);
    final TicketDraft draft = new TicketDraft("First", "", TicketPriority.LOW, false,
        engine, engine);
    final TicketDbo first = store.tickets().createTicket(draft);
    final TicketId second = store.tickets().createTicket(draft.toBuilder().title("Second")
        .build()).id();
    final String path = "/r/links/tickets/";
    final MvcResult page = mvc.perform(get(path + "new"))
        .andExpect(content().string(containsString("Find by ticket ID or title"))).andReturn();
    final MvcResult saved = mvc.perform(submit(page, "links").param("title", "Join")
        .param("description", "Keep this prose").param("priority", "HIGH")
        .param("ready", "true").param("skipDesign", "true")
        .param("designEngine.harness", "codex").param("implementationEngine.harness", "codex")
        .param("dependsOn", first.id().value(), second.value()))
        .andExpect(redirectedUrl("/r/links/")).andReturn();
    final TicketId id = new TicketId((String) saved.getFlashMap().get("registeredTicketId"));
    store.tickets().saveTicket(first.toBuilder().title("Renamed").build());
    all.refresh(board);
    assertThat(store.dependencies().list(id)).containsExactlyInAnyOrder(first.id(), second);
    assertThat(store.metadata(id).status()).isEqualTo(TicketStatus.TODO);
    assertThat(store.metadata(id).ready()).isTrue();
    assertThat(store.description(id)).isEqualTo("Keep this prose");
    final String html = mvc.perform(get("/r/links/")).andExpect(status().isOk())
        .andReturn().getResponse().getContentAsString();
    assertThat(html).contains("data-filter-dependencies=\""
        + String.join(" ", store.dependencies().list(id).stream().map(TicketId::value).toList())
        + "\"");
    final String blockers = html.substring(html.indexOf("ticket-blockers")).split("</ul>")[0];
    assertThat(blockers).contains("href=\"" + path + first.id() + "\">Renamed",
        "href=\"" + path + second + "\">Second", "wait for a verified testing merge");
    final MvcResult current = mvc.perform(get(path + id)).andReturn();
    mvc.perform(edit(post(path + id + "/edit"), current, store.metadata(id).version())
        .param("ready", "true").param("dependsOn", second.value()))
        .andExpect(redirectedUrl(path + id));
    assertThat(store.dependencies().list(id)).containsExactly(second);
    assertThat(store.metadata(id).ready()).isTrue();

    final TicketDbo dependent = store.tickets().saveTicket(store.tickets().find(id).orElseThrow()
        .toBuilder().status(TicketStatus.RUNNING)
        .ticketSubState(Optional.of(TicketStatus.RUNNING.substate().IMPLEMENTING)).build());
    final TicketDbo parent = store.tickets().saveTicket(store.tickets().find(second).orElseThrow()
        .toBuilder().status(TicketStatus.RUNNING)
        .ticketSubState(Optional.of(TicketStatus.RUNNING.substate().DESIGNING)).ready(false)
        .build());
    final MockHttpSession session = new MockHttpSession();
    final MvcResult waiting = mvc.perform(get("/r/links/").session(session))
        .andExpect(content().string(containsString("data-filter-dependencies=\"" + second + "\"")))
        .andExpect(content().string(containsString("Waiting for prerequisite")))
        .andExpect(content().string(containsString("Needs input (0)"))).andReturn();
    store.input().request(second, parent.version(), "Choose a shortcut");
    mvc.perform(get("/r/links/").session(session).header("X-Canai-Board-Revision",
            waiting.getModelAndView().getModel().get("boardRevision")))
        .andExpect(content().string(containsString("Needs input (2)")))
        .andExpect(content().string(containsString("Retry failed (0)")))
        .andExpect(content().string(containsString("answer the interview")))
        .andExpect(content().string(containsString("Review dependency")));
    assertThat(store.metadata(id)).isEqualTo(dependent.metadata());
  }

  @Test
  void editsTodoThroughTheSharedFormAndProtectsTicketsOutsideTodo(
      @Autowired MockMvc mvc, @Autowired BoardBaseService boards, @Autowired BoardTicketManager all)
      throws Exception {
    registerBoard("editor", "Editor", true);
    final TicketGitRepoStorage store = all.forBoard(boards.find("editor").orElseThrow());
    final EngineChoice engine = new EngineChoice("codex", null, null);
    final TicketDbo original = store.tickets().createTicket(new TicketDraft("Original", "**Draft**",
        TicketPriority.LOW, false, engine, engine));
    final TicketId id = original.id();
    final TicketTestableGoalDbo goal = store.goals().add(id, 0, "System", "Original goal");
    store.categories().add(id, "Old category", "System");
    final TicketAttachmentDbo keep = store.attachments().add(id, "System", "keep.txt", "text/plain",
        new ByteArrayInputStream(new byte[]{1}));
    store.attachments().add(id, "System", "remove.txt", "text/plain",
        new ByteArrayInputStream(new byte[]{2}));
    final TicketId foundation = store.tickets().createTicket(new TicketDraft("Foundation", "",
        TicketPriority.LOW, false, engine, engine)).id();
    final String path = "/r/editor/tickets/" + id.value();
    final MvcResult page = mvc.perform(get(path)).andExpect(status().isOk())
        .andExpect(content().string(containsString("canai/" + id.value() + "_")))
        .andExpect(content().string(containsString("Original goal"))).andReturn();
    assertThat(page.getResponse().getContentAsString())
        .containsSubsequence("id=\"ticket-editor\"", ">Save changes</button>",
            "id=\"ticket-title\"", "name=\"ready\"", ">Save changes</button>",
            "id=\"ticket-rewrite\"", "</form>")
        .containsOnlyOnce("id=\"ticket-rewrite\"").doesNotContain(">Register ticket</button>");
    assertThat(page.getResponse().getContentAsString()).containsSubsequence(
        "data-markdown-toolbar", "aria-controls=\"ticket-description-preview\"",
        "id=\"ticket-description\"", "name=\"description\"", "**Draft**</textarea>",
        "id=\"ticket-description-preview\"", "<strong>Draft</strong>", "/markdown-editor.js");
    final MockHttpServletRequestBuilder save = multipart(path + "/edit")
        .file(new MockMultipartFile("attachments", "new.txt", null, new byte[]{3}));
    mvc.perform(edit(save, page, original.version())
            .param("dependsOn", foundation.value())
            .param("branchSuffix", "editor_2").param("skipDesign", "true")
            .param("retainedAttachments", keep.id().toString())
            .param("goals", "Updated goal", "New goal").param("goalIds", goal.id().toString(), ""))
        .andExpect(redirectedUrl(path));

    final TicketDbo updated = store.tickets().find(id).orElseThrow();
    assertThat(store.dependencies().list(id)).containsExactly(foundation);
    assertThat(updated.skipDesign()).isTrue();
    assertThat(updated.title()).isEqualTo("Edited title");
    assertThat(updated.branchName()).isEqualTo("canai/" + id.value() + "_editor_2");
    assertThat(updated.version()).isEqualTo(original.version() + 1);
    assertThat(store.categories().list(id)).isEmpty();
    assertThat(store.goals().list(id, false)).extracting(TicketTestableGoalDbo::text)
        .containsExactly("Updated goal", "New goal");
    assertThat(store.goals().list(id, false).getFirst().id()).isEqualTo(goal.id());
    assertThat(store.attachments().list(id)).extracting(TicketAttachmentDbo::storedFilename)
        .containsExactlyInAnyOrder("keep.txt", "new.txt");
    assertThat(store.attachments().find(id, keep.id())).contains(keep);

    final MvcResult current = mvc.perform(get(path))
        .andExpect(content().string(containsString("Depends on")))
        .andExpect(content().string(containsString("/r/editor/tickets/" + foundation)))
        .andExpect(content().string(containsString("wait for a verified testing merge")))
        .andExpect(content().string(matchesPattern("(?s).*name=\"skipDesign\"[^>]*checked.*")))
        .andReturn();
    store.goals().edit(id, goal.id(), 0, "Changed independently");
    final MvcResult stale = mvc.perform(edit(post(path + "/edit"), current, updated.version()))
        .andReturn();
    assertThat(stale.getFlashMap().get("ticketActionError")).isNotNull();
    assertThat(store.goals().find(id, goal.id()).orElseThrow().text())
        .isEqualTo("Changed independently");

    final TicketDbo running = store.tickets().saveTicket(updated.toBuilder()
        .status(TicketStatus.RUNNING).build());
    final MvcResult protectedPage = mvc.perform(get(path)).andExpect(status().isOk())
        .andExpect(content().string(containsString("Read-only")))
        .andExpect(content().string(containsString("ticket-editor-readonly")))
        .andExpect(content().string(containsString("value=\"" + updated.branchName() + "\"")))
        .andExpect(content().string(containsString("ticket-editor-fields\" disabled")))
        .andExpect(content().string(not(containsString("Save changes")))).andReturn();
    assertThat(protectedPage.getResponse().getContentAsString())
        .containsOnlyOnce("data-markdown-toolbar")
        .containsSubsequence("id=\"ticket-comments\"", "data-markdown-toolbar",
            "id=\"ticket-comment\"", "id=\"ticket-panel\"")
        .containsSubsequence("Ticket type</dt>", ">Implementation</span>", "Priority</dt>",
            ">High</dd>", "Card color</dt>", ">Automatic</span>", "Design</dt>",
            "Model</dt>", ">Tool default</dd>", "Effort</dt>", ">Tool default</dd>",
            "Implementation</dt>")
        .doesNotContain("Permitted access</dt>", "id=\"ticket-type\"", "id=\"ticket-priority\"",
            "id=\"card-color\"", "name=\"designEngine.harness\"", "name=\"implementationEngine.model\"",
            "id=\"harness-model-options\"");
    final MvcResult blocked = mvc.perform(edit(post(path + "/edit"), protectedPage,
        running.version())).andReturn();
    assertThat(blocked.getFlashMap().get("ticketActionError")).isNotNull();
    assertThat(store.tickets().find(id)).contains(running);
  }

  @Test
  void preservesAnExistingLongBranchNameUntilItIsCleared(
      @Autowired MockMvc mvc, @Autowired BoardBaseService boards, @Autowired BoardTicketManager all)
      throws Exception {
    registerBoard("branches", "Branches", true);
    final TicketService tickets = services(boards, all, "branches");
    final EngineChoice engine = new EngineChoice("codex", null, null);
    final TicketDbo initial = tickets.createTicket(new TicketDraft("Branch editing", "",
        TicketPriority.LOW, false, engine, engine, "initial"));
    final String suffix = "x".repeat(51);
    final TicketDbo original = initial.toBuilder()
        .branchName("canai/" + initial.id() + "_" + suffix).build();
    final Path metadata = boardsDirectory.resolve("branches/board/.canai/tickets")
        .resolve(original.id().value()).resolve("ticket.yml");
    EventFixture.at(metadata).write(TicketYaml.bytes(original.metadata()));
    all.refresh(boards.find("branches").orElseThrow());
    final String path = "/r/branches/tickets/" + original.id();
    final MvcResult page = mvc.perform(get(path)).andExpect(status().isOk())
        .andExpect(content().string(containsString("value=\"" + suffix + "\""))).andReturn();
    mvc.perform(edit(post(path + "/edit"), page, original.version())
            .param("branchSuffix", "canai/CA-260519-ABC234_forged"))
        .andExpect(status().isBadRequest())
        .andExpect(content().string(containsString("id=\"ticket-branch-error\"")));
    mvc.perform(edit(post(path + "/edit"), page, original.version())
            .param("branchSuffix", "y".repeat(51)))
        .andExpect(status().isBadRequest())
        .andExpect(content().string(containsString("Use up to 50 lowercase letters")));
    assertThat(tickets.find(original.id())).contains(original);
    mvc.perform(edit(post(path + "/edit"), page, original.version()).param("branchSuffix", suffix))
        .andExpect(redirectedUrl(path));
    final TicketDbo edited = tickets.find(original.id()).orElseThrow();
    assertThat(edited.title()).isEqualTo("Edited title");
    assertThat(edited.branchName()).isEqualTo(original.branchName());
    final MvcResult updatedPage = mvc.perform(get(path)).andExpect(status().isOk()).andReturn();
    mvc.perform(edit(post(path + "/edit"), updatedPage, edited.version()).param("branchSuffix", ""))
        .andExpect(redirectedUrl(path));
    assertThat(tickets.find(original.id()).orElseThrow().branchName()).isEmpty();
  }

  @Test
  void refreshesWorkerCountsAndOrdersActiveCardsBeforeQueuedWork(@Autowired MockMvc mvc,
      @Autowired BoardBaseService boards, @Autowired BoardTicketManager all) throws Exception {
    registerBoard("queue", "Queue", true);
    final TicketGitRepoStorage store = all.forBoard(boards.find("queue").orElseThrow());
    final EngineChoice engine = new EngineChoice("codex", null, null);
    final List<TicketDbo> tickets = new ArrayList<>();
    for (int index = 0; index < 5; index++) {
      final TicketDbo draft = store.tickets().createTicket(new TicketDraft("Work " + index, "",
          TicketPriority.MEDIUM, true, engine, engine));
      final TicketDbo design = store.tickets().saveTicket(draft.toBuilder()
          .status(TicketStatus.RUNNING)
          .ticketSubState(Optional.of(TicketStatus.RUNNING.substate().DESIGNING)).build());
      tickets.add(store.finishDesign(design, "Plan"));
    }
    final TicketDbo first = tickets.getFirst();
    final TicketDbo second = tickets.get(1);
    when(workers.activeTickets("queue")).thenReturn(Set.of(first.id()));
    when(progress.forBoard("queue")).thenReturn(Map.of(second.id().value(),
        new TicketProgress.Estimate(PromptType.IMPLEMENTATION, 45, null, STEP_START_MS)));
    for (int refresh = 0; refresh < 2; refresh++) {
      final String html = mvc.perform(get("/r/queue/")).andExpect(status().isOk())
          .andReturn().getResponse().getContentAsString();
      assertThat(html).containsOnlyOnce("Running: 1 · Queued: 4")
          .contains("<h2 id=\"running-title\">Running (5)</h2>")
          .containsSubsequence("Work 0", "<span>Implementing</span>", TICKET_PROGRESS,
              "Waiting for implementation")
          .containsOnlyOnce(TICKET_PROGRESS).containsOnlyOnce("ticket-card-progress")
          .doesNotContain("Estimated 45%", "data-step-elapsed");
      assertThat(Pattern.compile("Waiting for implementation").matcher(html).results().count())
          .isEqualTo(4);
    }
    store.tickets().saveTicket(first.toBuilder().status(TicketStatus.TEST)
        .ready(false).ticketSubState(Optional.empty()).build());
    when(workers.activeTickets("queue")).thenReturn(Set.of(second.id()));
    final String next = mvc.perform(get("/r/queue/")).andReturn()
        .getResponse().getContentAsString();
    assertThat(next).containsOnlyOnce("Running: 1 · Queued: 3")
        .contains("<h2 id=\"running-title\">Running (4)</h2>")
        .containsOnlyOnce("data-step-elapsed").doesNotContain("data-activity-start-ms")
        .containsSubsequence("Work 1", "Estimated 45%", "Waiting for implementation");
    when(workers.activeTickets("queue")).thenReturn(Set.of(second.id(), tickets.get(2).id()));
    mvc.perform(get("/r/queue/"))
        .andExpect(content().string(containsString("Running: 2 · Queued: 2")));
    assertThat(store.metadata(second.id())).isEqualTo(second.metadata());
  }

  @Test
  void queuesIntegrationAndCleanupButKeepsInterviewsSeparate(@Autowired MockMvc mvc,
      @Autowired BoardBaseService boards, @Autowired BoardTicketManager all) throws Exception {
    registerBoard("jobs", "Jobs", true);
    final TicketGitRepoStorage store = all.forBoard(boards.find("jobs").orElseThrow());
    final EngineChoice engine = new EngineChoice("codex", null, null);
    final TicketStatus.Running.Substates steps = TicketStatus.RUNNING.substate();
    for (final TicketStatus.Running.Step step : List.of(steps.MERGING, steps.REVERTING,
        steps.DESIGNING)) {
      final TicketDbo draft = store.tickets().createTicket(new TicketDraft(step.name(), "",
          TicketPriority.MEDIUM, true, engine, engine));
      final TicketDbo ticket = store.tickets().saveTicket(draft.toBuilder()
          .status(TicketStatus.RUNNING).ticketSubState(Optional.of(step)).build());
      if (step == steps.DESIGNING) {
        final TicketInputDbo round = store.input().request(ticket.id(), ticket.version(), "Where?");
        mvc.perform(get("/r/jobs/"))
            .andExpect(content().string(containsString("Running: 0 · Queued: 2")))
            .andExpect(content().string(containsString("Needs input (1)")));
        store.cancellations().request(ticket.id(), round.ticketVersion(), round.id(), "User");
      }
    }
    mvc.perform(get("/r/jobs/")).andExpect(status().isOk())
        .andExpect(content().string(containsString("Running: 0 · Queued: 3")))
        .andExpect(content().string(containsString("Merge recovery")))
        .andExpect(content().string(containsString("Waiting for revert")))
        .andExpect(content().string(containsString("Waiting for cleanup")))
        .andExpect(content().string(not(containsString(TICKET_PROGRESS))));
  }

  @Test
  void movesRunningTicketsWithTheirProgressOnlyOnTheConfiguredBoard(@Autowired MockMvc mvc,
      @Autowired BoardBaseService boards, @Autowired BoardTicketManager all,
      @Autowired BoardSettingsManager settings) throws Exception {
    registerBoard("layout", "Layout", true);
    registerBoard("unchanged", "Unchanged", true);
    final BoardBaseDbo board = boards.find("layout").orElseThrow();
    final TicketGitRepoStorage store = all.forBoard(board);
    final TicketService tickets = store.tickets();
    final EngineChoice engine = new EngineChoice("codex", null, null);
    final TicketDbo initial = tickets.createTicket(new TicketDraft("Update layout", "",
        TicketPriority.MEDIUM, false, engine, engine));
    final TicketDbo running = tickets.saveTicket(initial.toBuilder().status(TicketStatus.RUNNING)
        .ticketSubState(Optional.of(TicketStatus.RUNNING.substate().IMPLEMENTING)).build());
    final TicketDbo waiting = tickets.createTicket(new TicketDraft("Waiting for input", "",
        TicketPriority.MEDIUM, true, engine, engine));
    final TicketDbo designing = tickets.saveTicket(waiting.toBuilder().status(TicketStatus.RUNNING)
        .ticketSubState(Optional.of(TicketStatus.RUNNING.substate().DESIGNING)).build());
    store.input().request(designing.id(), designing.version(), "Which regions?");
    when(workers.activeTickets("layout")).thenReturn(Set.of(running.id()));
    final WhipReaction reaction = new WhipReaction(UUID.randomUUID(), 1,
        List.of("EEP! Layout!", "My grid is shaking!", "I LOST A COLUMN!"));
    when(progress.forBoard("layout")).thenReturn(Map.of(running.id().value(),
        new TicketProgress.Estimate(PromptType.IMPLEMENTATION, 0, null, STEP_START_MS, null,
            new TicketProgress.Activity("Coding", STEP_START_MS, "Updating layout", reaction))));
    final String stage = "data-stage=\"RUNNING\"";
    final String lanes = "class=\"lanes";
    final String todo = "data-stage=\"TODO\"";
    final String manual = "data-stage=\"MANUAL_TEST\"";
    for (final RunningPlacement placement : RunningPlacement.values()) {
      settings.saveBoardSettings(board, BoardSettingsDbo.builder()
          .runningPlacement(Optional.of(placement)).build());
      final MockHttpSession session = new MockHttpSession();
      final MvcResult page = mvc.perform(get("/r/layout/").session(session))
          .andExpect(status().isOk()).andReturn();
      final String html = page.getResponse().getContentAsString();
      assertThat(html).containsOnlyOnce("id=\"whip-toggle\"")
          .contains("data-whip-run=\"" + reaction.run() + "\"", "data-whip-id=\"1\"",
              "data-whip=\"EEP! Layout!|My grid is shaking!|I LOST A COLUMN!\"");
      assertThat(html).containsOnlyOnce(stage).containsOnlyOnce("Update layout")
          .containsOnlyOnce("id=\"running-tickets\"")
          .contains("<h2 id=\"running-title\">Running (1)</h2>")
          .containsOnlyOnce("Running: 1 · Queued: 0</button>")
          .containsOnlyOnce(TICKET_PROGRESS)
          .containsPattern("<progress [^>]*value=\"0\"")
          .contains("aria-label=\"" + running.id() + " Implementing progress\"",
              "title=\"Estimated 0%\"", "<span>Implementing</span>")
          .containsOnlyOnce("0%");
      switch (placement) {
        case FIRST_COLUMN -> assertThat(html).containsSubsequence(lanes, stage, todo, manual);
        case BEFORE_NEEDS_INPUT -> assertThat(html).containsSubsequence(lanes, todo, stage,
            "Update layout", "Implementing", "data-stage=\"NEEDS_INPUT\"", "Needs input (1)",
            "Waiting for input", "Which regions?", manual);
        case LAST_COLUMN -> assertThat(html).containsSubsequence(lanes, todo, manual, stage);
        case SWIMLANE -> assertThat(html).containsSubsequence(stage, lanes, todo, manual);
        case BOTTOM_SWIMLANE -> assertThat(html).containsSubsequence(
            "class=\"board-scroll\"", lanes, todo, manual, "class=\"board-bottom\"", stage);
      }
      assertThat(tickets.find(running.id())).contains(running);
      final Object revision = page.getModelAndView().getModel().get("boardRevision");
      mvc.perform(get("/r/layout/").session(session).header("X-Canai-Board-Revision", revision))
          .andExpect(status().isNoContent());
      settings.saveBoardSettings(board, settings.boardOverrides(board).toBuilder()
          .showWhip(false).build());
      mvc.perform(get("/r/layout/").session(session).header("X-Canai-Board-Revision", revision))
          .andExpect(status().isOk())
          .andExpect(content().string(not(containsString("whip-toggle"))))
          .andExpect(content().string(not(containsString("data-whip"))))
          .andExpect(content().string(containsString("data-status=\"Updating layout\"")));
      mvc.perform(get("/r/unchanged/"))
          .andExpect(content().string(containsString("id=\"whip-toggle\"")))
          .andExpect(content().string(containsString("Running (0)</h2>")))
          .andExpect(content().string(containsString("class=\"board-running\"")));
    }
  }

  @Test
  @DirtiesContext
  void separatesRunningAndWaitingTicketsAndSavesAnAnswer(
      @Autowired MockMvc mvc, @Autowired BoardBaseService boards, @Autowired BoardTicketManager all,
      @Autowired RestartAdmission admission, @Autowired BoardAppearanceService appearance)
      throws Exception {
    final RestartAdmission.Permit worker = admission.worker().orElseThrow();
    admission.request();
    registerBoard("waiting", "Waiting", true);
    final BoardBaseDbo board = boards.find("waiting").orElseThrow();
    appearance.save(board, BoardTheme.HOME_BASE, true, true, false, InputStream.nullInputStream(),
        Optional.empty());
    final String runningHidden = "(?s).*<section(?=[^>]*data-stage=\"RUNNING\")[^>]*\\bhidden\\b.*";
    final String hidden = "(?s).*<section(?=[^>]*data-stage=\"NEEDS_INPUT\")[^>]*\\bhidden\\b.*";
    final TicketGitRepoStorage store = all.forBoard(board);
    final EngineChoice engine = new EngineChoice("codex", null, null);
    final TicketDbo initial = store.tickets().createTicket(new TicketDraft("Update checkout", "",
        TicketPriority.MEDIUM, true, engine, engine));
    store.addHumanComment(initial.id(), initial.version(), "Reviewer", "Existing comment", List.of());
    final TicketDbo running = store.tickets().saveTicket(initial.toBuilder()
        .status(TicketStatus.RUNNING)
        .ticketSubState(Optional.of(TicketStatus.RUNNING.substate().DESIGNING)).build());
    mvc.perform(get("/r/waiting/")).andExpect(status().isOk())
        .andExpect(content().string(matchesPattern(hidden)))
        .andExpect(content().string(not(matchesPattern(runningHidden))))
        .andExpect(content().string(containsString("Waiting for design")))
        .andExpect(content().string(containsString("Running: 0 · Queued: 1")))
        .andExpect(content().string(not(containsString(TICKET_PROGRESS))))
        .andExpect(content().string(matchesPattern("(?s).*class=\"board-running\"[^>]*>"
            + ".*Update checkout.*</section>\\s*<div class=\"lanes\">.*")));

    final String ticketPath = "/r/waiting/tickets/" + running.id();
    final MvcResult active = mvc.perform(get(ticketPath)).andExpect(status().isOk())
        .andExpect(content().string(containsString("Existing comment")))
        .andExpect(content().string(not(containsString(">Add comment<")))).andReturn();
    assertThat(active.getResponse().getContentAsString()).containsSubsequence("id=\"ticket-tab\"",
        "AI steering comments", "AI history", "Publication log", "id=\"ticket-comments\"",
        "Existing comment", ">Send<");
    mvc.perform(get(ticketPath + "/conversation").param("history", "true"))
        .andExpect(jsonPath("$.running").value(true))
        .andExpect(jsonPath("$.messages[0].text").value("Existing comment"));
    mvc.perform(withToken(post(ticketPath + "/conversation"), active)
            .param("version", Long.toString(running.version()))
            .param("submission", UUID.randomUUID().toString())
            .param("exchange", UUID.randomUUID().toString()).param("comment", "Too late"))
        .andExpect(jsonPath("$.delivery").value("REJECTED"));
    final MvcResult blocked = mvc.perform(withToken(post(ticketPath + "/comments"), active)
        .param("version", Long.toString(running.version())).param("comment", "Too early."))
        .andReturn();
    assertThat(blocked.getFlashMap().get("ticketActionError")).isNotNull();
    assertThat(store.comments().list(running.id())).hasSize(1);

    final TicketInputDbo request = store.input().request(running.id(), running.version(),
        "Which regions should be supported?");
    final String parkedBoard = mvc.perform(get("/r/waiting/")).andExpect(status().isOk())
        .andExpect(content().string(matchesPattern(runningHidden)))
        .andExpect(content().string(not(matchesPattern(hidden))))
        .andExpect(content().string(containsString("No tickets running")))
        .andExpect(content().string(containsString("Which regions should be supported?")))
        .andExpect(content().string(not(containsString(">Ready</span>"))))
        .andReturn().getResponse().getContentAsString();
    final String ticketLink = "href=\"" + ticketPath + "\"";
    assertThat(parkedBoard).containsOnlyOnce(ticketLink)
        .doesNotContain(TICKET_PROGRESS, "data-card-retry=")
        .contains("data-blocker=\"" + request.id() + "\"")
        .containsPattern("<section[^>]*data-stage=\"NEEDS_INPUT\"[^>]*>\\s*"
            + "<div class=\"lane-heading\">\\s*<h2[^>]*>Needs input \\(1\\)</h2>\\s*"
            + "<button[^>]*disabled[^>]*>Retry failed \\(0\\)</button>\\s*</div>\\s*"
            + "<ul class=\"ticket-list\">\\s*"
            + "<li class=\"ticket-card\"[^>]*data-tone=\"waiting\"[^>]*>\\s*"
            + "<header class=\"ticket-card-header\">\\s*"
            + "<details class=\"ticket-menu\"[^>]*>[\\s\\S]*?</details>\\s*<h3><a "
            + Pattern.quote(ticketLink));
    final MvcResult page = mvc.perform(get(ticketPath)).andExpect(status().isOk())
        .andExpect(content().string(not(containsString("Draft recovery ticket"))))
        .andExpect(content().string(containsString("Save answer")))
        .andExpect(content().string(containsString(">Add comment<"))).andReturn();
    mvc.perform(withToken(post(ticketPath + "/conversation"), page)
            .param("version", Long.toString(request.ticketVersion()))
            .param("submission", UUID.randomUUID().toString()).param("comment", "A **note**"))
        .andExpect(jsonPath("$.delivery").value("SAVED"));
    mvc.perform(get(ticketPath + "/conversation").param("history", "true"))
        .andExpect(jsonPath("$.running").value(false))
        .andExpect(jsonPath("$.messages[1].html").value(containsString("<strong>note</strong>")));
    mvc.perform(withToken(post(ticketPath + "/input/" + request.id()), page)
            .param("version", Long.toString(request.ticketVersion())).param("answer", "Europe only."))
        .andExpect(redirectedUrl(ticketPath + "#ticket-input"));
    mvc.perform(get("/r/waiting/"))
        .andExpect(content().string(not(matchesPattern(hidden))))
        .andExpect(content().string(containsString("Design - Questions (1/1)")))
        .andExpect(content().string(not(containsString("data-blocker="))))
        .andExpect(content().string(containsString("class=\"ticket-ready-label\">Ready")))
        .andExpect(content().string(not(containsString("READY_TO_RESUME"))));
    final MvcResult duplicate = mvc.perform(
        withToken(post(ticketPath + "/input/" + request.id()), page)
            .param("version", Long.toString(running.version())).param("answer", "Another answer."))
        .andReturn();
    assertThat(duplicate.getFlashMap().get("ticketActionError")).isNotNull();
    worker.close();
    assertThat(admission.worker()).isEmpty();
    final TicketInputDbo resumed = store.input()
        .resume(running.id(), store.metadata(running.id()).version(), request.id());
    assertThat(store.inputQuestions().list(running.id(), resumed.id()).getFirst().answer())
        .contains("Europe only.");
    assertThat(store.input().current(running.id())).isEmpty();
    assertThat(store.metadata(running.id()).ready()).isFalse();
    mvc.perform(get("/r/waiting/")).andExpect(status().isOk())
        .andExpect(content().string(matchesPattern(hidden)))
        .andExpect(content().string(not(matchesPattern(runningHidden))));
  }

  @Test
  void restoresOnlyTheCurrentQuestionAndSafeFeedbackText(@Autowired MockMvc mvc,
      @Autowired BoardBaseService boards, @Autowired BoardTicketManager all) throws Exception {
    registerBoard("draft-input", "Drafts", true);
    final TicketGitRepoStorage store = all.forBoard(boards.find("draft-input").orElseThrow());
    final EngineChoice engine = new EngineChoice("codex", null, null);
    final TicketDbo initial = store.tickets().createTicket(new TicketDraft("Export", "",
        TicketPriority.MEDIUM, true, engine, engine));
    final TicketDbo running = store.tickets().saveTicket(initial.toBuilder()
        .status(TicketStatus.RUNNING).build());
    final TicketInputDbo round = store.input().requestQuestions(running.id(), running.version(),
        List.of(new InputQuestion("Include totals?", InputQuestion.Type.BOOLEAN, List.of()),
            new InputQuestion("Which columns?")), Optional.empty(), Optional.empty(),
        Optional.empty());
    final String path = "/r/draft-input/tickets/" + running.id();
    final String question = path + "/input/" + round.id() + "/questions/"
        + store.inputQuestions().list(running.id(), round.id()).getFirst().id();
    final String version = Long.toString(round.ticketVersion());
    final MvcResult page = mvc.perform(get(path)).andReturn();
    final MvcResult missing = mvc.perform(withToken(post(question), page).param("version", version)
        .param("answer", "Other").param("comment", "  "))
        .andExpect(flash().attribute("feedbackField", "comment")).andReturn();
    assertThat(mvc.perform(get(path).flashAttrs(missing.getFlashMap())).andReturn().getResponse()
        .getContentAsString()).containsOnlyOnce("Other</textarea>")
        .contains("data-feedback-field=\"comment\"", "Add a comment to explain");
    final MvcResult invalid = mvc.perform(withToken(post(question), page).param("version", version)
        .param("comment", "Keep <draft>").param("answer", "Maybe"))
        .andExpect(flash().attribute("feedbackField", "answer")).andReturn();
    assertThat(mvc.perform(get(path).flashAttrs(invalid.getFlashMap())).andReturn().getResponse()
        .getContentAsString()).containsOnlyOnce("Keep &lt;draft&gt;</textarea>")
        .contains("data-feedback-field=\"answer\"");
    final MvcResult upload = mvc.perform(withToken(multipart(path + "/comments")
            .file(new MockMultipartFile("attachments", "private.txt", "text/plain", new byte[]{1})),
        page).param("version", version).param("attachmentIds", "invalid")
        .param("comment", "Unsaved comment").param("password", "private-value")).andReturn();
    assertThat(upload.getFlashMap().toString()).doesNotContain("private.txt", "private-value",
        (String) page.getModelAndView().getModel().get("ticketToken"));
    assertThat(mvc.perform(get(path).flashAttrs(upload.getFlashMap())).andReturn().getResponse()
        .getContentAsString()).containsOnlyOnce("Unsaved comment</textarea>")
        .contains("Choose your files again").doesNotContain("data-feedback-field=", "private.txt");
    mvc.perform(withToken(post(question), page).param("version", version).param("answer", "No"))
        .andExpect(flash().attributeExists("ticketFeedbackSaved"))
        .andExpect(flash().attributeCount(1));
    final MvcResult stale = mvc.perform(withToken(post(question), page).param("version", "0")
        .param("answer", "Yes").param("comment", "Stale draft")).andReturn();
    assertThat(mvc.perform(get(path).flashAttrs(stale.getFlashMap())).andReturn().getResponse()
        .getContentAsString()).contains("No</textarea>", "The ticket changed")
        .doesNotContain("Stale draft", "data-feedback-draft");
  }

  @Test
  void restoresVerdictAndCommentOnlyForTheOpenIteration(@Autowired MockMvc mvc,
      @Autowired BoardBaseService boards, @Autowired BoardTicketManager all) throws Exception {
    registerBoard("draft-goal", "Test drafts", true);
    final TicketGitRepoStorage store = all.forBoard(boards.find("draft-goal").orElseThrow());
    final EngineChoice engine = new EngineChoice("codex", null, null);
    final TicketDbo ticket = store.tickets().createTicket(new TicketDraft("Test this", "",
        TicketPriority.MEDIUM, true, engine, engine));
    store.tickets().saveTicket(ticket.toBuilder().status(TicketStatus.TEST).build());
    final String path = "/r/draft-goal/tickets/" + ticket.id();
    final MvcResult page = mvc.perform(get(path)).andReturn();
    final MvcResult blank = mvc.perform(withToken(post(path + "/goals/first"), page)
        .param("responseVersion", "1").param("goal", " ")).andReturn();
    mvc.perform(get(path).flashAttrs(blank.getFlashMap()))
        .andExpect(content().string(containsString("data-feedback-field=\"goal\"")));
    store.goals().addFirstTestGoal(ticket.id(), 1, "Tester", "Check export");
    final UUID goal = store.goals().list(ticket.id(), false).getFirst().id();
    final String verdict = path + "/goals/" + goal + "/verdict";
    final MvcResult rejected = mvc.perform(withToken(post(verdict), page)
        .param("responseVersion", "1").param("result", "FAILED")
        .param("comment", "Review ${attachment:" + UUID.randomUUID() + "}")).andReturn();
    assertThat(mvc.perform(get(path).flashAttrs(rejected.getFlashMap())).andReturn().getResponse()
        .getContentAsString()).contains("Review ${attachment:", "Result · Not tested")
        .containsPattern("value=\"FAILED\"[^>]*aria-pressed=\"true\">No");
    assertThat(store.testResponses().find(ticket.id(), goal, 1)).isEmpty();
    final MvcResult stale = mvc.perform(withToken(post(verdict), page)
        .param("responseVersion", "2").param("result", "FAILED")
        .param("comment", "Wrong iteration")).andReturn();
    assertThat(mvc.perform(get(path).flashAttrs(stale.getFlashMap())).andReturn().getResponse()
        .getContentAsString()).doesNotContain("Wrong iteration", "data-feedback-draft")
        .containsPattern("value=\"FAILED\"[^>]*aria-pressed=\"false\">No");
  }

  @Test
  void savesAndEditsIndividualAnswersUntilTheRoundResumes(
      @Autowired MockMvc mvc, @Autowired BoardBaseService boards, @Autowired BoardTicketManager all)
      throws Exception {
    registerBoard("interview", "Interview", true);
    final TicketGitRepoStorage store = all.forBoard(boards.find("interview").orElseThrow());
    final EngineChoice engine = new EngineChoice("codex", null, null);
    final TicketDbo initial = store.tickets().createTicket(new TicketDraft("Export", "",
        TicketPriority.MEDIUM, true, engine, engine));
    final TicketDbo running = store.tickets().saveTicket(initial.toBuilder()
        .status(TicketStatus.RUNNING).build());
    final PromptReply.Questions reply = (PromptReply.Questions) new PromptContracts()
        .forRequest(ReplyKind.DESIGN, List.of(), List.of()).validate(InterviewReplyFixture.REPLY);
    final TicketInputDbo round = store.input().requestQuestions(running.id(), running.version(),
        reply.questions(), Optional.empty(), Optional.empty(), Optional.empty());
    final List<TicketInputQuestionDbo> questions = store.inputQuestions().list(running.id(),
        round.id());
    assertThat(questions).extracting(TicketInputQuestionDbo::definition)
        .containsExactlyElementsOf(reply.questions());
    assertThat(questions).allMatch(question -> question.answer().isEmpty());
    final String ticket = "/r/interview/tickets/" + running.id();
    final String questionPath = ticket + "/input/" + round.id() + "/questions/";
    final String first = questionPath + questions.getFirst().id();
    final String second = questionPath + questions.get(1).id();
    final String third = questionPath + questions.getLast().id();
    final String version = Long.toString(round.ticketVersion());
    final UUID evidence = UUID.randomUUID();
    final String evidenceAnswer = "CSV ${attachment:" + evidence + "}";
    final String blocker = "data-blocker=\"" + round.id() + "\"";
    mvc.perform(get("/r/interview/"))
        .andExpect(content().string(containsString("Interview - Questions (0/3)")))
        .andExpect(content().string(containsString(blocker)));
    final MvcResult form = mvc.perform(get(ticket)).andExpect(status().isOk())
        .andExpect(content().string(containsString("3 questions are blocking this ticket.")))
        .andExpect(content().string(containsString("Skip question")))
        .andExpect(content().string(matchesPattern(
            "(?s).*id=\"ticket-input\".*id=\"ticket-editor\".*")))
        .andExpect(content().string(not(containsString("Mark ready"))))
        .andExpect(content().string(containsString("action=\"" + first + "\"")))
        .andExpect(content().string(containsString("action=\"" + second + "\"")))
        .andExpect(content().string(containsString("action=\"" + third + "\""))).andReturn();
    final String html = form.getResponse().getContentAsString();
    final String advice = ticket + "/advice/" + round.id() + "?question=";
    final MarkdownRenderer markdown = new MarkdownRenderer();
    int offset = 0;
    for (final TicketInputQuestionDbo question : questions) {
      final int start = html.indexOf("id=\"question-text-" + question.id() + "\"", offset);
      assertThat(start).isNotNegative();
      offset = html.indexOf("</form>", start);
      assertThat(html.substring(start, offset)).containsSubsequence(
          markdown.render(question.question()), advice + question.id(), "Ask AI", "</details>",
          "action=\"" + questionPath + question.id() + "\"", "Save answer", "Comment (optional)",
          "name=\"comment\"", "name=\"answer\"", "Save answer", "Skip question")
          .containsOnlyOnce("Skip question")
          .containsPattern("<textarea[^>]*id=\"answer-" + question.id()
              + "\"[^>]*>\\s*</textarea>");
    }
    mvc.perform(withToken(multipart(first).file(new MockMultipartFile("attachments",
            "example.csv", "text/csv", new byte[]{1, 2})), form)
            .param("version", version).param("answer", evidenceAnswer)
            .param("attachmentIds", evidence.toString()))
        .andExpect(redirectedUrl(ticket + "#ticket-input"));
    assertThat(store.input().current(running.id()).orElseThrow().state())
        .isEqualTo(TicketInputDbo.State.AWAITING_ANSWERS);
    assertThat(store.inputQuestions().list(running.id(), round.id()).getFirst().answer())
        .contains(evidenceAnswer);
    assertThat(store.inputQuestions().list(running.id(), round.id()).getLast().answer()).isEmpty();
    final String partial = mvc.perform(get(ticket)).andExpect(status().isOk())
        .andExpect(content().string(containsString("2 questions are blocking this ticket.")))
        .andReturn().getResponse().getContentAsString();
    final int saved = partial.indexOf("action=\"" + first + "\"");
    assertThat(partial.substring(saved, partial.indexOf("</form>", saved)))
        .containsSubsequence("Update answer", "name=\"comment\"", "name=\"answer\"",
            "example.csv", "Update answer", "Answer saved")
        .doesNotContain("Skip question", "Save answer");
    mvc.perform(get("/r/interview/"))
        .andExpect(content().string(containsString("Interview - Questions (1/3)")))
        .andExpect(content().string(containsString(blocker)))
        .andExpect(content().string(not(containsString("ticket-ready-label"))));
    mvc.perform(withToken(post(second), form).param("version", version)
            .param("skip", "true").param("answer", "An unsaved draft")
            .param("comment", "Check with Finance"))
        .andExpect(redirectedUrl(ticket + "#ticket-input"));
    assertThat(store.input().current(running.id()).orElseThrow().readyToResume()).isFalse();
    assertThat(store.inputQuestions().list(running.id(), round.id()).get(1).answer())
        .contains("Use your best judgement.");
    assertThat(store.inputQuestions().list(running.id(), round.id()).get(1).comment())
        .contains("Check with Finance");
    mvc.perform(withToken(post(third), form).param("version", version).param("answer", "Compact"))
        .andExpect(redirectedUrl(ticket + "#ticket-input"));
    assertThat(store.input().current(running.id()).orElseThrow().readyToResume()).isTrue();
    assertThat(store.inputQuestions().list(running.id(), round.id()).getLast().answer())
        .contains("Compact");
    final String readyVersion = Long.toString(store.metadata(running.id()).version());
    mvc.perform(withToken(post(first), form).param("version", readyVersion).param("answer", "JSON")
            .param("comment", "Keep nested records"))
        .andExpect(redirectedUrl(ticket + "#ticket-input"));
    mvc.perform(get(ticket)).andExpect(status().isOk())
        .andExpect(content().string(matchesPattern("(?s).*Which format\\?.*JSON.*"
            + "Who receives the export\\?.*Use your best judgement\\..*")))
        .andExpect(content().string(containsString("Ready. You can edit the answers")))
        .andExpect(content().string(containsString("Keep nested records</textarea>")))
        .andExpect(content().string(containsString("Update answer")));
    assertThat(store.attachments().list(running.id())).singleElement().satisfies(file -> {
      assertThat(file.id()).isEqualTo(evidence);
      assertThat(file.target()).contains(TicketAttachmentTarget.answer(questions.getFirst().id()));
    });
    mvc.perform(get("/r/interview/"))
        .andExpect(content().string(containsString("Interview - Questions (3/3)")))
        .andExpect(content().string(not(containsString("data-blocker="))))
        .andExpect(content().string(containsString("class=\"ticket-ready-label\">Ready")));

    final TicketInputDbo resumed = store.input().resume(running.id(), Long.parseLong(readyVersion),
        round.id());
    final TicketInputDbo followUp = store.input().request(running.id(), resumed.ticketVersion(),
        "How often?");
    mvc.perform(get("/r/interview/"))
        .andExpect(content().string(not(containsString(blocker))))
        .andExpect(content().string(containsString("data-blocker=\"" + followUp.id() + "\"")));
    final MvcResult stale = mvc.perform(withToken(post(first), form).param("version", version)
        .param("answer", "Old round edit")).andReturn();
    assertThat(stale.getFlashMap().get("ticketActionError")).isNotNull();
    mvc.perform(get(ticket)).andExpect(status().isOk())
        .andExpect(content().string(containsString("How often?")))
        .andExpect(content().string(containsString("Previous questions")))
        .andExpect(content().string(containsString("Resumed (round 1)")))
        .andExpect(content().string(containsString("Check with Finance")))
        .andExpect(content().string(containsString("Keep nested records")))
        .andExpect(content().string(containsString("example.csv")))
        .andExpect(content().string(not(containsString("action=\"" + first + "\""))));
  }

  @Test
  void rejectsUnknownEnginesAndCategories(
      @Autowired MockMvc mvc, @Autowired BoardBaseService boards, @Autowired BoardTicketManager all)
      throws Exception {
    registerBoard("unknown", "Unknown", true);
    mvc.perform(submit("unknown").param("title", "Keep the draft")
            .param("priority", "HIGH").param("categoryIds", "Other board category")
            .param("designEngine.harness", "unknown")
            .param("implementationEngine.effort", "unknown"))
        .andExpect(status().isBadRequest())
        .andExpect(content().string(containsString("Keep the draft")))
        .andExpect(content().string(containsString("designEngine-harness-error")))
        .andExpect(content().string(containsString("implementationEngine-effort-error")))
        .andExpect(content().string(containsString("Choose categories from this board")));
    assertThat(services(boards, all, "unknown").listActive()).isEmpty();
  }

  @Test
  void linksTicketErrorsToEditableFields(@Autowired MockMvc mvc) throws Exception {
    registerBoard("field-errors", "Field errors", true);
    final String path = "/r/field-errors/";
    final MvcResult page = mvc.perform(get(path + "tickets/new")).andReturn();
    mvc.perform(submit(page, "field-errors").param("title", "Check source")
            .param("ticketType", "MAINTENANCE").param("scope", "REPOSITORY")
            .param("resource", "https://example.invalid/private-file").param("priority", "LOW"))
        .andExpect(status().isBadRequest())
        .andExpect(content().string(containsString("Enter a valid file path")))
        .andExpect(content().string(not(containsString("example.invalid/private-file"))));
    mvc.perform(submit(page, "field-errors").param("title", "Check steps")
            .param("ticketType", "SEQUENTIAL").param("ready", "bad").param("priority", "LOW"))
        .andExpect(status().isBadRequest())
        .andExpect(content().string(containsString("data-error-for=\"description\"")))
        .andExpect(content().string(containsString("data-error-for=\"ready\"")))
        .andExpect(content().string(containsString(
            "data-error-for=\"subtasks\">Add at least one subtask.")));
    mvc.perform(submit(page, "field-errors").param("title", "Check links").param("priority", "LOW")
            .param("designEngine.harness", "codex").param("implementationEngine.harness", "codex")
            .param("dependsOn", "CA-261219-ABC234"))
        .andExpect(status().isBadRequest())
        .andExpect(content().string(containsString("data-error-for=\"dependency-search\"")))
        .andExpect(content().string(containsString("Missing prerequisite")));
  }

  @Test
  void linksTemplateErrorsWithoutLosingIncludedFields(@Autowired MockMvc mvc) throws Exception {
    registerBoard("template-errors", "Template errors", true);
    final String path = "/r/template-errors/ticket-templates";
    final MvcResult page = mvc.perform(get(path)).andReturn();
    mvc.perform(withToken(post(path), page).param("templateName", "Example")
            .param("included", "branchSuffix", "aiTests").param("branchSuffix", "INVALID!")
            .param("aiTests", "true"))
        .andExpect(status().isBadRequest())
        .andExpect(content().string(containsString("data-error-for=\"branchSuffix\"")))
        .andExpect(content().string(containsString("value=\"INVALID!\"")))
        .andExpect(content().string(matchesPattern("(?s).*value=\"aiTests\"[^>]*checked.*")));
    mvc.perform(withToken(post(path), page).param("templateName", "Example")
            .param("included", "scope", "resource").param("scope", "REPOSITORY")
            .param("resource", "https://example.invalid/private-file"))
        .andExpect(status().isBadRequest())
        .andExpect(content().string(containsString("data-error-for=\"resource\"")))
        .andExpect(content().string(not(containsString("example.invalid/private-file"))));
  }

  @Test
  void preservesTheDraftWhenInputIsInvalid(
      @Autowired MockMvc mvc, @Autowired BoardBaseService boards, @Autowired BoardTicketManager all)
      throws Exception {
    registerBoard("validation", "Validation", true);
    mvc.perform(submit("validation").param("title", "A".repeat(513)).param("priority", "MEDIUM"))
        .andExpect(status().isBadRequest())
        .andExpect(content().string(containsString("id=\"ticket-title-error\"")));
    mvc.perform(withToken(multipart("/r/validation/tickets")
            .file(new MockMultipartFile("attachments", "retry.txt", null, new byte[]{1})))
            .param("title", "Two\nlines").param("priority", "INVALID").param("ready", "true")
            .param("skipDesign", "true")
            .param("branchSuffix", "x".repeat(51))
            .param("goals", "Keep the goal, including this comma.")
            .param("description", "\n**Draft** <literal>\n"))
        .andExpect(status().isBadRequest())
        .andExpect(content().string(containsString("id=\"ticket-title-error\"")))
        .andExpect(content().string(containsString("id=\"ticket-priority-error\"")))
        .andExpect(content().string(containsString("id=\"ticket-branch-error\"")))
        .andExpect(content().string(containsString("\n\n**Draft** &lt;literal&gt;")))
        .andExpect(content().string(containsString("name=\"ready\" value=\"true\" checked")))
        .andExpect(content().string(matchesPattern("(?s).*name=\"skipDesign\"[^>]*checked.*")))
        .andExpect(content().string(containsString("Keep the goal, including this comma.")))
        .andExpect(content().string(containsString("Select your attachments again")));
    assertThat(services(boards, all, "validation").listActive()).isEmpty();
  }

  @Test
  void startsAFreshFormWhenRegisteringAnother(
      @Autowired MockMvc mvc, @Autowired BoardBaseService boards, @Autowired BoardTicketManager all)
      throws Exception {
    registerBoard("repeat", "Repeat", true);
    final MvcResult saved = mvc.perform(submit("repeat").param("title", "Save as To do")
            .param("priority", "LOW").param("skipDesign", "true").param("registerAnother", "true"))
        .andExpect(redirectedUrl("/r/repeat/tickets/new"))
        .andReturn();
    assertThat(services(boards, all, "repeat").listActive()).singleElement()
        .satisfies(ticket -> {
          assertThat(ticket.ready()).isFalse();
          assertThat(ticket.skipDesign()).isTrue();
        });
    mvc.perform(get("/r/repeat/tickets/new").flashAttrs(saved.getFlashMap()))
        .andExpect(status().isOk())
        .andExpect(content().string(containsString("registered.")))
        .andExpect(content().string(matchesPattern("(?s).*Mark ready.*name=\"skipDesign\""
            + "[^>]*>\\s*Skip design.*")))
        .andExpect(content().string(not(matchesPattern("(?s).*name=\"skipDesign\"[^>]*checked.*"))))
        .andExpect(content().string(matchesPattern("(?s).*id=\"ticket-title\"[^>]*value=\"\".*")))
        .andExpect(content().string(matchesPattern(DEFAULT_PRIORITY)));
  }

  @Test
  void requiresAFormTokenAndAnExistingBoard(@Autowired MockMvc mvc) throws Exception {
    registerBoard("protected", "Protected", true);
    final MvcResult page = mvc.perform(get("/r/protected/tickets/new")).andReturn();
    mvc.perform(post("/r/protected/tickets")
            .param("title", "Without token").param("priority", "LOW"))
        .andExpect(status().isForbidden());
    mvc.perform(post("/r/protected/tickets/categories").param("name", "Private"))
        .andExpect(status().isForbidden());
    mvc.perform(get("/r/missing/tickets/new")).andExpect(status().isNotFound());
    mvc.perform(submit(page, "missing").param("title", "Wrong board").param("priority", "LOW"))
        .andExpect(status().isNotFound());
  }

  @Test
  void fallbackStillCreatesRegularAndTemplatedDrafts(@Autowired MockMvc mvc) throws Exception {
    registerBoard("fallback-presets", "Fallback", false);
    final String home = "/r/fallback-presets/";
    final String catalog = home + "ticket-templates";
    mvc.perform(get(home)).andExpect(content().string(containsString(">Create Ticket</a>")))
        .andExpect(content().string(not(containsString("ticket-template-menu"))));
    final MvcResult empty = mvc.perform(get(catalog)).andExpect(status().isOk()).andReturn();
    mvc.perform(withToken(post(catalog), empty).param("templateName", "Offline")
        .param("included", "title").param("title", "Keep the draft"))
        .andExpect(status().is3xxRedirection());
    mvc.perform(get(home)).andExpect(content().string(containsString(">Create Ticket</a>")))
        .andExpect(content().string(containsString("tickets/new?template=")))
        .andExpect(content().string(containsString("ticket-template-menu")));
    mvc.perform(get(home).header("Sec-Fetch-Dest", "document"))
        .andExpect(content().string(containsString("ticket-load-error")))
        .andExpect(content().string(containsString("tickets/new?template=")));
  }

  @Test
  void preservesTheDraftWhenStorageIsUnavailable(@Autowired MockMvc mvc) throws Exception {
    registerBoard("offline", "Offline", false);
    mvc.perform(submit("offline").param("title", "Keep this title").param("priority", "HIGH")
            .param("designEngine.harness", "codex").param("implementationEngine.harness", "codex")
            .param("description", "Keep this description."))
        .andExpect(status().isInternalServerError())
        .andExpect(content().string(containsString("Could not register the ticket.")))
        .andExpect(content().string(containsString("Keep this title")))
        .andExpect(content().string(containsString("Keep this description.")));
  }

  private static String priorityOption(String label, String icon, boolean selected) {
    final String value = label.toUpperCase(Locale.ROOT);
    final String selection = selected ? "\\s+selected=\"selected\"" : "";
    return "(?s).*<option value=\"" + value + "\"" + selection + ">\\s*" + label
        + "\\s*<span class=\"ticket-priority-icon\"[^>]*data-priority=\"" + value + "\">"
        + "\\s*" + icon + "\\s*</span>\\s*</option>.*";
  }

  private static TicketService services(BoardBaseService boards, BoardTicketManager all, String id)
      throws IOException {
    return all.forBoard(boards.find(id).orElseThrow()).tickets();
  }

  private static MockHttpServletRequestBuilder submit(String board) {
    return withToken(post("/r/{id}/tickets", board));
  }

  private static MockHttpServletRequestBuilder submit(MvcResult page, String board) {
    return withToken(post("/r/{id}/tickets", board), page);
  }

  private static MockHttpServletRequestBuilder releaseSubmit(MvcResult page, String path) {
    return withToken(post(path), page)
        .param("draftKey", page.getModelAndView().getModel().get("draftKey").toString());
  }

  private static MockHttpServletRequestBuilder category(MvcResult page, String board) {
    return withToken(post("/r/{id}/tickets/categories", board), page);
  }

  private static MockHttpServletRequestBuilder action(MvcResult page, String path, String action,
      TicketDbo shown, String value) {
    return withToken(post(path + "/actions/" + action), page)
        .param("version", Long.toString(shown.version())).param("status", shown.status().name())
        .param("responseVersion", Integer.toString(shown.responseVersion()))
        .param("priority", shown.priority().name()).param("ready", Boolean.toString(shown.ready()))
        .param("value", value);
  }

  private static MockHttpServletRequestBuilder edit(MockHttpServletRequestBuilder request,
      MvcResult page, long version) {
    final String revision = (String) page.getModelAndView().getModel().get("childrenRevision");
    return withToken(request, page)
        .param("version", Long.toString(version)).param("childrenRevision", revision)
        .param("title", "Edited title").param("description", "Edited text").param("priority", "HIGH");
  }

  private static MockHttpServletRequestBuilder withToken(MockHttpServletRequestBuilder request) {
    final MockHttpSession session = new MockHttpSession();
    return request.session(session).param("ticketToken", FormToken.forSession(session));
  }

  private static MockHttpServletRequestBuilder withToken(MockHttpServletRequestBuilder request,
      MvcResult page) {
    final String token = (String) page.getModelAndView().getModel().get("ticketToken");
    return request.session((MockHttpSession) page.getRequest().getSession(false))
        .param("ticketToken", token);
  }

  private void registerBoard(String id, String name, boolean checkout) throws IOException {
    registerBoard(id, name, checkout, "https://example.com/" + id + ".git");
  }

  private void registerBoard(String id, String name, boolean checkout, String gitPath)
      throws IOException {
    final Path board = Files.createDirectories(boardsDirectory.resolve(id));
    Files.writeString(board.resolve("settings.yml"), """
        id: %s
        name: %s
        gitPath: %s
        """.formatted(id, name, gitPath));
    if (checkout) {
      Files.createDirectory(board.resolve("checkout"));
      Files.createDirectory(board.resolve("board"));
    }
  }
}
