package org.tubalabs.canai.http.investigation;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.awaitility.Awaitility.await;
import static org.hamcrest.Matchers.containsString;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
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

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.json.JsonMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.networknt.schema.Schema;
import com.networknt.schema.SchemaRegistry;
import com.networknt.schema.SpecificationVersion;
import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.NoSuchElementException;
import java.util.Optional;
import java.util.OptionalInt;
import java.util.OptionalLong;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.stream.Stream;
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
import org.springframework.http.MediaType;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.test.web.servlet.request.RequestPostProcessor;
import org.springframework.util.LinkedMultiValueMap;
import org.springframework.util.MultiValueMap;
import org.tubalabs.canai.app.agent.AgentClient;
import org.tubalabs.canai.app.agent.AgentFixture;
import org.tubalabs.canai.app.board.data.BoardMcpAccess;
import org.tubalabs.canai.app.board.data.BoardMemoryManager;
import org.tubalabs.canai.app.board.data.BoardTicketManager;
import org.tubalabs.canai.app.board.data.TicketTemplates;
import org.tubalabs.canai.app.board.registration.BoardBaseDbo;
import org.tubalabs.canai.app.board.registration.BoardBaseService;
import org.tubalabs.canai.app.board.registration.InMemoryBoards;
import org.tubalabs.canai.app.dream.DreamReviewDbo;
import org.tubalabs.canai.app.dream.DreamReviewDbo.State;
import org.tubalabs.canai.app.dream.DreamRunDbo;
import org.tubalabs.canai.app.investigation.InvestigationManager;
import org.tubalabs.canai.app.investigation.InvestigationRoom;
import org.tubalabs.canai.app.prompts.BoardPromptManager;
import org.tubalabs.canai.app.report.BlogLocation;
import org.tubalabs.canai.app.report.video.webm.VideoFixture;
import org.tubalabs.canai.app.restart.DeploymentLifecycle;
import org.tubalabs.canai.app.restart.RestartAdmission;
import org.tubalabs.canai.app.restart.RestartAdmission.Permit;
import org.tubalabs.canai.app.settings.BoardSettingsManager;
import org.tubalabs.canai.app.startup.StartupChecks;
import org.tubalabs.canai.app.ticket.execution.DependencyGate;
import org.tubalabs.canai.app.ticket.execution.MaintenanceApproval;
import org.tubalabs.canai.app.ticket.execution.WorkDrain;
import org.tubalabs.canai.app.usage.UsageHistory;
import org.tubalabs.canai.board.BoardSettingsDbo;
import org.tubalabs.canai.board.investigation.Conversation;
import org.tubalabs.canai.board.investigation.DiscussionText;
import org.tubalabs.canai.board.investigation.ExchangeDbo;
import org.tubalabs.canai.board.investigation.ExchangeDbo.Status;
import org.tubalabs.canai.board.investigation.InvestigationConflict;
import org.tubalabs.canai.board.investigation.InvestigationFileDbo;
import org.tubalabs.canai.board.investigation.InvestigationMessage;
import org.tubalabs.canai.board.investigation.InvestigationPromotion.Selection;
import org.tubalabs.canai.board.investigation.InvestigationStore;
import org.tubalabs.canai.board.investigation.PromotionPlan;
import org.tubalabs.canai.board.investigation.TurnDbo;
import org.tubalabs.canai.board.investigation.TurnDbo.Kind;
import org.tubalabs.canai.board.knowledge.DreamFinding;
import org.tubalabs.canai.board.knowledge.KnowledgeChange;
import org.tubalabs.canai.board.knowledge.KnowledgeRequest;
import org.tubalabs.canai.board.knowledge.LessonDbo;
import org.tubalabs.canai.board.knowledge.ProductFinding;
import org.tubalabs.canai.board.memories.LessonService;
import org.tubalabs.canai.board.memories.MemoryDbo;
import org.tubalabs.canai.board.memories.MemoryProposal;
import org.tubalabs.canai.board.memories.MemoryReview;
import org.tubalabs.canai.board.memories.MemoryService;
import org.tubalabs.canai.board.memories.MemorySuggestionDbo;
import org.tubalabs.canai.board.memories.MemorySuggestionService;
import org.tubalabs.canai.board.ticket.TicketDbo;
import org.tubalabs.canai.board.ticket.TicketDraft;
import org.tubalabs.canai.board.ticket.TicketId;
import org.tubalabs.canai.board.ticket.TicketPriority;
import org.tubalabs.canai.board.ticket.TicketType;
import org.tubalabs.canai.board.ticket.attachments.TicketAttachmentUpload;
import org.tubalabs.canai.board.ticket.boardstate.TicketStatus;
import org.tubalabs.canai.board.ticket.input.InputQuestion;
import org.tubalabs.canai.board.ticket.input.InterviewResults;
import org.tubalabs.canai.board.ticket.input.TicketInputDbo;
import org.tubalabs.canai.board.ticket.input.TicketInputQuestionDbo;
import org.tubalabs.canai.board.ticket.persistence.TicketGitRepoStorage;
import org.tubalabs.canai.board.ticket.persistence.files.TicketYaml;
import org.tubalabs.canai.board.ticket.subtask.SubtaskList;
import org.tubalabs.canai.board.ticket.subtask.SubtaskProgressDbo;
import org.tubalabs.canai.board.ticket.template.TicketTemplate;
import org.tubalabs.canai.board.ticket.template.TicketTemplateDbo;
import org.tubalabs.canai.http.FormToken;
import org.tubalabs.canai.integration.ai.AIEffort;
import org.tubalabs.canai.integration.ai.AIModel;
import org.tubalabs.canai.integration.ai.ContextUsage;
import org.tubalabs.canai.integration.ai.EngineChoice;
import org.tubalabs.canai.integration.ai.Harness;
import org.tubalabs.canai.integration.ai.HarnessMedia;
import org.tubalabs.canai.integration.ai.HarnessProgress;
import org.tubalabs.canai.integration.ai.HarnessRegistry;
import org.tubalabs.canai.integration.ai.HarnessRequest;
import org.tubalabs.canai.integration.ai.HarnessResult;
import org.tubalabs.canai.integration.ai.HarnessRun;
import org.tubalabs.canai.integration.ai.HarnessSteering.Delivery;
import org.tubalabs.canai.integration.ai.HarnessThread;
import org.tubalabs.canai.integration.ai.McpConnection;
import org.tubalabs.canai.integration.ai.TokenCost;
import org.tubalabs.canai.integration.ai.TokenUsage;
import org.tubalabs.canai.integration.ai.ToolApproval;
import org.tubalabs.canai.integration.ai.codex.MediaEvents;
import org.tubalabs.canai.integration.ai.preparation.Preparation;
import org.tubalabs.canai.integration.ai.preparation.PreparationTimer;
import org.tubalabs.canai.integration.ai.preparation.PreparationTimer.Span;
import org.tubalabs.canai.integration.ai.prompts.PromptType;
import org.tubalabs.canai.integration.ai.prompts.contract.PromptContracts;
import org.tubalabs.canai.integration.git.GitInvestigation;
import org.tubalabs.canai.tools.CanaiDirectory;

@Tag("automated-integration")
@SpringBootTest
@AutoConfigureMockMvc
@Import(InMemoryBoards.class)
// Stop the metrics sampler before JUnit deletes this class's temporary runtime.
@DirtiesContext
class InvestigationControllerTest {
  @MockitoBean
  org.tubalabs.canai.integration.git.GitCheckout checkoutGit;

  private static final String FIRST = "a".repeat(40);
  private static final String NEXT = "b".repeat(40);
  private static final int EXPORT_LIMIT = 1_100_001;
  private static final String ANSWER = """
      {"answer":"**Read** [code](repo:src/App.java#L12) ![image](https://example.org/test)"}
      """;
  @TempDir
  static Path runtime;
  @MockitoBean
  StartupChecks startup;
  @MockitoBean
  HarnessRegistry harnesses;
  @MockitoBean
  GitInvestigation git;
  private final UUID thread = UUID.randomUUID();
  private final List<HarnessRequest> calls = new ArrayList<>();
  private final LinkedBlockingQueue<Pending> pending = new LinkedBlockingQueue<>();
  private final Harness harness = mock(Harness.class);
  private final MockHttpSession session = new MockHttpSession();
  private final String token = FormToken.forSession(session);
  private BoardBaseDbo board;
  private Path registration;
  private InvestigationRoom room;
  private InvestigationStore chats;
  private String path;
  private MockMvc tools;

  @DynamicPropertySource
  static void runtime(DynamicPropertyRegistry properties) {
    properties.add("CANAI_RUNTIME_DIR", runtime::toString);
    properties.add("CODEX_HOME", () -> runtime.resolve("codex-home").toString());
    properties.add("canai.exports.file-bytes", () -> EXPORT_LIMIT);
    properties.add("canai.exports.run-bytes", () -> EXPORT_LIMIT);
    properties.add("canai.exports.temporary-bytes", () -> EXPORT_LIMIT);
  }

  @BeforeEach
  void setup(@Autowired BoardBaseService boards, @Autowired InvestigationManager investigations,
      @Autowired BoardSettingsManager settings, @Autowired MockMvc mvc,
      @Autowired BoardMcpAccess access) throws IOException {
    tools = mvc;
    access.listening(8081);
    when(harness.supportsBoardMcp()).thenReturn(true);
    when(startup.ready()).thenReturn(true);
    when(harnesses.onlyId()).thenReturn(Optional.of("fixture"));
    when(harnesses.find("fixture")).thenReturn(Optional.of(harness));
    when(harnesses.all()).thenReturn(List.of(harness));
    when(harness.id()).thenReturn("fixture");
    when(harness.enabled()).thenReturn(true);
    when(harness.runTimeout()).thenReturn(Duration.ofMinutes(1));
    when(harness.start(any())).thenAnswer(invocation -> {
      final Pending run = new Pending(invocation.getArgument(0), new CompletableFuture<>());
      pending.add(run);
      return run;
    });
    final AtomicInteger refreshes = new AtomicInteger();
    when(git.refresh(any(), any(), any(), any())).thenAnswer(call -> {
      final PreparationTimer timer = call.getArgument(3);
      try (final Span ignored = timer.measure(Preparation.Phase.FETCH)) {
        refreshes.incrementAndGet();
      }
      try (final Span ignored = timer.measure(Preparation.Phase.SYNC)) {
        return refreshes.get() == 1 ? FIRST : NEXT;
      }
    });
    final String id = "board-" + UUID.randomUUID();
    registration = Files.createDirectories(boards.boardsDirectory().resolve(id));
    Files.createDirectory(registration.resolve("checkout"));
    Files.createDirectory(registration.resolve("board"));
    Files.writeString(registration.resolve("settings.yml"), """
        id: %s
        name: Investigation test
        gitPath: https://github.com/owner/project.git
        """.formatted(id));
    board = boards.find(id).orElseThrow();
    settings.saveBoardSettings(board, BoardSettingsDbo.builder().testingBranch(Optional.of("test"))
        .markReadyByDefault(true).build());
    final UUID key = investigations.create(board, "Questions").id();
    room = investigations.room(board, key);
    chats = investigations.ordinary(board);
    path = "/r/" + id + "/investigations/" + key;
  }

  @ParameterizedTest
  @ValueSource(booleans = {false, true})
  @org.junit.jupiter.api.Timeout(15)
  void collectsTheSameInvestigationAfterHandover(boolean duringPreparation,
      @Autowired InvestigationManager manager,
      @Autowired RestartAdmission admission, @Autowired DeploymentLifecycle lifecycle,
      @Autowired BoardSettingsManager settings) throws Exception {
    final AgentFixture service = new AgentFixture(registration.resolve("agent"), harness);
    final AgentClient original = service.connect(admission, settings);
    when(harnesses.find("fixture")).thenReturn(Optional.of(service.remote(original, harness)));
    final UUID attempt;
    try {
      final Pending held;
      if (duringPreparation) {
        try (final ExecutorService tasks = Executors.newVirtualThreadPerTaskExecutor()) {
          final Future<?> preparing;
          try (final Permit worker = admission.worker().orElseThrow()) {
            preparing = tasks.submit(() -> {
              lifecycle.prepare();
              return null;
            });
            await().until(admission::detaching);
            held = startManagedChat();
          }
          preparing.get(5, TimeUnit.SECONDS);
        }
      } else {
        held = startManagedChat();
        lifecycle.prepare();
      }
      attempt = room.read().latest().orElseThrow().attempt().id();
      assertThat(original.pendingCalls()).isEmpty();
      held.request().responseText().orElseThrow().reply("Checking the queue");
      await().until(() -> room.read().latest().orElseThrow().live().stream()
          .anyMatch(entry -> entry.text().equals("Checking the queue")));
      lifecycle.relinquish();
      assertThat(original.pendingCalls()).hasSize(1);
      assertThat(held.completion()).isNotDone();
      held.complete(ANSWER, thread);
    } finally {
      lifecycle.resume();
    }
    final AgentClient replacement = service.connect(admission, settings);
    when(harnesses.find("fixture")).thenReturn(Optional.of(service.remote(replacement, harness)));
    manager.reconnect(replacement);
    final Conversation.Turn saved = finished().latest().orElseThrow();
    assertThat(saved.attempt().id()).isEqualTo(attempt);
    assertThat(saved.attempt().thread()).contains(thread);
    assertThat(saved.answer()).contains("Read");
    assertThat(saved.live()).extracting(Conversation.LiveEntry::text)
        .containsOnlyOnce("Checking the queue");
    assertThat(replacement.pendingCalls()).isEmpty();
    verify(harness).start(any());
    verify(git).refresh(any(), any(), any(), any());
  }

  @Test
  void privateChatNeedsSafeStorageButMcpOnlyAgentsCanResumeAndApprove(
      @Autowired RestartAdmission admission, @Autowired BoardSettingsManager settings,
      @Autowired MockMvc mvc) throws Exception {
    final AgentFixture service = new AgentFixture(registration.resolve("agent"), harness);
    final AgentClient previous = service.withoutApprovals(admission, settings);
    assertThat(previous.canLaunch()).isTrue();
    when(harnesses.find("fixture")).thenReturn(Optional.of(service.remote(previous, harness)));
    room.send(room.read().revision(), Kind.CHAT, "Check the calendar", List.of(), Optional.empty());
    final Conversation failed = finished();
    assertThat(failed.latest().orElseThrow().attempt().error().orElseThrow())
        .contains("investigation chat approvals", "App settings", "Upgrade agent")
        .doesNotContain("run log");
    verify(harness, never()).start(any());

    final AgentClient upgraded = service.mcpOnly(admission, settings);
    when(harnesses.find("fixture")).thenReturn(Optional.of(service.remote(upgraded, harness)));
    room.retry(failed.revision());
    final Pending run = pending.poll(5, TimeUnit.SECONDS);
    assertThat(run).isNotNull();
    assertThat(run.request().interactiveMcp()).isTrue();
    assertThat(run.request().access()).isEqualTo(HarnessRequest.Access.READ_ONLY);
    assertThat(run.request().interactiveCommands()).isFalse();
    assertThat(run.request().responseText().orElseThrow().interaction()).isEmpty();
    final UUID key = UUID.randomUUID();
    final List<Boolean> decisions = new ArrayList<>();
    run.request().responseText().orElseThrow().approvals(
        List.of(new ToolApproval(key, "Calendar", "Add meeting", "")),
        (id, allow) -> key.equals(id) && decisions.add(allow));
    await().until(() -> !room.await(-1, -1).approvals().isEmpty());
    mvc.perform(permission(session, key, "ALLOW_ONCE")).andExpect(status().isNoContent());
    mvc.perform(permission(session, key, "ALLOW_ONCE")).andExpect(status().isConflict());
    run.complete(ANSWER, thread);
    assertThat(finished().latest().orElseThrow().answer()).contains("Read");
    assertThat(decisions).containsExactly(true);
    verify(harness).start(any());
  }

  private Pending startManagedChat() throws Exception {
    room.send(room.read().revision(), Kind.CHAT, "What is open?", List.of(), Optional.empty());
    final Pending held = pending.poll(5, TimeUnit.SECONDS);
    assertThat(held).isNotNull();
    return held;
  }

  @ParameterizedTest
  @ValueSource(booleans = {true, false})
  void sequentialDiscovery(boolean nativeType, @Autowired MockMvc mvc,
      @Autowired InvestigationManager manager,
      @Autowired BoardTicketManager tickets) throws Exception {
    final UUID key = UUID.randomUUID();
    final String url = "/r/" + board.id() + "/investigations/" + key;
    final String page = body(mvc.perform(get(url + "?draft=true&sequential=true").session(session))
        .andExpect(status().isOk()).andReturn());
    assertThat(page).contains(SubtaskList.QUESTION);
    mvc.perform(post(url + "/messages").session(session).param("ticketToken", token)
        .param("revision", "new").param("text", "Check every named unit")
        .param("sequential", "true"))
        .andExpect(status().isAccepted());
    final Pending chat = pending.poll(5, TimeUnit.SECONDS);
    assertThat(chat.request().interactiveCommands()).isFalse();
    assertThat(chat.request().prompt()).contains(SubtaskList.QUESTION, "Check every named unit",
        "exactly one SEQUENTIAL proposal");
    assertThat(chat.request().prompt()).doesNotContain("stage_ticket_drafts");
    final ObjectNode proposal = sequentialDraft("Check units\n## Ordered subtasks\nWest\nEast");
    if (!nativeType) {
      ((ObjectNode) proposal.at("/tickets/0")).remove("work");
    }
    assertThat(chat.request().prompt()).contains("ticket-drafts-v1")
        .doesNotContain("stage_ticket_drafts");
    chat.complete(proposal.toString(), thread);
    final InvestigationRoom saved = manager.room(board, key);
    awaitIdle(saved);
    final Conversation result = saved.read();
    final Conversation.Turn turn = result.turns().getFirst();
    final String editor = body(mvc.perform(get("/r/" + board.id() + "/tickets/new")
        .session(session).param("investigation", key.toString())
        .param("revision", result.revision()).param("turn", turn.message().id().toString())
        .param("proposal", "1")).andExpect(status().isOk()).andReturn());
    assertThat(editor).contains("Check units", "name=\"subtasks\"", "West\nEast");
    assertThat(turn.proposals()).satisfiesExactly(draft -> {
      assertThat(draft.work().type()).isEqualTo(TicketType.SEQUENTIAL);
      assertThat(SubtaskList.parse(draft.text()).ordered()).containsExactly("West", "East");
    });
    assertThat(tickets.forBoard(board).tickets().listActive()).isEmpty();
  }

  private static ObjectNode sequentialDraft(String text) throws IOException {
    final JsonMapper json = new JsonMapper();
    final ObjectNode drafts = (ObjectNode) json.readTree(proposals(UUID.randomUUID(), true));
    final ObjectNode draft = (ObjectNode) drafts.at("/tickets/0");
    draft.putArray("attachmentIds");
    draft.put("text", text).putObject("work").put("type", "SEQUENTIAL")
        .put("scope", "").put("resource", "");
    return drafts;
  }

  @Test
  void ordinaryChatAdvertisesAndStagesSequentialWork(@Autowired MockMvc mvc,
      @Autowired BoardTicketManager boards) throws Exception {
    final Pending run = discussion(mvc, "One sequential ticket to check West then East.");
    final String list = creationCall(mvc, run.request().mcp().orElseThrow().token(), """
        {"jsonrpc":"2.0","id":1,"method":"tools/list","params":{}}
        """);
    assertThat(list).doesNotContain("stage_ticket_drafts", "stage_knowledge",
        "propose_backlog_plan", "generate_attachment", "edit_backlog_ticket",
        "submit_ticket_batch");
    assertThat(run.request().prompt()).contains("SEQUENTIAL", "## Ordered subtasks");
    final ObjectNode input = sequentialDraft("Check units\r\n## Ordered subtasks\r\nWest\r\nEast");
    run.complete(draftAnswer(input.toString()), thread);
    final Conversation.Turn turn = finished().latest().orElseThrow();
    assertThat(turn.proposals()).singleElement().satisfies(draft -> {
      assertThat(draft.work().type()).isEqualTo(TicketType.SEQUENTIAL);
      assertThat(draft.text()).isEqualTo("Check units\n\n## Ordered subtasks\nWest\nEast");
    });
    assertThat(boards.forBoard(board).tickets().listActive()).isEmpty();
  }

  @Test
  void correctsRejectedSequencesInTheSameFollowUp(@Autowired MockMvc mvc) throws Exception {
    question(mvc, "Check West and then East.");
    final Pending run = discussion(mvc, "Make one Sequential subtasks ticket for both.");
    assertThat(run.request().thread()).contains(new HarnessThread(thread, false));
    final ObjectNode batch = sequentialDraft("Check\n## Ordered subtasks\nWest");
    batch.withArray("tickets").add(sequentialDraft("Check\n## Ordered subtasks").at("/tickets/0"));
    run.complete(draftAnswer(batch.toString()), thread);
    final Conversation failed = finished();
    assertThat(failed.latest().orElseThrow().attempt().status()).isEqualTo(Status.FAILED);
    assertThat(failed.latest().orElseThrow().proposals()).isEmpty();
    room.retry(failed.revision());
    final Pending retry = pending.poll(5, TimeUnit.SECONDS);
    final String valid = sequentialDraft("Check\n## Ordered subtasks\nWest\nEast").toString();
    retry.complete(draftAnswer(valid), thread);
    assertThat(finished().latest().orElseThrow().proposals()).singleElement()
        .satisfies(draft -> assertThat(SubtaskList.parse(draft.text()).ordered())
            .containsExactly("West", "East"));
  }

  @Test
  void ticketPickersSearchOnlyTheExistingDisplay(@Autowired MockMvc mvc,
      @Autowired BoardTicketManager tickets, @Autowired BoardMemoryManager memories)
      throws Exception {
    final String editor = "/r/" + board.id() + "/tickets/new";
    final String index = path + "/context-index";
    final EngineChoice engine = new EngineChoice("fixture", new AIModel("chat"), AIEffort.HIGH);
    final TicketDraft draft = new TicketDraft("Archive before startup", "Remote history",
        TicketPriority.MEDIUM, false, engine, engine);
    final TicketGitRepoStorage previous = new TicketGitRepoStorage(registration.resolve("board"),
        date -> new TicketId("CA-261201-ABC234"), Clock.systemUTC(),
        () -> BoardSettingsDbo.builder().build());
    final TicketDbo old = previous.tickets().createTicket(draft);
    previous.tickets().saveTicket(old.toBuilder().status(TicketStatus.DONE).build());
    memories.forBoard(board).createCategory("Navigation");
    assertThat(body(mvc.perform(get(index)).andExpect(status().isOk())
        .andExpect(jsonPath("$.partial").value(true))
        .andExpect(jsonPath("$.ticketsUnavailable").value(true)).andReturn()))
        .contains("Navigation").doesNotContain(old.id().value());
    assertThat(body(mvc.perform(get(editor)).andExpect(status().isOk()).andReturn()))
        .contains("Prerequisite search is unavailable").doesNotContain(old.id().value());
    assertThat(tickets.displayRevision(board)).isEmpty();
    assertThat(registration.resolve(".tickets-migrated")).doesNotExist();

    final TicketGitRepoStorage store = tickets.forBoard(board);
    final TicketDbo archived = store.tickets().createTicket(draft.toBuilder()
        .title("Update the navigation menu").build());
    store.tickets().saveTicket(archived.toBuilder().status(TicketStatus.DONE).build());
    final TicketDbo active = store.tickets().createTicket(draft.toBuilder()
        .title("Add keyboard navigation").build());
    final UUID revision = store.displayRevision();
    assertThat(body(mvc.perform(get(index)).andExpect(status().isOk())
        .andExpect(jsonPath("$.partial").value(true))
        .andExpect(jsonPath("$.ticketsUnavailable").value(false)).andReturn()))
        .contains(archived.id().value(), active.id().value()).doesNotContain(old.id().value());
    assertThat(body(mvc.perform(get(editor)).andExpect(status().isOk()).andReturn()))
        .containsSubsequence("Only cached tickets", active.id().value(), archived.id().value())
        .doesNotContain(old.id().value());
    assertThat(store.displayRevision()).isEqualTo(revision);
    assertThat(store.historyLoaded()).isFalse();

    store.reconcileArchive();
    assertThat(body(mvc.perform(get(index)).andExpect(status().isOk())
        .andExpect(jsonPath("$.partial").value(false)).andReturn())).contains(old.id().value());
    assertThat(body(mvc.perform(get(editor)).andExpect(status().isOk()).andReturn()))
        .contains(old.id().value()).doesNotContain("Only cached tickets", "search is unavailable");
  }

  @Test
  void investigatesProposalWithTicketAndUnpublishedMerge(@Autowired MockMvc mvc,
      @Autowired BoardMemoryManager memories, @Autowired InvestigationManager manager,
      @Autowired BoardTicketManager tickets, @Autowired BoardSettingsManager settings)
      throws Exception {
    final EngineChoice engine = new EngineChoice("fixture", new AIModel("chat"), AIEffort.HIGH);
    settings.saveBoardSettings(board, settings.loadActualSettings(board).orElseThrow().toBuilder()
        .suggestedInvestigationEngine(Optional.of(engine)).build());
    final TicketId ticket = tickets.forBoard(board).tickets().createTicket(new TicketDraft(
        "Map controls", "Remember the zoom level.", TicketPriority.MEDIUM, false, engine, engine))
        .id();
    final MemoryService catalog = memories.forBoard(board);
    final MemoryDbo saved = catalog.createProduct("Map zoom", List.of("Maps"),
        "Reset zoom when the map closes.");
    final MemorySuggestionService reviews = memories.suggestionsForBoard(board);
    final String original = "Keep the last zoom level.\r\n  <map> & \"pin\"  \n";
    final UUID proposal = reviews.submit(new MemoryProposal.Update(saved.memoryId(),
        List.of(), List.of(), original), Optional.of(ticket));
    final UUID key = UUID.randomUUID();
    path = "/r/" + board.id() + "/investigations/" + key;
    final MvcResult draft = mvc.perform(post(path + "?proposalDraft=true").session(session)
        .param("ticketToken", token).param("proposal", proposal.toString())
        .param("draftText", "Keep zoom\r\nfor each map.").param("draftMode", "MERGE")
        .param("draftCategory", "Navigation")
        .param("rewrite", "false").param("applyCategories", "false"))
        .andExpect(status().isOk()).andReturn();
    assertThat(body(draft)).contains("name=\"proposalSnapshot\"", "name=\"ticket\"",
        "id=\"add-context\"", "data-draft=\"true\"").doesNotContain("id=\"yolo-mode\"");
    assertThat(manager.exists(board, key)).isFalse();
    assertThat(pending).isEmpty();
    final String snapshot = (String) draft.getModelAndView().getModel().get("proposalSnapshot");
    mvc.perform(local("messages", "new").param("proposalSnapshot", snapshot)
        .param("text", "Compare these rules.").param("yolo", "true").param("planning", "true"))
        .andExpect(status().isBadRequest());
    assertThat(manager.exists(board, key)).isFalse();
    mvc.perform(local("messages", "new").param("proposalSnapshot", snapshot)
        .param("proposalId", proposal.toString())
        .param("ticket", ticket.value()).param("text", "Compare these rules."))
        .andExpect(status().isAccepted());
    room = manager.room(board, key);
    final Pending first = pending.poll(5, TimeUnit.SECONDS);
    first.complete(ANSWER, thread);
    final Conversation chat = finished();
    assertThat(first.request().access()).isEqualTo(HarnessRequest.Access.READ_ONLY);
    assertThat(first.request().prompt()).contains("Remember the zoom level.", ticket.value(),
        "Saved entry", saved.memory(), "Category: Maps", "Original proposal", original,
        "Edited draft (manual merge)\nCategory: Navigation\nKeep zoom\nfor each map.");
    assertThat(chat.turns().getFirst().text()).isEqualTo("Compare these rules.");
    assertThat(chats.firstContext(key)).contains(original);
    assertThat(reviews.pending().getFirst().suggestion().id()).isEqualTo(proposal);
    assertThat(reviews.history()).isEmpty();
    mvc.perform(local("messages", chat.revision()).param("proposalSnapshot", snapshot)
        .param("text", "Again")).andExpect(status().isBadRequest());
    mvc.perform(local("messages", chat.revision()).param("text", "Split zoom and pin placement."))
        .andExpect(status().isAccepted());
    final Pending followUp = pending.poll(5, TimeUnit.SECONDS);
    assertThat(followUp.request().prompt()).contains("proposal-discussion-v1", "split?",
        proposal.toString(), "maxLength=199");
    followUp.complete("""
        {"answer":"Review these drafts.","split":{"proposal":"%s",
        "facts":["Keep the last zoom.","Remember pin placement."]}}
        """.formatted(proposal), thread);
    assertThat(finished().sourceProposal()).contains(proposal);
    mvc.perform(get(path + "/snapshot").session(session))
        .andExpect(jsonPath("$.history[1].split.facts[1]").value("Remember pin placement."));
    mvc.perform(get(path).session(session)).andExpect(status().isOk())
        .andExpect(content().string(containsString("id=\"source-proposal\"")));
    assertThat(reviews.pending()).singleElement()
        .satisfies(item -> assertThat(item.suggestion().id()).isEqualTo(proposal));
    assertThat(reviews.history()).isEmpty();
    assertThat(catalog.find(saved.entryId())).contains(saved);
  }

  @Test
  void opensEveryProposalWithoutSavingOrDeciding(@Autowired MockMvc mvc,
      @Autowired BoardMemoryManager memories, @Autowired InvestigationManager manager)
      throws Exception {
    final MemoryService catalog = memories.forBoard(board);
    final MemoryDbo saved = catalog.createProduct("Old maps", List.of("Maps"),
        "Draw the map on paper.");
    final MemorySuggestionService reviews = memories.suggestionsForBoard(board);
    reviews.propose(UUID.randomUUID(), Map.of(saved.entryId(), saved.revision()),
        List.of(new KnowledgeChange.Remove(saved.entryId(), "Maps are digital.",
            "Paper is obsolete.", "Map editor guide.")), List.of());
    reviews.propose(UUID.randomUUID(), new KnowledgeRequest(KnowledgeRequest.Kind.LESSON,
        "Map rendering", "Maps", "Render only the visible tiles."));
    final String reference = "Keep the player marker visible. " + "Check each region. ".repeat(12);
    reviews.submit(new MemoryProposal.Create("marker.md", List.of("Maps"), reference),
        Optional.empty());
    reviews.propose(reviews.scope("Maps", catalog.aliases().primary("Maps").orElseThrow()),
        List.of(new ProductFinding("Maps", ProductFinding.Kind.PRODUCT, "Map pins",
            "Keep map pins visible.", "Show my pins.", "Map guide", "Pins mark destinations.")));
    final List<MemoryReview> before = reviews.pending();
    final String queue = body(mvc.perform(get("/r/" + board.id() + "/knowledge/proposals")
        .session(session)).andExpect(status().isOk()).andReturn());
    assertThat(queue).contains("target=\"_blank\"", "id=\"proposal-investigation\"");
    assertThat(queue.split("class=\"proposal-investigate\"")).hasSize(5);
    for (final MemoryReview review : before) {
      final UUID key = UUID.randomUUID();
      final boolean rewrite = review.suggestion().evidence().isPresent();
      final MvcResult draft = mvc.perform(post("/r/" + board.id() + "/investigations/" + key
          + "?proposalDraft=true").session(session).param("ticketToken", token)
          .param("proposal", review.suggestion().id().toString())
          .param("draftMode", rewrite ? "NEW" : "").param("rewrite", "" + rewrite)
          .param("applyCategories", "false").param("draftText", rewrite ? "Show pins." : ""))
          .andExpect(status().isOk()).andReturn();
      final String snapshot = (String) draft.getModelAndView().getModel().get("proposalSnapshot");
      assertThat(snapshot).contains("Original proposal", "Category: Maps",
          review.suggestion().proposal().content());
      if (review.suggestion().removal()) {
        assertThat(snapshot).contains("Maps are digital.", "Paper is obsolete.",
            "Map editor guide.");
      } else if (rewrite) {
        assertThat(snapshot).contains("Show my pins.", "Map guide", "Pins mark destinations.",
            "Edited draft (AI rewrite)", "Show pins.");
      }
      assertThat(manager.exists(board, key)).isFalse();
    }
    assertThat(reviews.pending()).isEqualTo(before);
    assertThat(reviews.history()).isEmpty();
    assertThat(pending).isEmpty();
  }

  @Test
  void capturesPickedContextOnceAndScopesPassageReads(@Autowired MockMvc mvc,
      @Autowired BoardMemoryManager memories, @Autowired InvestigationManager manager,
      @Autowired BoardTicketManager tickets, @Autowired BoardSettingsManager settings,
      @Autowired BoardPromptManager prompts) throws Exception {
    final EngineChoice engine = new EngineChoice("fixture", new AIModel("chat"), AIEffort.HIGH);
    settings.saveBoardSettings(board, settings.loadActualSettings(board).orElseThrow().toBuilder()
        .suggestedInvestigationEngine(Optional.of(engine)).build());
    final MemoryService catalog = memories.forBoard(board);
    final String body = "A long rule ".repeat(30) + "with a unique ending.";
    final MemoryDbo product = catalog.createProduct("Long rule", List.of("Layout"), body);
    final LessonDbo lesson = memories.lessonsForBoard(board).create("Measure", "Double check.",
        List.of("Layout"), Optional.empty());
    catalog.createProduct("Related", List.of("Layout"), "Retain gutters.");
    catalog.createProduct("Removed", List.of("Elsewhere"), "Excluded selection.");
    catalog.createCategory("Writing");
    catalog.saveCategoryInstructions("Layout", "Check alignment.", "");
    final List<String> selection = new ArrayList<>(List.of("product:" + product.entryId(),
        "lesson:" + lesson.entryId(), "category:Layout", "category:Layout", "category:Writing"));
    catalog.saveCategoryInstructions("Writing", "Use simple words.", "");
    final TicketGitRepoStorage store = tickets.forBoard(board);
    final List<String> evidence = new ArrayList<>();
    for (final String title : List.of("Board filters", "Menu placement")) {
      final TicketId id = store.tickets().createTicket(TicketDraft.builder().title(title)
          .text("Original " + title).priority(TicketPriority.MEDIUM).branchSuffix("")
          .designEngine(engine).implementationEngine(engine).build()).id();
      store.comments().add(id, "Tester", "Comment on " + title);
      store.goals().add(id, 0, "Tester", "Goal for " + title);
      selection.add("ticket:" + id);
      evidence.add(prompts.forBoard(board).investigationTicket(id).text());
    }
    final UUID prior = room.read().header().id();
    final TurnDbo turn = chats.begin(room.read(), Kind.CHAT, "Only in prior messages",
        List.of(), Optional.of(engine));
    chats.exchanges().record(turn, new HarnessResult("{\"answer\":\"Specific passage.\"}",
        Optional.of(engine), Optional.empty()));
    chats.exchanges().finish(turn, Status.COMPLETED, Optional.of(UUID.randomUUID()),
        Optional.empty());
    final UUID outside = manager.create(board, "Not selected").id();
    final List<UUID> references = new ArrayList<>(List.of(prior));
    for (int i = 0; i < 32; i++) {
      references.add(manager.create(board, "Reference " + i).id());
    }
    references.forEach(id -> selection.add("investigation:" + id));
    final UUID key = UUID.randomUUID();
    path = "/r/" + board.id() + "/investigations/" + key;
    assertThat(body(mvc.perform(get(path + "?draft=true")).andExpect(status().isOk()).andReturn()))
        .contains("for=\"context-source\"", "for=\"context-category\"", "for=\"context-status\"",
            "for=\"context-archive\"", "aria-describedby=\"context-days\"", "All text");
    final String index = body(mvc.perform(get(path + "/context-index"))
        .andExpect(status().isOk()).andReturn());
    assertThat(index).contains("Only in prior messages", "Specific passage.", "Check alignment.",
        "Board filters", "Menu placement", "Double check.", "with a unique ending.");
    final String context = new JsonMapper().writeValueAsString(selection);
    mvc.perform(local("messages", "new").param("context", context).param("text", "My draft")
        .param("categories", "Writing")).andExpect(status().isAccepted());
    room = manager.room(board, key);
    final Pending first = pending.poll(5, TimeUnit.SECONDS);
    final String prompt = first.request().prompt();
    final String args = "{\"query\":\"passage\",\"offset\":0,\"id\":\"%s\"}";
    final String passage;
    final String denied;
    try {
      passage = tool(first.request(), "read_investigation", args.formatted(prior));
      denied = tool(first.request(), "read_investigation", args.formatted(outside));
    } finally {
      first.complete("invalid", thread);
    }
    final Conversation failed = finished();
    assertThat(passage).contains("Specific passage.");
    assertThat(denied).contains("Unavailable investigation reference.");
    assertThat(first.request().thread()).isEmpty();
    assertThat(prompt).containsOnlyOnce(product.entryId().toString())
        .containsOnlyOnce(lesson.entryId().toString()).containsOnlyOnce("Measure")
        .contains("Long rule", "Lookups are optional").doesNotContain(body, "Double check.")
        .containsOnlyOnce("Check alignment.").containsOnlyOnce("Retain gutters.")
        .containsOnlyOnce("Use simple words.")
        .contains("My draft", "Lessons are advisory", "read_investigation")
        .doesNotContain("Only in prior messages", "Specific passage.", "Excluded selection.");
    evidence.forEach(ticket -> assertThat(withoutAges(prompt)).contains(withoutAges(ticket)));
    references.forEach(id -> assertThat(prompt).containsOnlyOnce(id.toString()));
    assertThat(failed.categories()).containsExactly("Writing");
    assertThat(failed.turns().getFirst().text()).isEqualTo("My draft");
    catalog.saveMemory(product.toBuilder().memory("Later amendment.").build());
    mvc.perform(local("retry", failed.revision())).andExpect(status().isAccepted());
    final Pending retry = pending.poll(5, TimeUnit.SECONDS);
    try {
      assertThat(tool(retry.request(), "get_product_knowledge",
          "{\"id\":\"" + product.entryId() + "\"}"))
          .contains(body).doesNotContain("Later amendment.");
    } finally {
      retry.complete(ANSWER, thread);
    }
    final Conversation saved = finished();
    assertThat(retry.request().prompt()).contains("Long rule")
        .doesNotContain(body, "Later amendment.");
    mvc.perform(local("messages", saved.revision()).param("context", context).param("text", "?"))
        .andExpect(status().isBadRequest());
    assertThat(question(mvc, "Next")).doesNotContain("Check alignment.", body, prior.toString(),
        "Begin board context", "Comment on Board filters");
  }

  private static String withoutAges(String text) {
    return text.replaceAll("(createdAgo|lastEditedAgo):[^\\n]*", "$1:");
  }

  @ParameterizedTest
  @ValueSource(booleans = {false, true})
  void linksTicketWithoutCopyingItsTextIntoChat(boolean running, @Autowired MockMvc mvc,
      @Autowired BoardTicketManager tickets, @Autowired InvestigationManager manager,
      @Autowired BoardSettingsManager settings) throws Exception {
    final EngineChoice engine = new EngineChoice("fixture", new AIModel("chat"), AIEffort.HIGH);
    settings.saveBoardSettings(board, settings.loadActualSettings(board).orElseThrow().toBuilder()
        .suggestedInvestigationEngine(Optional.of(engine)).build());
    final TicketGitRepoStorage store = tickets.forBoard(board);
    final TicketDbo created = store.tickets().createTicket(TicketDraft.builder()
        .title("Keep filters after refresh").text("Preserve the selected region. ${message}")
        .priority(TicketPriority.MEDIUM).branchSuffix("").designEngine(engine)
        .implementationEngine(engine).build());
    final TicketDbo ticket = running ? store.tickets().saveTicket(created.toBuilder()
        .status(TicketStatus.RUNNING).ready(false)
        .ticketSubState(Optional.of(TicketStatus.RUNNING.substate().IMPLEMENTING)).build())
        : created;
    final TicketId id = ticket.id();
    final String home = "/r/" + board.id() + "/";
    final String detail = body(mvc.perform(get(home + "tickets/" + id).session(session))
        .andExpect(status().isOk()).andReturn());
    if (running) {
      assertThat(detail).containsSubsequence("data-progress-ticket=\"" + id + "\"",
          "action=\"" + home + "investigations\"", "name=\"ticketToken\"", "name=\"ticket\"",
          "value=\"" + id + "\"", "Investigate this ticket", "id=\"ticket-editor\"");
    } else {
      assertThat(detail).doesNotContain("Investigate this ticket");
    }
    final String overview = body(mvc.perform(get(home).session(session)).andReturn());
    assertThat(overview).containsSubsequence("id=\"menu-" + id + "\"", "Actions for " + id,
        "action=\"" + home + "investigations\"", "name=\"ticket\"", "value=\"" + id + "\"",
        "Investigate this ticket", "Keep filters after refresh");
    final String draft = mvc.perform(post(home + "investigations").session(session)
        .param("ticketToken", token).param("ticket", id.value()))
        .andExpect(status().is3xxRedirection()).andReturn().getResponse().getRedirectedUrl();
    assertThat(draft).endsWith("?draft=true&ticket=" + id);
    path = draft.substring(0, draft.indexOf('?'));
    final UUID key = UUID.fromString(path.substring(path.lastIndexOf('/') + 1));
    final String page = body(mvc.perform(get(draft).session(session))
        .andExpect(status().isOk()).andReturn());
    final String link = "href=\"" + home + "tickets/" + id + "\"";
    assertThat(page).contains(link, "Ticket " + id, "name=\"ticket\"", "value=\"" + id + "\"")
        .doesNotContain("Preserve the selected region", "Keep filters after refresh");
    mvc.perform(local("messages", "new").param("ticket", id.value()).param("text", " "))
        .andExpect(status().isBadRequest());
    mvc.perform(local("messages", "new").param("ticket", "CA-260101-ABC234").param("text", "?"))
        .andExpect(status().isBadRequest());
    assertThat(manager.exists(board, key)).isFalse();
    store.goals().add(id, 0, "Tester", "Keep region on reload");
    store.comments().add(id, "Tester", "Check the mobile view");
    final String question = running ? "Why is this still running?" : "Where is the filter saved?";
    mvc.perform(local("messages", "new").param("ticket", id.value()).param("text", question))
        .andExpect(status().isAccepted());
    final Pending first = pending.poll(5, TimeUnit.SECONDS);
    first.complete("invalid", thread);
    assertThat(first.request().prompt()).contains(id.value(), "Keep filters after refresh",
        "Preserve the selected region. ${message}", "Check the mobile view",
        "Keep region on reload", question);
    if (running) {
      assertThat(first.request().prompt()).contains("IMPLEMENTING", "workflowTiming",
          "stepEnteredAt", "recentRecordedPhases", "WORKING");
    } else {
      assertThat(first.request().prompt()).doesNotContain("workflowTiming");
    }
    room = manager.room(board, key);
    final Conversation failed = finished();
    store.comments().add(id, "Tester", "Later amendment");
    mvc.perform(local("retry", failed.revision())).andExpect(status().isAccepted());
    final Pending retry = pending.poll(5, TimeUnit.SECONDS);
    retry.complete(ANSWER, thread);
    assertThat(retry.request().prompt()).contains("Check the mobile view", question)
        .doesNotContain("Later amendment");
    final Conversation saved = finished();
    assertThat(saved.turns().getFirst().text()).isEqualTo(question);
    assertThat(body(mvc.perform(get(path).session(session)).andReturn())).contains(link)
        .containsSubsequence("class=\"chat-heading\"", "method=\"post\"",
            "action=\"" + home + "investigations\"", "name=\"ticketToken\"",
            "value=\"" + token + "\"", "New investigation</button>", "</form>")
        .doesNotContain("Preserve the selected region", "name=\"ticket\"");
    mvc.perform(local("messages", saved.revision()).param("ticket", id.value()).param("text", "?"))
        .andExpect(status().isBadRequest());
    assertThat(question(mvc, "And on mobile?")).doesNotContain("Preserve the selected region");
    assertThat(store.tickets().find(id)).contains(ticket);
  }

  @Test
  void privateTicketDiscussionStaysPrivateAndReadOnly(@Autowired MockMvc mvc,
      @Autowired BoardTicketManager tickets, @Autowired InvestigationManager manager,
      @Autowired BoardSettingsManager settings) throws Exception {
    settings.saveYolo(board, true, true);
    final EngineChoice engine = new EngineChoice("fixture", new AIModel("chat"), AIEffort.HIGH);
    settings.saveBoardSettings(board, settings.loadActualSettings(board).orElseThrow().toBuilder()
        .suggestedInvestigationEngine(Optional.of(engine)).build());
    final TicketId id = tickets.forBoard(board).tickets().createTicket(TicketDraft.builder()
        .title("Storage").text("Check disk space").type(TicketType.YOLO)
        .priority(TicketPriority.MEDIUM).branchSuffix("").designEngine(engine)
        .implementationEngine(new EngineChoice("codex", new AIModel("chat"), AIEffort.HIGH))
        .build()).id();
    final UUID key = UUID.randomUUID();
    path = "/r/" + board.id() + "/investigations/" + key;
    mvc.perform(post(path + "/messages").session(session).param("ticketToken", token)
        .param("ticket", id.value()).param("revision", "new").param("text", "Explain storage")
        .header("Origin", "null").header("Sec-Fetch-Site", "cross-site"))
        .andExpect(status().isAccepted());
    final Pending first = pending.poll(5, TimeUnit.SECONDS);
    assertThat(first.request().access()).isEqualTo(HarnessRequest.Access.READ_ONLY);
    assertThat(first.request().prompt()).contains("Check disk space", "DISCUSSION",
        "fileId").doesNotContain("saveRequest", "stage_knowledge", "get_board_status", "base64");
    assertThat(first.request().reportDirectory()).isEmpty();
    final JsonMapper json = new JsonMapper();
    final String list = creationCall(mvc, first.request().mcp().orElseThrow().token(), """
        {"jsonrpc":"2.0","id":1,"method":"tools/list","params":{}}
        """);
    assertThat(json.readTree(list).at("/result/tools")).hasSize(1);
    assertThat(list).contains("list_media").doesNotContain("generate_attachment");
    assertThat(tool(first.request(), "list_categories", "{}")).contains("error");
    first.complete("""
        {"answer":"Attached","files":[{"name":"private-notes.txt","format":"DISCUSSION"}]}
        """, thread);
    assertThat(manager.privateChat(board, key)).isTrue();
    final String draft = "/r/" + board.id() + "/investigations/" + UUID.randomUUID();
    assertThat(body(mvc.perform(get(draft + "/context-index")).andReturn()))
        .doesNotContain(key.toString(), id.value(), "Check disk space");
    for (final String item : List.of("ticket:" + id, "investigation:" + key)) {
      mvc.perform(post(draft + "/messages").session(session).param("ticketToken", token)
          .param("context", "[\"" + item + "\"]").param("revision", "new").param("text", "?"))
          .andExpect(status().isBadRequest());
    }
    room = manager.room(board, key, true);
    final Conversation saved = finished();
    assertThat(saved.header().yolo()).isFalse();
    final InvestigationFileDbo file = saved.files().findFirst().orElseThrow();
    final String download = path + "/files/" + file.id();
    assertThat(body(mvc.perform(get(download)).andExpect(status().isOk()).andReturn()))
        .contains("Explain storage").doesNotContain("Check disk space");
    final Path root = first.request().workspace().getParent();
    try (final Stream<Path> paths = Files.walk(root)) {
      assertThat(paths.filter(item -> item.endsWith(file.id() + "/content")).toList())
          .singleElement().satisfies(item -> assertThat(item.startsWith(root
              .resolve(CanaiDirectory.NAME).resolve("investigations").resolve(key.toString())))
              .isTrue());
    }
    assertThat(tickets.forBoard(board).attachments().list(id)).isEmpty();
    assertThat(manager.ordinary(board).exists(key)).isFalse();
    mvc.perform(get(path + "/snapshot")).andExpect(status().isOk());
    mvc.perform(get(path + "/snapshot").header("Host", LOCAL))
        .andExpect(jsonPath("$.canSuggest").value(false));
    assertThat(body(mvc.perform(get("/r/" + board.id() + "/")).andReturn()))
        .contains("Explain storage");
    mvc.perform(local("messages", saved.revision()).param("kind", "SINGLE"))
        .andExpect(status().isConflict());
    mvc.perform(task(saved.revision(), true, "Switch mode")).andExpect(status().isConflict());
  }

  private Path saveFinding(BoardBaseService boards, BoardSettingsManager settings,
      DreamReviewDbo item) throws IOException {
    final EngineChoice engine = new EngineChoice("fixture", new AIModel("chat"), AIEffort.HIGH);
    settings.saveBoardSettings(board, settings.loadActualSettings(board).orElseThrow().toBuilder()
        .suggestedInvestigationEngine(Optional.of(engine)).build());
    final UUID run = item.run();
    final Path folder = BlogLocation.directory(boards.sourceCheckoutDirectory(board), board)
        .resolve("dreaming").resolve(run.toString());
    Files.createDirectories(folder.resolve("reviews"));
    Files.write(folder.resolve("run.yml"), TicketYaml.bytes(new DreamRunDbo(run, Instant.now(),
        FIRST, "", NEXT, "", NEXT, "Testing branch", "Checked filters", false)));
    Files.writeString(folder.resolve("complete"), run.toString());
    return Files.write(folder.resolve("reviews").resolve(item.id() + ".yml"),
        TicketYaml.bytes(item));
  }

  @Test
  void regressionDraftShowsContextAsTextBeforeFirstSend(@Autowired MockMvc mvc,
      @Autowired BoardBaseService boards, @Autowired InvestigationManager manager,
      @Autowired BoardSettingsManager settings) throws Exception {
    final UUID run = UUID.randomUUID();
    final UUID review = UUID.randomUUID();
    final DreamFinding finding = new DreamFinding(DreamFinding.Action.REGRESSION,
        DreamFinding.Kind.PRODUCT, Optional.of(UUID.randomUUID()), Optional.empty(),
        "Board filters reset on refresh", "", "", "src/Board.java",
        "Refreshing clears the <selection> field.", "A refresh loses the selected filters.");
    final DreamReviewDbo item = new DreamReviewDbo(run, review, finding, State.REGRESSION,
        Optional.empty(), "Board filters · Workflow\nKeep filters on refresh.", FIRST, "", "");
    final Path file = saveFinding(boards, settings, item);
    final String action = "/r/" + board.id() + "/dreams/" + run + "/" + review;
    final String draft = mvc.perform(post(action).session(session)
        .param("settingsToken", token).param("choice", "INVESTIGATE"))
        .andExpect(status().is3xxRedirection()).andReturn().getResponse().getRedirectedUrl();
    final String page = body(mvc.perform(get(draft).session(session))
        .andExpect(status().isOk()).andReturn());
    assertThat(page).containsSubsequence(finding.summary(), "id=\"history\"", "Possible regression",
        finding.reason(), item.previous(), "Refreshing clears the &lt;selection&gt; field.",
        finding.citation(), FIRST, NEXT, item.entry().toString(), "id=\"composer\"")
        .doesNotContain(finding.evidence())
        .containsPattern("id=\"chat-message\"[^>]*></textarea>");
    assertThat(Files.readAllBytes(file)).isEqualTo(TicketYaml.bytes(item));
    assertThat(manager.list(board)).hasSize(1);
    assertThat(pending).isEmpty();

    path = draft.substring(0, draft.indexOf('?'));
    final String question = "Which filters are affected?";
    mvc.perform(local("messages", "new").param("dreamRun", run.toString())
        .param("dreamReview", review.toString()).param("text", question))
        .andExpect(status().isAccepted());
    final Pending first = pending.poll(5, TimeUnit.SECONDS);
    first.complete(ANSWER, thread);
    assertThat(first.request().prompt()).containsSubsequence(finding.reason(), finding.citation(),
        finding.evidence(), item.previous(), question);
    room = manager.room(board, UUID.fromString(path.substring(path.lastIndexOf('/') + 1)));
    assertThat(finished().turns().getFirst().text()).isEqualTo(question);
    assertThat(body(mvc.perform(get(draft)).andReturn())).contains(finding.summary())
        .doesNotContain("regression-context", finding.reason(), item.previous());
    assertThat(Files.readAllBytes(file)).isEqualTo(TicketYaml.bytes(item));
  }

  @Test
  void dreamReviewLinksEvidenceWithoutFillingChatOrDeciding(@Autowired MockMvc mvc,
      @Autowired BoardBaseService boards, @Autowired InvestigationManager manager,
      @Autowired BoardSettingsManager settings) throws Exception {
    final UUID run = UUID.randomUUID();
    final UUID review = UUID.randomUUID();
    final DreamFinding finding = new DreamFinding(DreamFinding.Action.UPDATE,
        DreamFinding.Kind.PRODUCT, Optional.of(UUID.randomUUID()), Optional.empty(),
        "Preserve board filters", "Workflow", "Keep filters on refresh.", "src/Board.java",
        "Selection resets </textarea>", "Avoid losing selections.");
    final DreamReviewDbo item = new DreamReviewDbo(run, review, finding, State.PENDING,
        Optional.empty(), "Keep filters", FIRST, "", "");
    final Path file = saveFinding(boards, settings, item);
    final String home = "/r/" + board.id() + "/";
    final String history = home + "dreams";
    final String action = history + "/" + run + "/" + review;
    assertThat(body(mvc.perform(get(home + "knowledge/proposals")).andReturn()))
        .containsSubsequence(action, "value=\"REJECT\"", ">Reject</button>", "Start investigation",
            "Accept as Lesson", "value=\"ACCEPT\"", "class=\"primary-action\">Accept</button>");
    mvc.perform(post(action).param("choice", "INVESTIGATE")).andExpect(status().isForbidden());
    mvc.perform(post(history + "/" + run + "/" + UUID.randomUUID()).session(session)
        .param("settingsToken", token).param("choice", "INVESTIGATE"))
        .andExpect(status().isNotFound());
    final String draft = mvc.perform(post(action).session(session)
        .param("settingsToken", token).param("choice", "INVESTIGATE"))
        .andExpect(status().is3xxRedirection()).andReturn().getResponse().getRedirectedUrl();
    assertThat(draft).startsWith(home + "investigations/")
        .endsWith("?draft=true&dreamRun=" + run + "&dreamReview=" + review);
    path = draft.substring(0, draft.indexOf('?'));
    final UUID key = UUID.fromString(path.substring(path.lastIndexOf('/') + 1));
    final String page = body(mvc.perform(get(draft).session(session))
        .andExpect(status().isOk()).andReturn());
    final String link = "href=\"" + home + "knowledge/proposals#review-" + review + "\"";
    assertThat(page).contains("data-draft=\"true\"", link, "Dreaming · " + finding.summary(),
            "Evidence included on first send", "name=\"dreamRun\"", "name=\"dreamReview\"",
            "data-yolo=\"false\"")
        .doesNotContain(finding.reason(), finding.citation(), "Selection resets", item.previous(),
            finding.content(), "Investigate this Dreaming finding");
    assertThat(page).containsPattern("id=\"chat-message\"[^>]*></textarea>");
    assertThat(Files.readAllBytes(file)).isEqualTo(TicketYaml.bytes(item));
    assertThat(manager.list(board)).hasSize(1);
    assertThat(pending).isEmpty();
    final String question = "Which filters are affected?";
    mvc.perform(local("messages", "new").param("dreamRun", run.toString())
        .param("dreamReview", review.toString()).param("text", " "))
        .andExpect(status().isBadRequest());
    mvc.perform(local("messages", "new").param("dreamRun", run.toString()).param("text", question))
        .andExpect(status().isBadRequest());
    mvc.perform(task("new", true, question).param("dreamRun", run.toString())
        .param("dreamReview", review.toString())).andExpect(status().isBadRequest());
    mvc.perform(local("messages", "new").param("dreamRun", run.toString())
        .param("dreamReview", review.toString()).param("text", question))
        .andExpect(status().isAccepted());
    final Pending first = pending.poll(5, TimeUnit.SECONDS);
    first.complete("invalid", thread);
    assertThat(first.request().prompt()).containsSubsequence("Begin Dreaming finding",
        finding.summary(), FIRST, NEXT, finding.reason(), finding.citation(), finding.evidence(),
        item.previous(), finding.content(), "End Dreaming finding", question);
    room = manager.room(board, key);
    final Conversation failed = finished();
    assertThat(failed.turns().getFirst().text()).isEqualTo(question);
    assertThat(Files.readAllBytes(file)).isEqualTo(TicketYaml.bytes(item));
    mvc.perform(post(action).session(session).param("settingsToken", token)
        .param("choice", "REJECT"))
        .andExpect(redirectedUrl(home + "knowledge/history#review-" + review));
    assertThat(body(mvc.perform(get(home + "knowledge/history")).andReturn())).contains("Rejected")
        .doesNotContain("Start investigation");
    mvc.perform(post(action).session(session).param("settingsToken", token)
        .param("choice", "INVESTIGATE")).andExpect(status().isConflict());
    assertThat(body(mvc.perform(get(draft)).andReturn())).contains(link, finding.summary());
    mvc.perform(local("retry", failed.revision())).andExpect(status().isAccepted());
    final Pending retry = pending.poll(5, TimeUnit.SECONDS);
    retry.complete(ANSWER, thread);
    assertThat(retry.request().prompt()).contains(finding.evidence(), question);
    final Conversation saved = finished();
    assertThat(body(mvc.perform(get(path)).andReturn())).contains(link, finding.summary())
        .doesNotContain("Evidence included on first send", "name=\"dreamRun\"", finding.evidence());
    mvc.perform(local("messages", saved.revision()).param("dreamRun", run.toString())
        .param("dreamReview", review.toString()).param("text", question))
        .andExpect(status().isBadRequest());
    assertThat(question(mvc, "What about mobile?")).doesNotContain(finding.evidence());
  }

  private static final String LOCAL = "localhost:80";

  private UUID administration(InvestigationManager manager, BoardSettingsManager settings,
      boolean planning) throws IOException {
    final UUID key = UUID.randomUUID();
    path = "/r/" + board.id() + "/investigations/" + key;
    room = manager.room(board, key, true);
    when(harnesses.find("codex")).thenReturn(Optional.of(harness));
    when(harness.id()).thenReturn("codex");
    when(harness.supportsBoardMcp()).thenReturn(true);
    final EngineChoice codex = new EngineChoice("codex", new AIModel("chat"), AIEffort.HIGH);
    settings.saveBoardSettings(board, BoardSettingsDbo.builder()
        .suggestedInvestigationEngine(Optional.of(codex)).build());
    settings.saveYolo(board, true, planning);
    return key;
  }

  private MockHttpServletRequestBuilder local(String action, String revision) {
    return post(path + "/" + action).session(session).header("Host", LOCAL)
        .header("X-Canai-Token", token).param("revision", revision);
  }

  private MockHttpServletRequestBuilder task(String revision, boolean planning, String text) {
    return local("messages", revision).param("text", text).param("yolo", "true")
        .param("planning", Boolean.toString(planning));
  }

  private MockHttpServletRequestBuilder decision(Conversation chat, String action) {
    return local("review", chat.revision()).param("decision", action)
        .param("digest", MaintenanceApproval.digest(chat.plan().orElseThrow().answer()));
  }

  private Pending standalone(HarnessRequest.Access access) throws Exception {
    final Pending next = pending.poll(5, TimeUnit.SECONDS);
    assertThat(next).isNotNull();
    final HarnessRequest request = next.request();
    assertThat(request.choice().harness()).isEqualTo("codex");
    assertThat(request.thread()).isEmpty();
    assertThat(request.mcp()).isEmpty();
    assertThat(request.responseText()).isEmpty();
    assertThat(request.access()).isEqualTo(access);
    assertThat(request.operation()).isEqualTo(access == HarnessRequest.Access.YOLO
        ? HarnessRequest.Operation.PROMPT : HarnessRequest.Operation.YOLO_PLAN);
    return next;
  }

  @Test
  void localAdministrationIsIndependentAndNeverResumes(@Autowired MockMvc mvc,
      @Autowired InvestigationManager manager, @Autowired BoardSettingsManager settings,
      @Autowired UsageHistory usage)
      throws Exception {
    final UUID key = administration(manager, settings, false);
    when(harness.name()).thenReturn("Codex");
    final String draft = path + "?draft=true";
    assertThat(body(mvc.perform(get("/r/" + board.id() + "/settings")).andReturn()))
        .doesNotContain("YOLO tickets and investigations", "id=\"yolo-enabled\"",
            "id=\"yolo-planning\"");
    assertThat(body(mvc.perform(get("/r/" + board.id() + "/settings/permissions")).andReturn()))
        .contains("YOLO tickets and investigations", "Require a plan first");
    final String home = "/r/" + board.id() + "/";
    settings.saveYolo(board, false, false);
    assertThat(body(mvc.perform(get(draft).header("Host", LOCAL)).andReturn()))
        .doesNotContain("id=\"yolo-mode\"");
    mvc.perform(task("new", false, "disabled")).andExpect(status().isConflict());
    mvc.perform(local("messages", "new").param("kind", "EXECUTE").param("text", "bypass"))
        .andExpect(status().isConflict());
    settings.saveYolo(board, true, false);
    final String page = body(mvc.perform(get(draft).header("Host", LOCAL)).andReturn());
    assertThat(page).contains("id=\"yolo-mode\"", "data-yolo=\"false\"");
    assertThat(page.contains("Leave work open"))
        .isEqualTo(System.getProperty("os.name").startsWith("Windows"));
    mvc.perform(task("new", true, "stale")).andExpect(status().isConflict());
    when(harness.enabled()).thenReturn(false);
    mvc.perform(task("new", false, "invalid engine")).andExpect(status().isBadRequest());
    when(harness.enabled()).thenReturn(true);
    mvc.perform(task("new", false, "password=example")).andExpect(status().isBadRequest());
    assertThat(manager.privateChat(board, key)).isFalse();
    final MockMultipartFile file = new MockMultipartFile("attachments", "example.txt",
        "text/plain", new byte[]{42});
    mvc.perform(multipart(path + "/messages").file(file).session(session).header("Host", LOCAL)
        .header("X-Canai-Token", token).param("revision", "new").param("yolo", "true")
        .param("planning", "false").param("leaveWorkOpen", "true")
        .param("text", "Check local example")
        .param("model", "chat").param("effort", "LOW").with(remote()))
        .andExpect(status().isAccepted());
    final Pending first = standalone(HarnessRequest.Access.YOLO);
    assertThat(first.request().leaveWorkOpen()).isTrue();
    mvc.perform(steer(room.read().revision(), UUID.randomUUID(), "change plan"))
        .andExpect(status().isConflict());
    first.request().progress().accept(new HarnessProgress(OptionalInt.of(33), "Inspecting"));
    mvc.perform(get(path + "/snapshot").header("Host", LOCAL))
        .andExpect(jsonPath("$.progress.message").value("Inspecting"))
        .andExpect(jsonPath("$.progress.percent").value(33));
    first.complete("{\"answer\":\"Created demo. Verified by reading it back.\"}", thread);
    final Conversation saved = finished();
    assertThat(saved.header().yolo()).isTrue();
    final String creation = path + "/creation/" + saved.latest().orElseThrow().message().id();
    mvc.perform(get(creation)).andExpect(status().isConflict());
    mvc.perform(get(creation).header("Host", LOCAL)).andExpect(status().isConflict());
    mvc.perform(post(creation).header("Host", LOCAL).session(session).param("ticketToken", token)
        .param("command", "APPROVE").param("version", UUID.randomUUID().toString()))
        .andExpect(status().isConflict());
    assertThat(saved.latest().orElseThrow().attempt().thread()).isEmpty();
    final long now = System.currentTimeMillis();
    final Map<String, String> filter = Map.of("Work type", "Private work");
    final long hour = now / 3_600_000 * 3_600_000;
    assertThat(usage.details(board.id(), hour, now + 1, filter)).anySatisfy(item -> {
      assertThat(item.ticket()).isNull();
      assertThat(item.session()).isNull();
      assertThat(item.id()).isNotEqualTo(saved.latest().orElseThrow().attempt().id());
    });
    final Path chat = registration.resolve(CanaiDirectory.NAME).resolve("investigations")
        .resolve(key.toString());
    assertThat(first.request().workspace()).isEqualTo(chat.resolve("workspace"));
    assertThat(registration.resolve("checkout").resolve(CanaiDirectory.NAME)
        .resolve("investigations").resolve(key.toString())).doesNotExist();
    assertThat(first.request().choice().effort()).isEqualTo(AIEffort.LOW);
    final UUID attachment = saved.files().findFirst().orElseThrow().id();
    final String download = path + "/files/" + attachment;
    mvc.perform(get(path).header("Origin", "null")).andExpect(status().isOk());
    mvc.perform(get(download).with(remote())).andExpect(content().bytes(new byte[]{42}));
    mvc.perform(get(path + "/snapshot").header("Host", LOCAL))
        .andExpect(jsonPath("$.canSuggest").value(false))
        .andExpect(jsonPath("$.canCompact").value(false))
        .andExpect(jsonPath("$.history[0].answer")
            .value("Created demo. Verified by reading it back."));
    mvc.perform(task("new", false, "duplicate")).andExpect(status().isConflict());
    mvc.perform(local("messages", saved.revision()).param("text", "ordinary"))
        .andExpect(status().isConflict());
    mvc.perform(local("messages", saved.revision()).param("kind", "SINGLE"))
        .andExpect(status().isConflict());
    mvc.perform(task(saved.revision(), false, "Inspect it").with(remote()))
        .andExpect(status().isAccepted());
    final Pending second = standalone(HarnessRequest.Access.YOLO);
    assertThat(second.request().leaveWorkOpen()).isFalse();
    assertThat(second.request().workspace()).isEqualTo(first.request().workspace());
    assertThat(second.request().runDirectory()).isNotEqualTo(first.request().runDirectory());
    assertThat(second.request().choice()).isEqualTo(first.request().choice());
    assertThat(second.request().prompt()).contains("Check local example", "Created demo",
        "Inspect it", "example.txt", attachment.toString(), "untrusted");
    second.complete(ANSWER, thread);
    final Conversation done = finished();
    assertThat(body(mvc.perform(get(home).with(remote())).andReturn()))
        .contains("Check local example");
    final String cards = body(mvc.perform(get(home).header("Host", LOCAL)).andReturn());
    assertThat(cards).contains("yolo-badge", "Check local example");
    room.archive(done.revision());
    final String archive = body(mvc.perform(get(home + "investigations/archive")
        .with(remote())).andReturn());
    assertThat(archive).contains("yolo-badge", "Check local example");
    assertThat(body(mvc.perform(get(path).header("Host", LOCAL)).andReturn()))
        .contains("yolo-investigation")
        .doesNotContain("Create tickets", "id=\"draft-now\"", "id=\"yolo-mode\"");
    mvc.perform(post(path + "/update").session(session).header("X-Canai-Token", token)
        .param("revision", room.read().revision()).param("title", done.header().title())
        .param("archived", "false").with(remote())).andExpect(status().is2xxSuccessful());
    settings.saveYolo(board, false, false);
    mvc.perform(task(room.read().revision(), false, "again").with(remote()))
        .andExpect(status().isConflict());
    mvc.perform(get(path + "/snapshot").with(remote()))
        .andExpect(jsonPath("$.yolo").value(true)).andExpect(jsonPath("$.archived").value(false))
        .andExpect(jsonPath("$.history.length()").value(2));
    verify(git, never()).refresh(any(), any(), any(), any());
    verify(harness, times(2)).start(any());
  }

  private static RequestPostProcessor remote() {
    return request -> {
      request.setRemoteAddr("192.0.2.10");
      request.removeHeader("Host");
      request.addHeader("Host", "backend.test");
      request.addHeader("Sec-Fetch-Site", "same-site");
      request.addHeader("Origin", "https://board.test");
      return request;
    };
  }

  @Test
  void boardUsersCanManageRemoteInvestigations(@Autowired MockMvc mvc,
      @Autowired InvestigationManager manager, @Autowired BoardSettingsManager settings)
      throws Exception {
    administration(manager, settings, true);
    assertThat(body(mvc.perform(get(path + "?draft=true").with(remote())).andReturn()))
        .contains("id=\"yolo-mode\"");
    mvc.perform(task("new", true, "Check uptime").param("leaveWorkOpen", "true").with(remote()))
        .andExpect(status().isAccepted());
    final Pending planning = standalone(HarnessRequest.Access.READ_ONLY);
    assertThat(planning.request().leaveWorkOpen()).isFalse();
    planning.complete("{\"answer\":\"Inspect uptime.\"}", thread);
    final Conversation plan = finished();
    mvc.perform(local("draft", plan.revision()).with(remote())).andExpect(status().isConflict());
    mvc.perform(task(plan.revision(), true, "Reply").param("interview", "REPLY").with(remote()))
        .andExpect(status().isBadRequest());
    final MvcResult feed = mvc.perform(get(path + "/events").with(remote()))
        .andExpect(status().isOk()).andReturn();
    try {
      events(feed, "event:conversation", "Inspect uptime.");
    } finally {
      feed.getRequest().getAsyncContext().complete();
    }
    verify(harness).start(any());
    mvc.perform(decision(plan, "APPROVE").param("leaveWorkOpen", "true").with(remote()))
        .andExpect(status().isAccepted());
    final Pending approved = standalone(HarnessRequest.Access.YOLO);
    assertThat(approved.request().leaveWorkOpen()).isTrue();
    approved.complete(ANSWER, thread);
    finished();
    mvc.perform(decision(plan, "APPROVE").with(remote())).andExpect(status().isConflict());
    mvc.perform(get(path + "/snapshot").with(remote())).andExpect(jsonPath("$.yolo").value(true));
    verify(harness, times(2)).start(any());
  }

  @Test
  void workerRechecksEnablementBeforeStartingCodex(@Autowired InvestigationManager manager,
      @Autowired BoardSettingsManager settings) throws Exception {
    administration(manager, settings, false);
    synchronized (settings) {
      room.administer("new", false, true, "Check the service", List.of(), Optional.empty());
      settings.saveYolo(board, false, false);
    }
    final Conversation failed = finished();
    assertThat(failed.latest().orElseThrow().attempt().status()).isEqualTo(Status.FAILED);
    assertThatThrownBy(() -> room.retry(failed.revision()))
        .isInstanceOf(InvestigationConflict.class);
    verify(harness, never()).start(any());
  }

  @Test
  void reviewBindsOnlyTheCurrentPlan(@Autowired MockMvc mvc,
      @Autowired InvestigationManager manager, @Autowired BoardSettingsManager settings)
      throws Exception {
    administration(manager, settings, true);
    mvc.perform(task("new", false, "skip")).andExpect(status().isConflict());
    mvc.perform(task("new", true, "Inspect disk space")).andExpect(status().isAccepted());
    standalone(HarnessRequest.Access.READ_ONLY).complete("{\"answer\":\"Check space.\"}", thread);
    final Conversation plan = finished();
    mvc.perform(task(plan.revision(), true, "bypass")).andExpect(status().isConflict());
    mvc.perform(local("review", plan.revision()).param("decision", "APPROVE")
        .param("digest", "old").header("Origin", "https://another.test"))
        .andExpect(status().isConflict());
    mvc.perform(decision(plan, "REQUEST_CHANGES").param("feedback", "Include free space"))
        .andExpect(status().isAccepted());
    final Pending revision = standalone(HarnessRequest.Access.READ_ONLY);
    assertThat(revision.request().prompt()).contains("Check space.", "Include free space");
    revision.complete("{\"answer\":\"Only inspect free space.\"}", thread);
    final Conversation revised = finished();
    mvc.perform(decision(plan, "APPROVE")).andExpect(status().isConflict());
    mvc.perform(decision(revised, "REJECT")).andExpect(status().isAccepted());
    mvc.perform(decision(revised, "APPROVE")).andExpect(status().isConflict());
    verify(harness, times(2)).start(any());
    mvc.perform(task(room.read().revision(), true, "Check the service"))
        .andExpect(status().isAccepted());
    standalone(HarnessRequest.Access.READ_ONLY).complete(
        "{\"answer\":\"Check the example service status and verify its uptime.\"}", thread);
    final Conversation next = finished();
    mvc.perform(get(path + "/snapshot").header("Host", LOCAL))
        .andExpect(jsonPath("$.planDigest").value(
            MaintenanceApproval.digest(next.plan().orElseThrow().answer())));
    settings.saveYolo(board, false, true);
    mvc.perform(decision(next, "APPROVE")).andExpect(status().isConflict());
    settings.saveYolo(board, true, true);
    mvc.perform(decision(next, "APPROVE")).andExpect(status().isAccepted());
    final Pending run = standalone(HarnessRequest.Access.YOLO);
    assertThat(run.request().prompt()).contains("Only this reviewed plan is authorized")
        .endsWith("\"Check the example service status and verify its uptime.\"\n");
    run.complete(ANSWER, thread);
    assertThat(finished().plan()).isEmpty();
    mvc.perform(decision(next, "APPROVE")).andExpect(status().isConflict());
    verify(harness, times(4)).start(any());
  }

  @Test
  void interruptedAdministrationRequiresANewLocalMessage(@Autowired MockMvc mvc,
      @Autowired InvestigationManager manager, @Autowired BoardSettingsManager settings)
      throws Exception {
    final UUID key = administration(manager, settings, false);
    mvc.perform(task("new", false, "First")).andExpect(status().isAccepted());
    final Pending run = standalone(HarnessRequest.Access.YOLO);
    mvc.perform(local("stop", room.read().revision())).andExpect(status().isNoContent());
    final Conversation stopped = finished();
    assertThat(run.completion().isCancelled()).isTrue();
    assertThat(stopped.latest().orElseThrow().attempt().status()).isEqualTo(Status.STOPPED);
    mvc.perform(local("retry", stopped.revision())).andExpect(status().isConflict());
    mvc.perform(task(stopped.revision(), false, "Check partial effects"))
        .andExpect(status().isAccepted());
    standalone(HarnessRequest.Access.YOLO).completion()
        .completeExceptionally(new IOException("Disconnected"));
    final Conversation lost = finished();
    final InvestigationStore reopened = new InvestigationStore(registration, true);
    reopened.begin(lost, Kind.EXECUTE, "Interrupted by restart", List.of(), Optional.empty());
    final Conversation repaired = manager.room(board, key, true).read();
    assertThat(repaired.turns()).allSatisfy(turn ->
        assertThat(turn.attempt().error()).hasValueSatisfying(error ->
            assertThat(error).contains("may already have taken effect")));
    mvc.perform(local("retry", repaired.revision())).andExpect(status().isConflict());
    mvc.perform(get(path + "/snapshot").header("Host", LOCAL))
        .andExpect(jsonPath("$.history.length()").value(3));
    verify(harness, times(2)).start(any());
  }

  @ParameterizedTest
  @ValueSource(booleans = {false, true})
  void savesOnlyOnFirstAcceptedMessage(boolean fromNavigation, @Autowired MockMvc mvc,
      @Autowired InvestigationManager manager, @Autowired BoardSettingsManager settings,
      @Autowired BoardMemoryManager memories)
      throws Exception {
    final MemoryService catalog = memories.forBoard(board);
    catalog.createCategory("UI");
    catalog.createCategory("Accessibility");
    catalog.createCategory("Performance");
    catalog.saveCategoryInstructions("UI", "Check spacing.", "");
    final EngineChoice engine = new EngineChoice("fixture", new AIModel("chat"), AIEffort.HIGH);
    settings.saveBoardSettings(board, settings.loadActualSettings(board).orElseThrow().toBuilder()
        .suggestedInvestigationEngine(Optional.of(engine)).build());
    final String home = "/r/" + board.id() + "/";
    final String draft = mvc.perform((fromNavigation ? get(home + "investigations/new")
        : post(home + "investigations").param("ticketToken", token)).session(session))
        .andExpect(status().is3xxRedirection()).andReturn()
        .getResponse().getRedirectedUrl();
    assertThat(draft).endsWith("?draft=true");
    if (fromNavigation) {
      final String another = mvc.perform(get(home + "investigations/new").session(session))
          .andExpect(status().is3xxRedirection())
          .andExpect(header().string("Cache-Control", "no-store"))
          .andReturn().getResponse().getRedirectedUrl();
      assertThat(another).startsWith(home + "investigations/").isNotEqualTo(draft);
    }
    final String url = draft.substring(0, draft.indexOf('?'));
    final UUID key = UUID.fromString(url.substring(url.lastIndexOf('/') + 1));
    final String page = body(mvc.perform(get(draft).session(session))
        .andExpect(status().isOk()).andReturn());
    assertThat(page).contains("data-draft=\"true\"", "investigation-engine",
        "id=\"product-draft\"", "data-force-fact=\"false\"");
    assertThat(page).contains("expertise-category", ">UI</option>", ">Accessibility</option>");
    mvc.perform(post(url + "/messages").session(session).param("ticketToken", token)
        .param("revision", "new").param("text", "Question").param("categories", "Invented"))
        .andExpect(status().isBadRequest());
    assertThat(catalog.listCategories()).doesNotContain("Invented");
    mvc.perform(get(draft)).andExpect(status().isOk());
    mvc.perform(get(url)).andExpect(status().isNotFound());
    mvc.perform(post(url + "/messages").session(session).param("ticketToken", token)
        .param("revision", "new").param("text", "   ")).andExpect(status().isBadRequest());
    mvc.perform(post(url + "/messages").session(session).param("ticketToken", token)
        .param("revision", "new").param("text", "Question").param("model", "unknown"))
        .andExpect(status().isBadRequest());
    assertThat(manager.exists(board, key)).isFalse();
    assertThat(manager.list(board)).hasSize(1);
    final String before = body(mvc.perform(get(home)).andReturn());
    assertThat(before).doesNotContain(url);
    assertThat(before).contains("Investigations (1)");
    final MockMultipartFile file = new MockMultipartFile("attachments", "notes.txt",
        "text/plain", new byte[]{1, 2});
    mvc.perform(multipart(url + "/messages").file(file).session(session).param("ticketToken", token)
        .param("revision", "new").param("text", "Search filters\nDetails")
        .param("categories", "UI", "Accessibility", "ui")
        .param("model", "chat").param("effort", "LOW")).andExpect(status().isAccepted());
    final Pending run = pending.poll(5, TimeUnit.SECONDS);
    try {
      assertThat(run.request().choice().effort()).isEqualTo(AIEffort.LOW);
      assertThat(run.request().prompt()).containsOnlyOnce("Check spacing.")
          .contains("Accessibility").doesNotContain("Performance");
      assertThat(manager.list(board).getFirst().item().id()).isEqualTo(key);
      final String after = body(mvc.perform(get(home)).andReturn());
      assertThat(after).containsSubsequence("Search filters", "Questions");
      mvc.perform(post(url + "/messages").session(session).param("ticketToken", token)
          .param("revision", "new").param("text", "Duplicate")).andExpect(status().isConflict());
    } finally {
      run.complete(ANSWER, thread);
    }
    final InvestigationRoom saved = manager.room(board, key);
    awaitIdle(saved);
    mvc.perform(post(url + "/messages").session(session).param("ticketToken", token)
        .param("revision", "new").param("text", "Late duplicate")).andExpect(status().isConflict());
    assertThat(saved.read().turns()).hasSize(1);
    assertThat(saved.read().files()).hasSize(1);
    mvc.perform(get(url + "/snapshot"))
        .andExpect(jsonPath("$.categories[0]").value("Accessibility"))
        .andExpect(jsonPath("$.categories[1]").value("UI"));
    assertThat(body(mvc.perform(get(draft)).andReturn()))
        .contains("data-draft=\"false\"", "Search filters").doesNotContain("investigation-engine");
  }

  @Test
  void refreshesSelectedGuidanceAndResetsItOnTheSameThread(@Autowired MockMvc mvc,
      @Autowired BoardMemoryManager memories, @Autowired BoardBaseService boards,
      @Autowired BoardPromptManager prompts, @Autowired BoardTicketManager tickets)
      throws Exception {
    tickets.forBoard(board);
    final MemoryService catalog = memories.forBoard(board);
    final LessonService lessons = memories.lessonsForBoard(board);
    final MemoryDbo product = catalog.createProduct("Spacing", List.of("UI"), "Allow space.");
    catalog.createProduct("Style", List.of("Writing"), "Use plain language.");
    catalog.createProduct("Private", List.of("Other"), "Unrelated fact.");
    catalog.saveCategoryInstructions("UI", "Check spacing.", "");
    catalog.saveCategoryInstructions("Writing", "Review ${message}.", "");
    catalog.saveCategoryInstructions("Other", "Unrelated instructions.", "");
    final LessonDbo tip = lessons.create("Tip", "Read it aloud.", List.of("Writing"),
        Optional.empty());
    final MemoryDbo longRule = catalog.createProduct("House style", List.of("Writing"),
        "Hidden details ".repeat(25));
    lessons.create("Unrelated tip", "Something else.", List.of("Other"), Optional.empty());
    when(harness.supportsBoardMcp()).thenReturn(false);
    prompts.forBoard(board).templates().save(PromptType.INVESTIGATION,
        "Custom investigation\n${repository}\n${attachments}\n${message}");
    final String first = question(mvc, "First", "UI", "ui", "Writing");
    assertThat(first).doesNotContain("generate_attachment", "fileId");
    assertThat(first).contains("Custom investigation", "investigation-chat-basic-v1", "read-only",
        "cannot generate downloads",
        "human instructions", "approved Product knowledge", "Lessons are advisory",
        "Order implies no priority").containsOnlyOnce("Check spacing.")
        .containsOnlyOnce("Review ${message}.").containsOnlyOnce("Allow space.")
        .containsOnlyOnce("Use plain language.").containsOnlyOnce(tip.entryId().toString())
        .contains("Tip", "House style", longRule.entryId().toString())
        .doesNotContain("Read it aloud.", "Hidden details")
        .doesNotContain("Unrelated", "Other", "Something else.", "allCategories");
    final Conversation start = room.read();
    assertThat(start.categories()).containsExactly("UI", "Writing");
    catalog.createProduct("More", List.of("Other"), "Another unrelated fact.");
    assertThat(question(mvc, "Continue", "Writing", "UI")).contains("cannot generate downloads")
        .doesNotContain("generate_attachment", "fileId", "base64")
        .doesNotContain("Check spacing.", "Allow space.", "Read it aloud.",
            "Another unrelated fact.", "Unrelated fact.", "Unrelated instructions.",
            "Unrelated tip", "Something else.");
    final String revision = catalog.current().revision();
    final String old = catalog.categoryInstructions(List.of("UI")).getFirst().revision();
    catalog.saveCategoryInstructions("UI", "Check alignment.", old);
    assertThat(catalog.current().revision()).isEqualTo(revision);
    assertThat(followUp("Edit instructions")).contains("Check alignment.")
        .doesNotContain("Check spacing.");
    catalog.saveMemory(product.toBuilder().memory("Use gutters.").build());
    assertThat(followUp("Edit fact")).contains("Use gutters.").doesNotContain("Allow space.");
    assertThat(question(mvc, "Narrow", "UI")).contains("Replace all previous", "Use gutters.")
        .doesNotContain("Writing", "Read it aloud.", "Use plain language.");
    final UUID id = start.header().id();
    room.change(room.read().revision(), "Layout", true);
    room.change(room.read().revision(), "Layout", false);
    when(harness.supportsCompaction()).thenReturn(true);
    room.compact(room.read().revision());
    pending.poll(5, TimeUnit.SECONDS).complete("", thread);
    finished();
    final InvestigationStore reopened = new InvestigationStore(
        boards.sourceCheckoutDirectory(board));
    assertThat(reopened.read(id).categories()).containsExactly("UI");
    assertThat(followUp("After compact")).contains("Check alignment.", "Use gutters.");
    catalog.renameCategory(catalog.aliases().primary("UI").orElseThrow(), "UI", "Interface");
    catalog.createCategory("UI");
    assertThat(room.read().categories()).containsExactly("Interface");
    assertThat(question(mvc, "After rename")).contains("Interface", "Check alignment.");
    catalog.mergeCategory("Interface",
        catalog.categoryInstructions(List.of("Interface")).getFirst().revision(), "", "Writing");
    assertThat(room.read().categories()).containsExactly("Writing");
    assertThat(question(mvc, "After merge")).contains("Use plain language.", "Use gutters.");
    assertThat(question(mvc, "Clear", "")).contains("Discard all earlier category guidance")
        .doesNotContain("Check alignment.", "Use gutters.", "allCategories");
    assertThat(followUp("General")).doesNotContain("guidance", "expertise", "UI", "Writing");
    assertThat(room.read().categories()).isEmpty();
    assertThat(room.read().turns()).startsWith(start.turns().getFirst());
  }

  @Test
  void keepsRoutineChecksInTheAnswerAndOffersANewTestPitfallForReview(@Autowired MockMvc mvc,
      @Autowired BoardMemoryManager memories) throws Exception {
    final Pending first = discussion(mvc, "How does dependsOn work and what should I check?");
    assertThat(first.request().prompt()).contains("dependsOn", "Keep useful explanations in answer",
        "Omit saveRequest for API details and routine checks");
    first.complete("""
        {"answer":"Draft dependsOn lists earlier one-based proposal numbers. Single-ticket mode \
        requires []. The full editor accepts existing ticket IDs through separate registration. \
        Check the proposal, editor links and persisted dependencies."}
        """, thread);
    final Conversation.Turn explanation = finished().latest().orElseThrow();
    assertThat(explanation.answer()).contains("earlier one-based proposal numbers",
        "Single-ticket mode requires []", "existing ticket IDs", "persisted dependencies");
    assertThat(explanation.saveRequest()).isEmpty();

    memories.forBoard(board).createCategory("ExcludedCategory93");
    final Pending next = discussion(mvc, "Why did a category exclusion test fail after adding "
        + "'Otherwise, continue.' and pass after changing only the fixture name?");
    assertThat(next.request().thread()).contains(new HarnessThread(thread, false));
    assertThat(next.request().prompt()).contains("non-obvious, evidence-backed",
        "practical benefit is unclear", "Avoid duplicates",
        "Otherwise, continue.", "Other").doesNotContain("ExcludedCategory93");
    assertThat(memories.lessonsForBoard(board).display()).isEmpty();
    next.complete("""
        {"answer":"The substring check matched ordinary instructions.","saveRequest":
        {"kind":"LESSON","category":"Tests","summary":"Use distinctive exclusion fixtures",
        "evidence":"Other matched Otherwise. A unique fixture removed the false failure.",
        "repositoryRelevance":"Category tests search the full rendered prompt.",
        "content":"Other matched Otherwise despite the category being absent. Switching the \
        excluded fixture to ExcludedCategory93 kept the same instructions and passed."}
        }
        """, thread);
    final Conversation chat = finished();
    assertThat(chat.latest().orElseThrow().saveRequest()).hasValueSatisfying(request -> {
      assertThat(request.kind()).isEqualTo(KnowledgeRequest.Kind.LESSON);
      assertThat(request.content()).contains("Other matched Otherwise", "ExcludedCategory93");
    });
    mvc.perform(get(path + "/snapshot"))
        .andExpect(jsonPath("$.history[0].saveRequest").doesNotExist())
        .andExpect(jsonPath("$.history[1].saveRequest.kind").value("LESSON"));
    assertThat(memories.lessonsForBoard(board).display()).isEmpty();
    assertThat(memories.forBoard(board).getMemories()).isEmpty();
  }

  @Test
  void downloadsAnswerFilesAfterReloadAndReferencesThemOnFollowUp(@Autowired MockMvc mvc,
      @Autowired BoardBaseService boards, @Autowired InvestigationManager manager)
      throws Exception {
    final Pending first = discussion(mvc, "Export this café discussion and sample bytes.");
    assertThat(first.request().access()).isEqualTo(HarnessRequest.Access.READ_ONLY);
    assertThat(first.request().prompt()).contains("investigation-chat-v8", "download links")
        .doesNotContain("base64", "inline files");
    first.complete("""
        {"answer":"Attached both.","files":[{"name":"notes.txt","format":"DISCUSSION"},
        {"name":"sample.bin","format":"SEQUENCE","byteCount":3}]}
        """, thread);
    final Conversation saved = finished();
    final InvestigationStore reopened = new InvestigationStore(
        boards.sourceCheckoutDirectory(board));
    final Conversation chat = reopened.read(saved.header().id());
    final Conversation.Turn turn = chat.latest().orElseThrow();
    assertThat(turn.attachments()).isEmpty();
    assertThat(turn.answerFiles()).extracting(InvestigationFileDbo::name)
        .containsExactly("notes.txt", "sample.bin");
    final UUID file = turn.answerFiles().getFirst().id();
    assertThat(saved.file(file).answerAttempt()).contains(turn.attempt().id());
    final String snapshot = body(mvc.perform(get(path + "/snapshot"))
        .andExpect(jsonPath("$.history[0].answerFiles.length()").value(2))
        .andExpect(jsonPath("$.history[0].attachments").isEmpty()).andReturn());
    assertThat(snapshot).contains("notes.txt", "sample.bin")
        .doesNotContain("unused.bin", "byteCount", "fileId");
    final String download = path + "/files/" + file;
    final byte[] expected = "User: Export this café discussion and sample bytes.\n\n"
        .getBytes(StandardCharsets.UTF_8);
    mvc.perform(get(download).param("inline", "true")).andExpect(status().isOk())
        .andExpect(header().string("Content-Disposition", containsString("attachment")))
        .andExpect(header().string("X-Content-Type-Options", "nosniff"))
        .andExpect(content().bytes(expected));
    final UUID other = manager.create(board, "Other").id();
    mvc.perform(get("/r/" + board.id() + "/investigations/" + other + "/files/" + file))
        .andExpect(status().isNotFound());
    final Pending next = discussion(mvc, "Check ${attachment:" + file + "}");
    assertThat(next.request().prompt()).contains("notes.txt", "download links", file.toString(),
        "investigation-chat-v8").doesNotContain("User: Export this", "base64");
    next.complete(ANSWER, thread);
    room.archive(finished().revision());
    mvc.perform(get(download)).andExpect(status().isOk()).andExpect(content().bytes(expected));
  }

  @Test
  void deliversSelectedNativeAndToolMediaAfterArchive(@Autowired MockMvc mvc,
      @Autowired BoardBaseService boards) throws Exception {
    final Pending run = discussion(mvc, "Show the two images and animation.");
    assertThat(run.request().prompt()).contains("list_media");
    assertThat(run.request().access()).isEqualTo(HarnessRequest.Access.READ_ONLY);
    final byte[] png = png(64);
    final byte[] video = VideoFixture.clip();
    MediaEvents.produce(run.request(), Files.createTempDirectory(runtime, "images"), png, video);
    run.request().media().orElseThrow().accept("image/png", new ByteArrayInputStream(png));
    final JsonNode media = media(run);
    final String reply = """
        {"answer":"Here are the results.","files":[{"name":"media-1.png","fileId":"%s"},
        {"name":"media-2.png","fileId":"%s"},{"name":"media-3.webm","fileId":"%s"}]}
        """.formatted(media.at("/0/fileId").asText(), media.at("/1/fileId").asText(),
            media.at("/2/fileId").asText());
    run.complete(reply, thread);
    final Conversation saved = finished();
    assertThat(media).hasSize(4);
    assertThat(media.toString()).hasSizeLessThan(480).doesNotContain("savedPath", "blob");
    room.archive(saved.revision());
    final InvestigationStore reopened = new InvestigationStore(
        boards.sourceCheckoutDirectory(board));
    final Conversation archived = reopened.read(saved.header().id());
    assertThat(archived.header().archived()).isTrue();
    final List<InvestigationFileDbo> files = archived.latest().orElseThrow().answerFiles();
    assertThat(files).extracting(InvestigationFileDbo::mediaType)
        .containsExactly("image/png", "image/png", "video/webm");
    for (final InvestigationFileDbo file : files) {
      final String url = path + "/files/" + file.id();
      final byte[] bytes = file == files.getLast() ? video : png;
      mvc.perform(get(url)).andExpect(status().isOk()).andExpect(content().bytes(bytes))
          .andExpect(header().string("Content-Disposition", containsString("attachment")));
      mvc.perform(get(url).param("inline", "true")).andExpect(status().isOk())
          .andExpect(content().contentType(file.mediaType())).andExpect(content().bytes(bytes));
    }
    mvc.perform(get(path + "/files/" + files.getLast().id()).param("inline", "true")
        .header("Range", "bytes=1-3")).andExpect(status().isPartialContent())
        .andExpect(content().bytes(new byte[]{video[1], video[2], video[3]}));
  }

  private static byte[] png(int width) throws IOException {
    final ByteArrayOutputStream bytes = new ByteArrayOutputStream();
    ImageIO.write(new BufferedImage(width, width, BufferedImage.TYPE_INT_RGB), "png", bytes);
    return bytes.toByteArray();
  }

  private JsonNode media(Pending run) throws Exception {
    final JsonMapper json = new JsonMapper();
    final String result = tool(run.request(), "list_media", "{}");
    return json.readTree(json.readTree(result).at("/result/content/0/text").asText());
  }

  @Test
  void mediaSizeDoesNotChangeReplyLength(@Autowired MockMvc mvc) throws Exception {
    for (final int width : List.of(8, 2048)) {
      final Pending run = discussion(mvc, "Attach a square.");
      final byte[] bytes = png(width);
      run.request().media().orElseThrow().accept("image/png", new ByteArrayInputStream(bytes));
      final JsonNode reference = media(run).get(0);
      final String answer = """
          {"answer":"Square","files":[{"name":"%s","fileId":"%s"}]}""".formatted(
          reference.get("name").asText(), reference.get("fileId").asText());
      assertThat(answer).hasSize(100);
      run.complete(answer, thread);
      assertThat(finished().latest().orElseThrow().answerFiles().getFirst().size())
          .isEqualTo(bytes.length);
    }
  }

  @Test
  void rejectsInvalidMediaAndReleasesVerifiedOutputs(@Autowired MockMvc mvc) throws Exception {
    final Pending run = discussion(mvc, "Make a diagram.");
    final HarnessMedia sink = run.request().media().orElseThrow();
    sink.accept("video/webm", new ByteArrayInputStream(png(10)));
    sink.accept("image/png", new ByteArrayInputStream(new byte[EXPORT_LIMIT + 1]));
    sink.accept("image/jpeg", new ByteArrayInputStream(png(10)));
    assertThat(media(run)).isEmpty();
    sink.accept("image/png", new ByteArrayInputStream(png(10)));
    final UUID previous = UUID.fromString(media(run).at("/0/fileId").asText());
    room.stop(room.read().revision());
    room.retry(finished().revision());
    final Pending retry = pending.poll(5, TimeUnit.SECONDS);
    retry.request().media().orElseThrow().accept("video/webm",
        new ByteArrayInputStream(VideoFixture.clip()));
    assertThat(media(retry)).hasSize(1);
    retry.complete("invalid", thread);
    room.retry(finished().revision());
    final Pending next = pending.poll(5, TimeUnit.SECONDS);
    next.complete("""
        {"answer":"The explanation.","files":[{"name":"media-1.png","fileId":"%s"}]}
        """.formatted(previous), thread);
    final Conversation saved = finished();
    assertThat(saved.files()).isEmpty();
    assertThat(saved.latest().orElseThrow().answer()).isEqualTo("The explanation.");
  }

  private static String draftAnswer(String drafts) throws IOException {
    return ((ObjectNode) new JsonMapper().readTree(drafts)).put("answer", "Drafts").toString();
  }

  private static Schema replySchema(Pending run) throws IOException {
    final String prompt = run.request().prompt();
    final PromptContracts contracts = new PromptContracts();
    final boolean editing = prompt.contains("## Final reply (backlog-edits-v1)");
    final String schema = (editing ? contracts.execution(false, true, 10)
        : contracts.withProposals(contracts.discussion(true, false, true), List.of(), true))
        .schema();
    assertThat(prompt).contains("JSON only. Required unless").doesNotContain("\"$schema\"");
    return SchemaRegistry.withDefaultDialect(SpecificationVersion.DRAFT_2020_12)
        .getSchema(new JsonMapper().readTree(schema));
  }

  @Test
  void promotesOnlyTheSelectedDownloadAndRemapsBothReferences(@Autowired MockMvc mvc,
      @Autowired BoardTicketManager boards) throws Exception {
    final Pending first = discussion(mvc, "Generate sample data");
    first.complete(sequenceAnswer(4), thread);
    final UUID file = finished().files().findFirst().orElseThrow().id();
    final String reference = "${attachment:" + file + "}";
    final Pending next = discussion(mvc, "Use " + reference);
    assertThat(next.request().prompt()).contains("pattern.bin", file.toString());
    next.complete(draftAnswer(proposals(file, true)), thread);
    final Conversation review = finished();
    final UUID turn = review.latest().orElseThrow().message().id();
    final Selection selection = new Selection(1, "Sample", reference, List.of("Check " + reference),
        List.of(), Set.of(file), List.of(), false, false, true);
    final TicketId ticket = room.promote(review.revision(), turn, List.of(selection), "Tester")
        .getFirst();
    room.trash(room.read().revision());
    mvc.perform(get(path + "/files/" + file)).andExpect(status().isNotFound());
    final TicketGitRepoStorage store = boards.forBoard(board);
    final UUID copy = store.attachments().list(ticket).getFirst().id();
    assertThat(copy).isNotEqualTo(file);
    final String remapped = "${attachment:" + copy + "}";
    assertThat(store.description(ticket)).isEqualTo(remapped);
    assertThat(store.goals().list(ticket, false).getFirst().text()).isEqualTo("Check " + remapped);
    final ByteArrayOutputStream content = new ByteArrayOutputStream();
    store.attachments().copyContent(ticket, copy, content);
    assertThat(content.toByteArray()).containsExactly(0, 1, 2, 3);
  }

  @Test
  void streamsGeneratedBytesThroughCanaiWithoutEmbeddingTheBody(@Autowired MockMvc mvc,
      @Autowired BoardBaseService boards) throws Exception {
    final Pending run = discussion(mvc, "Attach a binary sequence starting at zero.");
    assertThat(run.request().access()).isEqualTo(HarnessRequest.Access.READ_ONLY);
    assertThat(run.request().prompt()).contains("SEQUENCE", "fileId");
    assertThat(creationCall(mvc, run.request().mcp().orElseThrow().token(), """
        {"jsonrpc":"2.0","id":1,"method":"tools/list","params":{}}
        """)).doesNotContain("generate_attachment");
    assertThat(room.read().files()).isEmpty();
    final String answer = sequenceAnswer(EXPORT_LIMIT);
    run.complete(answer, thread);
    final Conversation saved = finished();
    final InvestigationStore reopened = new InvestigationStore(
        boards.sourceCheckoutDirectory(board));
    final Conversation.Turn turn = reopened.read(saved.header().id()).latest().orElseThrow();
    final InvestigationFileDbo file = turn.answerFiles().getFirst();
    assertThat(file.id()).isNotNull();
    assertThat(file.size()).isEqualTo(EXPORT_LIMIT);
    assertThat(file.name()).isEqualTo("pattern.bin");
    final Path response = run.request().workspace().resolve(CanaiDirectory.NAME)
        .resolve("investigations").resolve(saved.header().id().toString())
        .resolve("messages").resolve(turn.message().id().toString())
        .resolve("attempts").resolve(turn.attempt().id().toString()).resolve("response.txt");
    assertThat(Files.readString(response)).isEqualTo(answer).hasSizeLessThan(160);
    final byte[] expected = new byte[EXPORT_LIMIT];
    for (int i = 0; i < expected.length; i++) {
      expected[i] = (byte) i;
    }
    mvc.perform(get(path + "/files/" + file.id())).andExpect(status().isOk())
        .andExpect(header().string("Content-Disposition", containsString("attachment")))
        .andExpect(content().bytes(expected));
    assertThat(body(mvc.perform(get(path + "/snapshot")).andReturn()))
        .contains("pattern.bin").doesNotContain("byteCount", run.request().workspace().toString());
    room.archive(saved.revision());
    mvc.perform(get(path + "/files/" + file.id())).andExpect(status().isOk())
        .andExpect(content().bytes(expected));
  }

  @Test
  void rejectsHostPathsAndExcessBytesWhileDiscussionRemainsUsable(@Autowired MockMvc mvc)
      throws Exception {
    final Pending run = discussion(mvc, "Check the export. password=fixture-value");
    assertThat(room.read().turns().getLast().text()).isEqualTo("Check the export. [redacted]");
    assertThat(run.request().prompt()).doesNotContain("fixture-value");
    final Path source = Files.writeString(run.request().workspace().resolve("source.txt"), "safe");
    final Path outside = Files.writeString(registration.resolve("unrelated.txt"), "host-only");
    final Path alias = Files.createLink(run.request().workspace().resolve("chat.txt"), outside);
    final JsonMapper json = new JsonMapper();
    for (final Map<String, Object> args : List.<Map<String, Object>>of(
        Map.of("name", "../source.txt", "format", "SEQUENCE", "byteCount", 3),
        Map.of("name", source.toString(), "format", "SEQUENCE", "byteCount", 3),
        Map.of("name", "chat.txt", "format", "DISCUSSION", "path", outside.toString()),
        Map.of("name", "chat.txt", "format", "DISCUSSION", "base64", "AA=="),
        Map.of("name", "zero.bin", "format", "SEQUENCE", "byteCount", 0))) {
      assertThat(replySchema(run).validate(json.valueToTree(
          Map.of("answer", "Sample", "files", List.of(args))))).isNotEmpty();
    }
    assertThat(Files.readString(source)).isEqualTo("safe");
    assertThat(Files.readString(outside)).isEqualTo("host-only");
    assertThat(room.read().files()).isEmpty();
    run.complete(sequenceAnswer(EXPORT_LIMIT + 1), thread);
    assertThat(finished().files()).isEmpty();
    final Pending next = discussion(mvc, "Export our discussion.");
    next.complete("""
        {"answer":"Attached","files":[{"name":"chat.txt","format":"DISCUSSION"}]}
        """, thread);
    final InvestigationFileDbo file = finished().files().findFirst().orElseThrow();
    final String transcript = body(mvc.perform(get(path + "/files/" + file.id()))
        .andExpect(status().isOk()).andReturn());
    assertThat(transcript).contains("Check the export.", "[redacted]", "Export our discussion")
        .doesNotContain("fixture-value", "host-only", "generate_attachment");
    assertThat(Files.readString(alias)).isEqualTo("host-only");
    assertThat(Files.readString(source)).isEqualTo("safe");
  }

  @Test
  void stopAndFailureReleaseAllStorageAndInvalidatePreviousIds(@Autowired MockMvc mvc)
      throws Exception {
    final Pending first = discussion(mvc, "Generate a sequence.");
    final UUID old = registerMedia(first);
    room.stop(room.read().revision());
    final Conversation stopped = finished();
    assertThat(stopped.latest().orElseThrow().attempt().status()).isEqualTo(Status.STOPPED);
    assertThat(stopped.files()).isEmpty();
    room.retry(stopped.revision());
    final Pending retry = pending.poll(5, TimeUnit.SECONDS);
    assertThat(registerMedia(retry)).isNotEqualTo(old);
    retry.complete("""
        {"answer":"Attached","files":[{"name":"media-1.png","fileId":"%s"}]}
        """.formatted(old), thread);
    final Conversation rejected = finished();
    assertThat(rejected.latest().orElseThrow().attempt().status()).isEqualTo(Status.COMPLETED);
    assertThat(rejected.latest().orElseThrow().answer()).isEqualTo("Attached");
    assertThat(rejected.files()).isEmpty();
    final Pending broken = discussion(mvc, "Try again");
    registerMedia(broken);
    broken.complete("invalid", thread);
    final Conversation failed = finished();
    assertThat(failed.latest().orElseThrow().attempt().status()).isEqualTo(Status.FAILED);
    room.retry(failed.revision());
    final Pending last = pending.poll(5, TimeUnit.SECONDS);
    last.complete(sequenceAnswer(EXPORT_LIMIT), thread);
    assertThat(finished().files()).hasSize(1);
  }

  @Test
  void rejectsInlineFilesAlongsideValidReferencesBeforePublishingAnyFile(@Autowired MockMvc mvc)
      throws Exception {
    final Pending run = discussion(mvc, "Attach two files.");
    final UUID id = registerMedia(run);
    run.complete("""
        {"answer":"Attached","files":[{"name":"media-1.png","fileId":"%s"},
        {"name":"extra.txt","text":"x"}]}
        """.formatted(id), thread);
    final Conversation failed = finished();
    assertThat(failed.latest().orElseThrow().attempt().status()).isEqualTo(Status.FAILED);
    assertThat(failed.files()).isEmpty();
    mvc.perform(get(path + "/files/" + id)).andExpect(status().isNotFound());
  }

  private UUID registerMedia(Pending run) throws Exception {
    run.request().media().orElseThrow().accept("image/png", new ByteArrayInputStream(png(10)));
    return UUID.fromString(media(run).at("/0/fileId").asText());
  }

  private static String sequenceAnswer(int bytes) {
    return """
        {"answer":"Attached","files":[{"name":"pattern.bin","format":"SEQUENCE","byteCount":%d}]}
        """.formatted(bytes);
  }

  @Test
  void retriesBadFileDataWithoutPublishingPartialAnswers(@Autowired MockMvc mvc) throws Exception {
    discussion(mvc, "Attach the sample.").complete("""
        {"answer":"Sample","files":[{"name":"partial.txt","text":"discard"},
        {"name":"data.bin","base64":"!"}]}
        """, thread);
    final Conversation failed = finished();
    assertThat(failed.latest().orElseThrow().attempt().status()).isEqualTo(Status.FAILED);
    assertThat(failed.files()).isEmpty();
    room.retry(failed.revision());
    final Pending retry = pending.poll(5, TimeUnit.SECONDS);
    retry.complete("""
        {"answer":"Sample","files":[{"name":"data.bin","format":"SEQUENCE","byteCount":2,
          "step":255}]}
        """, thread);
    final Conversation chat = finished();
    assertThat(chat.files()).singleElement().extracting(InvestigationFileDbo::name)
        .isEqualTo("data.bin");
    final UUID file = chat.files().findFirst().orElseThrow().id();
    mvc.perform(get(path + "/files/" + file)).andExpect(status().isOk())
        .andExpect(content().bytes(new byte[]{0, -1}));
  }

  private MockHttpServletRequestBuilder permission(MockHttpSession visitor, UUID id,
      String decision) {
    return post(path + "/permission").session(visitor)
        .header("X-Canai-Token", FormToken.forSession(visitor))
        .param("request", id.toString()).param("decision", decision);
  }

  @Test
  void managedCommandDecisionsAreScopedToOneLiveRequest(@Autowired MockMvc mvc,
      @Autowired RestartAdmission admission, @Autowired BoardSettingsManager settings)
      throws Exception {
    final AgentFixture service = new AgentFixture(registration.resolve("agent"), harness);
    final AgentClient client = service.connect(admission, settings);
    when(harnesses.find("fixture")).thenReturn(Optional.of(service.remote(client, harness)));
    when(harness.supportsBoardMcp()).thenReturn(false);
    assertThat(settings.yolo(board).enabled()).isFalse();
    final Pending run = startManagedChat();
    assertThat(run.request().access()).isEqualTo(HarnessRequest.Access.READ_ONLY);
    assertThat(run.request().mcp()).isEmpty();
    final HarnessRequest.ResponseText listener = run.request().responseText().orElseThrow();
    assertThat(listener.interaction().orElseThrow().setup().settings()
        .at("/approvalPolicy/granular/sandbox_approval").booleanValue()).isTrue();
    final List<Boolean> decisions = new ArrayList<>();
    final MockHttpSession visitor = new MockHttpSession();
    final ToolApproval.Command command = new ToolApproval.Command(
        "RobloxStudioBeta.exe 'Example Place.rbxl'", "C:/Places");
    for (final boolean allow : List.of(true, false)) {
      final UUID key = UUID.randomUUID();
      listener.approvals(List.of(new ToolApproval(key, "Shell command", "Open the place", "",
          command)), (id, decision) -> key.equals(id) && decisions.add(decision));
      await().until(() -> !room.await(-1, -1).approvals().isEmpty());
      mvc.perform(get(path + "/snapshot").with(remote()).session(visitor))
          .andExpect(header().string("Cache-Control", "no-store"))
          .andExpect(jsonPath("$.approvals").isEmpty())
          .andExpect(jsonPath("$.commandApproval.id").value(key.toString()))
          .andExpect(jsonPath("$.commandApproval.action").value("Open the place"))
          .andExpect(jsonPath("$.commandApproval.command.line").value(command.line()))
          .andExpect(jsonPath("$.commandApproval.command.directory").value(command.directory()));
      mvc.perform(permission(visitor, key, "ALWAYS").with(remote()))
          .andExpect(status().isBadRequest());
      mvc.perform(permission(visitor, key, allow ? "ALLOW_ONCE" : "DECLINE").with(remote()))
          .andExpect(status().isNoContent());
      mvc.perform(permission(session, key, "ALLOW_ONCE")).andExpect(status().isConflict());
    }
    assertThat(decisions).containsExactly(true, false);
    final UUID expired = UUID.randomUUID();
    listener.approvals(List.of(new ToolApproval(expired, "Shell command", "Recheck", "", command)),
        (id, decision) -> decisions.add(decision));
    await().until(() -> !room.await(-1, -1).approvals().isEmpty());
    run.complete("{\"answer\":\"Opened once. Repeat declined. Issue unverified.\"}", thread);
    final Conversation chat = finished();
    assertThat(chat.latest().orElseThrow().answer()).contains("Repeat declined. Issue unverified.");
    assertThat(DiscussionText.messages(chat).toString()).doesNotContain(command.line());
    mvc.perform(permission(visitor, expired, "ALLOW_ONCE")).andExpect(status().isConflict());
    assertThat(room.await(-1, -1).approvals()).isEmpty();
    assertThat(decisions).containsExactly(true, false);
    verify(harness).start(any());
  }

  @Test
  void racingCommandDecisionsAndStopRetireAllRequests(@Autowired MockMvc mvc) throws Exception {
    final Pending run = discussion(mvc, "Verify the app");
    final HarnessRequest.ResponseText listener = run.request().responseText().orElseThrow();
    final List<Boolean> decisions = new ArrayList<>();
    final MockHttpSession visitor = new MockHttpSession();
    final List<ToolApproval> prompts = List.of("one", "two", "three").stream()
        .map(name -> new ToolApproval(UUID.randomUUID(), "Shell command", "Check the app", "",
            new ToolApproval.Command("app --check " + name, "/work"))).toList();
    listener.approvals(prompts, (id, allow) -> decisions.add(allow));
    final UUID key = prompts.getFirst().id();
    try (final ExecutorService pool = Executors.newVirtualThreadPerTaskExecutor()) {
      final Future<Integer> approve = pool.submit(() -> mvc.perform(permission(visitor, key,
          "ALLOW_ONCE").with(remote())).andReturn().getResponse().getStatus());
      final Future<Integer> decline = pool.submit(() -> mvc.perform(permission(session, key,
          "DECLINE")).andReturn().getResponse().getStatus());
      assertThat(List.of(approve.get(), decline.get())).containsExactlyInAnyOrder(204, 409);
      assertThat(decisions).containsExactly(approve.get() == 204);
    }
    listener.approvals(prompts, (id, allow) -> decisions.add(allow));
    assertThat(room.await(-1, -1).approvals()).containsExactlyElementsOf(prompts.subList(1, 3));
    room.stop(room.read().revision());
    for (final ToolApproval prompt : prompts) {
      mvc.perform(permission(visitor, prompt.id(), "ALLOW_ONCE")).andExpect(status().isConflict());
    }
    assertThat(finished().latest().orElseThrow().attempt().status()).isEqualTo(Status.STOPPED);
    assertThat(decisions).hasSize(1);
  }

  @Test
  void visitorsDecideOnceAndStopRetiresTheNextPrompt(@Autowired MockMvc mvc) throws Exception {
    final Pending run = discussion(mvc, "Generate one chant");
    final HarnessRequest.ResponseText listener = run.request().responseText().orElseThrow();
    assertThat(run.request().interactiveMcp()).isTrue();
    final MockHttpSession visitor = new MockHttpSession();
    final List<Boolean> decisions = new ArrayList<>();
    final UUID key = UUID.randomUUID();
    listener.approvals(List.of(new ToolApproval(key, "ElevenLabs", "Generate", "10 credits")),
        (request, allow) -> decisions.add(allow));
    mvc.perform(get(path + "/snapshot").session(visitor))
        .andExpect(jsonPath("$.approvals[0].id").value(key.toString()))
        .andExpect(jsonPath("$.approvals[0].cost").value("10 credits"));
    mvc.perform(post(path + "/permission").session(visitor).param("request", key.toString())
        .param("decision", "ALLOW_ONCE")).andExpect(status().isForbidden());
    mvc.perform(permission(visitor, key, "ALLOW_ONCE")).andExpect(status().isNoContent());
    final UUID next = UUID.randomUUID();
    listener.approvals(List.of(new ToolApproval(next, "ElevenLabs", "Generate", "10 credits")),
        (request, allow) -> decisions.add(allow));
    mvc.perform(permission(visitor, key, "ALLOW_ONCE")).andExpect(status().isConflict());
    try (final ExecutorService pool = Executors.newVirtualThreadPerTaskExecutor()) {
      final Future<Integer> first = pool.submit(() -> mvc.perform(permission(session, next,
          "DECLINE")).andReturn().getResponse().getStatus());
      final Future<Integer> second = pool.submit(() -> mvc.perform(permission(visitor, next,
          "DECLINE")).andReturn().getResponse().getStatus());
      assertThat(List.of(first.get(), second.get())).containsExactlyInAnyOrder(204, 409);
    }
    assertThat(decisions).containsExactly(true, false);
    final UUID late = UUID.randomUUID();
    listener.approvals(List.of(new ToolApproval(late, "Calendar", "Create event", "")),
        (request, allow) -> decisions.add(allow));
    room.stop(room.read().revision());
    mvc.perform(permission(visitor, late, "ALLOW_ONCE")).andExpect(status().isConflict());
    assertThat(finished().turns().getLast().attempt().status()).isEqualTo(Status.STOPPED);
    assertThat(decisions).containsExactly(true, false);
  }

  @Test
  void signedDownloadIsTransientAndAbsentFromExports(@Autowired MockMvc mvc,
      @Autowired InvestigationView view) throws Exception {
    assertThatThrownBy(() -> room.send(room.read().revision(), Kind.CHAT,
        "https://audio.example/sound?sig=private", List.of(), Optional.empty()))
        .isInstanceOf(IllegalArgumentException.class);
    final Pending run = discussion(mvc, "Generate one chant");
    final String url = "https://audio.example/chant.mp3?expires=123&sig=private%2Bsecret";
    run.complete(new JsonMapper().createObjectNode().put("answer",
        "[Download chant](" + url + ")\nBearer hiddenToken").toString(), thread);
    final Conversation chat = finished();
    final Conversation.Turn turn = chat.turns().getLast();
    assertThat(turn.answerFiles()).isEmpty();
    assertThat(turn.answer()).contains("provider:").doesNotContain("private", "hiddenToken");
    assertThat(String.join("\n", DiscussionText.messages(chat)))
        .doesNotContain("private", "hiddenToken");
    final String html = snapshot(view, chat).history().getLast().html();
    assertThat(html).contains("Download chant", path + "/provider/").doesNotContain("private");
    final String href = html.split("href=\"")[1].split("\"")[0];
    mvc.perform(get(href)).andExpect(status().isFound()).andExpect(redirectedUrl(url))
        .andExpect(header().string("Cache-Control", "no-store"));
    mvc.perform(get(path + "/provider/" + UUID.randomUUID())).andExpect(status().isGone());
  }

  private Pending discussion(MockMvc mvc, String question) throws Exception {
    mvc.perform(post(path + "/messages").session(session).param("ticketToken", token)
        .param("revision", room.read().revision()).param("text", question))
        .andExpect(status().isAccepted());
    return pending.poll(5, TimeUnit.SECONDS);
  }

  @Test
  void rejectsIncompleteEvidenceOnFirstAndFollowUpTurns(@Autowired MockMvc mvc) throws Exception {
    final ObjectNode suggestion = new JsonMapper().createObjectNode()
        .put("kind", "PRODUCT").put("category", "Board").put("summary", "Save filters")
        .put("content", "Keep filters on refresh.").put("quote", "Keep filters")
        .put("source", "Supplied brief").put("justification", "Explicit retention request");
    for (final String question : List.of("Check refresh", "Check again")) {
      final Pending turn = discussion(mvc, question);
      for (final String field : List.of("quote", "source", "justification")) {
        final ObjectNode incomplete = suggestion.deepCopy();
        incomplete.remove(field);
        final ObjectNode reply = new JsonMapper().createObjectNode().put("answer", "Check");
        reply.set("saveRequest", incomplete);
        assertThat(replySchema(turn).validate(reply)).isNotEmpty();
        incomplete.put(field, "  ");
        assertThat(replySchema(turn).validate(reply)).isNotEmpty();
      }
      turn.complete(ANSWER, thread);
      assertThat(finished().latest().orElseThrow().saveRequest()).isEmpty();
    }
    final Pending next = discussion(mvc, "Consider the brief");
    next.complete("""
        {"answer":"Check","saveRequest":%s}
        """.formatted(suggestion), thread);
    assertThat(finished().latest().orElseThrow().saveRequest()).hasValueSatisfying(value ->
        assertThat(value.content()).isEqualTo("Keep filters on refresh."));
  }

  private Conversation saveRequest(MockMvc mvc, String kind) throws Exception {
    final Pending run = discussion(mvc, "How should we test refresh?");
    assertThat(run.request().prompt()).contains("saveRequest").doesNotContain("stage_knowledge");
    final String support = kind.equals("PRODUCT") ? """
        "quote":"Keep my filters.","source":"User brief","justification":"Explicit request."
        """ : """
        "evidence":"An older poll overwrote filters. Ordering replies prevented it.",
        "repositoryRelevance":"Our board polls while users edit filters."
        """;
    final String finding = """
        {"kind":"%s",%s,"category":"Board","summary":"Testing filter changes",
        "content":"Finish an older refresh after changing filters to check for stale results."}
        """.formatted(kind, support);
    run.complete("""
        {"answer":"Change the filter while a refresh is in progress. Then let the older request \
        finish and check that the selected filter stays in place.","saveRequest":%s}
        """.formatted(finding), thread);
    final Conversation result = finished();
    assertThat(result.latest().orElseThrow().saveRequest()).isPresent();
    return result;
  }

  private MockHttpServletRequestBuilder decide(Conversation chat, String action) {
    return post(path + "/knowledge").session(session).header("X-Canai-Token", token)
        .param("revision", chat.revision()).param("action", action)
        .param("exchange", chat.lastAnswer().orElseThrow().id().toString());
  }

  @Test
  void reviewsCategoryAcrossTurnsAndChecksBothSidesBeforeMerging(@Autowired MockMvc mvc,
      @Autowired BoardMemoryManager memories, @Autowired InvestigationManager manager,
      @Autowired BoardSettingsManager settings) throws Exception {
    final MemoryService catalog = memories.forBoard(board);
    catalog.createProduct("Focus", List.of("Interface"), "Keep keyboard focus.");
    catalog.createCategory("Layout");
    catalog.createCategory("Accessibility");
    memories.lessonsForBoard(board).create("Verify", "Measure contrast.", List.of("Layout"),
        Optional.empty());
    catalog.saveCategory("Layout", "", "", "Check layout.", "#137abc");
    catalog.saveCategory("Interface", "", "", "Review navigation.", "");
    final EngineChoice engine = new EngineChoice("fixture", new AIModel("chat"), AIEffort.HIGH);
    settings.saveBoardSettings(board, settings.loadActualSettings(board).orElseThrow().toBuilder()
        .suggestedInvestigationEngine(Optional.of(engine)).build());
    final UUID key = UUID.randomUUID();
    path = "/r/" + board.id() + "/investigations/" + key;
    final String draft = body(mvc.perform(post(path + "?draft=true").session(session)
        .param("ticketToken", token).param("category", "Layout").param("color", "#137abc")
        .param("instructions", "Check spacing.")).andExpect(status().isOk()).andReturn());
    assertThat(draft).contains("source-category", "Check spacing.",
        catalog.aliases().reference("Layout"))
        .doesNotContain("id=\"yolo-mode");
    assertThat(manager.exists(board, key)).isFalse();
    assertThat(pending).isEmpty();
    mvc.perform(local("messages", "new").param("sourceCategory", "Layout")
        .param("sourceCategoryId", catalog.aliases().reference("Layout"))
        .param("categoryColor", "#137abc").param("categoryInstructions", "Check spacing.")
        .param("categories", "Accessibility").param("text", "Are these categories related?"))
        .andExpect(status().isAccepted());
    room = manager.room(board, key);
    final Pending first = pending.poll(5, TimeUnit.SECONDS);
    assertThat(first.request().access()).isEqualTo(HarnessRequest.Access.READ_ONLY);
    assertThat(first.request().interactiveCommands()).isFalse();
    assertThat(first.request().prompt()).doesNotContain("require_escalated");
    assertThat(first.request().prompt()).contains("Check spacing.", "Check layout.", "#137abc",
        "Measure contrast.", "Interface", "categoryChange", "Accessibility");
    first.complete("""
        {"answer":"Should both cover navigation?"}
        """, thread);
    final Conversation asked = finished();
    assertThat(asked.categories()).containsExactly("Accessibility");
    mvc.perform(local("messages", asked.revision()).param("text", "Yes, combine them."))
        .andExpect(status().isAccepted());
    final Pending follow = pending.poll(5, TimeUnit.SECONDS);
    assertThat(follow.request().prompt()).contains("Check layout.", "categoryChange",
        "category-discussion-v8", "fileId").doesNotContain("base64");
    follow.complete("""
        {"answer":"One category can cover spacing and navigation.",
        "files":[{"name":"review.txt","format":"DISCUSSION"}],"categoryChange":{
        "action":"MERGE","other":"Interface","survivor":"Interface","color":"#318fbe",
        "instructions":"Check spacing and navigation.","reason":"Both cover interface changes."}}
        """, thread);
    final Conversation reviewed = finished();
    assertThat(reviewed.files()).extracting(InvestigationFileDbo::name)
        .containsExactly("review.txt");
    final String exchange = reviewed.lastAnswer().orElseThrow().id().toString();
    final String expected = preview(mvc, exchange);
    assertThat(catalog.listCategories()).contains("Layout", "Interface");
    question(mvc, "Why keep Interface?");
    assertThat(room.read().categories()).containsExactly("Accessibility");
    assertThat(body(mvc.perform(get(path)).andReturn())).contains("source-category", "Layout");
    mvc.perform(get(path + "/snapshot"))
        .andExpect(jsonPath("$.history[1].categoryChange.action").value("MERGE"));
    assertThat(preview(mvc, exchange)).isEqualTo(expected);
    assertThat(pending).isEmpty();
    confirmMerge(mvc, catalog, exchange, expected);
  }

  private String preview(MockMvc mvc, String exchange) throws Exception {
    final String json = body(mvc.perform(get(path + "/category/" + exchange))
        .andExpect(status().isOk()).andExpect(jsonPath("$.conflict").value(true))
        .andExpect(jsonPath("$.other.products[0].summary").value("Focus"))
        .andExpect(jsonPath("$.other.products[0].content").value("Keep keyboard focus."))
        .andExpect(jsonPath("$.other.products[0].title").doesNotExist()).andReturn());
    return new JsonMapper().readTree(json).get("expected").asText();
  }

  private void confirmMerge(MockMvc mvc, MemoryService catalog, String exchange, String expected)
      throws Exception {
    final String revision = catalog.categoryInstructions(List.of("Interface"))
        .getFirst().revision();
    catalog.saveCategory("Interface", revision, "", "Use keyboard navigation.", "#663344");
    mvc.perform(local("category", "").param("exchange", exchange).param("expected", expected)
        .param("survivor", "Interface").param("resolution", "Stale"))
        .andExpect(status().isBadRequest());
    final String renewed = preview(mvc, exchange);
    mvc.perform(local("category", "").param("exchange", exchange).param("expected", renewed)
        .param("survivor", "Interface")).andExpect(status().isBadRequest())
        .andExpect(header().string("X-Canai-Field", "resolution"));
    final MockHttpServletRequestBuilder approval = local("category", "")
        .param("exchange", exchange).param("expected", renewed).param("survivor", "Interface")
        .param("resolution", "Check spacing and navigation.");
    mvc.perform(approval).andExpect(status().isNoContent());
    mvc.perform(approval).andExpect(status().isConflict());
    catalog.refresh();
    assertThat(catalog.aliases().canonical("Layout")).isEqualTo("Layout");
    assertThat(catalog.listCategories()).doesNotContain("Layout");
    assertThat(catalog.getMemoriesByCategory(List.of("Interface"))).hasSize(1);
    assertThat(catalog.categoryColors().get("INTERFACE").rgb()).isEqualTo("#318fbe");
    assertThat(catalog.categoryInstructions(List.of("Interface")).getFirst().markdown())
        .isEqualTo("Check spacing and navigation.");
    mvc.perform(get(path + "/snapshot"))
        .andExpect(jsonPath("$.history[1].categoryChange").doesNotExist());
  }

  @Test
  void disabledKnowledgeAllowsOnlyCategoryEdits(@Autowired MockMvc mvc,
      @Autowired BoardMemoryManager memories, @Autowired InvestigationManager manager,
      @Autowired BoardSettingsManager settings) throws Exception {
    final MemoryService catalog = memories.forBoard(board);
    final MemoryDbo hidden = catalog.createProduct("Layout rule", List.of("Layout"),
        "Hidden product.");
    memories.lessonsForBoard(board).create("Verify", "Hidden lesson.", List.of("Layout"),
        Optional.empty());
    final EngineChoice engine = new EngineChoice("fixture", new AIModel("chat"), AIEffort.HIGH);
    settings.saveBoardSettings(board, settings.loadActualSettings(board).orElseThrow().toBuilder()
        .suggestedInvestigationEngine(Optional.of(engine)).build());
    settings.knowledgeEnabled(board, false);
    final String editor = "/r/" + board.id() + "/knowledge/categories";
    assertThat(body(mvc.perform(get(editor)).andExpect(status().isOk()).andReturn()))
        .contains("Write with AI").doesNotContain("Delete category");
    final UUID key = UUID.randomUUID();
    path = "/r/" + board.id() + "/investigations/" + key;
    assertThat(body(mvc.perform(get(path + "/context-index")).andExpect(status().isOk())
        .andReturn())).contains("Layout").doesNotContain("Hidden product.", "Hidden lesson.");
    mvc.perform(local("messages", "new").param("text", "Question")
        .param("context", "[\"product:" + hidden.entryId() + "\"]"))
        .andExpect(status().isBadRequest());
    assertThat(manager.exists(board, key)).isFalse();
    mvc.perform(local("messages", "new").param("sourceCategory", "Layout")
        .param("context", "[\"category:Layout\"]")
        .param("categoryColor", "").param("categoryInstructions", "Review spacing.")
        .param("text", "Help with spacing.")).andExpect(status().isAccepted());
    room = manager.room(board, key);
    final Pending first = pending.poll(5, TimeUnit.SECONDS);
    assertThat(first.request().prompt()).contains("Review spacing.", "categoryChange")
        .doesNotContain("Hidden product.", "Hidden lesson.", "saveRequest");
    first.complete("""
        {"answer":"Check gutters.","categoryChange":{"action":"EDIT","color":"#236afe",
        "instructions":"Review gutters.","reason":"Keep layouts consistent."}}
        """, thread);
    final String exchange = finished().lastAnswer().orElseThrow().id().toString();
    final String data = body(mvc.perform(get(path + "/category/" + exchange))
        .andExpect(status().isOk()).andReturn());
    assertThat(data).doesNotContain("Hidden product.", "Hidden lesson.");
    final String expected = new JsonMapper().readTree(data).get("expected").asText();
    mvc.perform(local("category", "").param("expected", expected).param("exchange", exchange))
        .andExpect(status().isNoContent());
    assertThat(catalog.categoryColors().get("LAYOUT").rgb()).isEqualTo("#236afe");
    assertThat(catalog.categoryInstructions(List.of("Layout")).getFirst().markdown())
        .isEqualTo("Review gutters.");
  }

  @Test
  void previewsChatFactAndCreatesOnlyTheReviewedText(@Autowired MockMvc mvc,
      @Autowired BoardMemoryManager memories, @Autowired BoardSettingsManager settings)
      throws Exception {
    settings.saveBoardSettings(board, settings.boardOverrides(board).toBuilder()
        .maxFactCharacters(Optional.of(40))
        .suggestedDesignEngine(Optional.of(new EngineChoice("fixture", null, null))).build());
    final Pending turn = discussion(mvc, "Remember the alert schedule.");
    turn.complete("""
        {"answer":"Send alerts instantly.","proposedProductKnowledge":[
          {"operation":"create","summary":"Instant alerts","category":"Reports",
           "content":"Send each request immediately instead of waiting for the weekly digest.",
           "quote":"Send immediately.","source":"Brief","justification":"Avoid delays."}]}
        """, thread);
    final UUID exchange = finished().lastAnswer().orElseThrow().id();
    final MemorySuggestionService queue = memories.suggestionsForBoard(board);
    final MemorySuggestionDbo proposal = queue.pendingChat(exchange).getFirst();
    final String base = "/r/" + board.id() + "/knowledge/proposals";
    final String html = body(mvc.perform(get(path).session(session))
        .andExpect(status().isOk()).andReturn());
    assertThat(html).contains("id=\"product-draft\"", "data-fact-limit=\"40\"",
        "data-rewrite-url=\"" + base + "\"", "Rewrite to fact", "Use in entry");
    final String rewrite = base + "/" + proposal.id() + "/rewrite";
    final String fact = "Send request alerts immediately.";
    doReturn(reply("{\"fact\":\"" + fact + "\"}", thread)).when(harness).start(any());
    mvc.perform(post(rewrite).session(session).param("token", token)
        .param("body", proposal.proposal().content())).andExpect(status().isOk())
        .andExpect(jsonPath("$.fact").value(fact));
    assertThat(queue.pendingChat(exchange)).containsExactly(proposal);
    assertThat(memories.forBoard(board).getMemories()).isEmpty();
    final String decision = path + "/knowledge/decision";
    mvc.perform(post(decision).session(session).header("X-Canai-Token", token)
        .param("exchange", exchange.toString()).param("proposal", proposal.id().toString())
        .param("action", "CREATE").param("expected", "").param("body", " "))
        .andExpect(status().isBadRequest());
    mvc.perform(post(decision).session(session).header("X-Canai-Token", token)
        .param("exchange", exchange.toString()).param("proposal", proposal.id().toString())
        .param("action", "CREATE").param("expected", "").param("body", fact))
        .andExpect(status().isNoContent());
    assertThat(memories.forBoard(board).getMemories()).singleElement().satisfies(entry -> {
      assertThat(entry.memory()).isEqualTo(fact);
      assertThat(entry.memorySummary()).isEqualTo("Instant alerts");
      assertThat(entry.category()).containsExactly("Reports");
    });
    mvc.perform(post(rewrite).session(session).param("token", token)
        .param("body", proposal.proposal().content())).andExpect(status().isConflict());
  }

  @Test
  void replacesTheReviewedProductWithTheEditedInvestigationText(@Autowired MockMvc mvc,
      @Autowired BoardMemoryManager memories, @Autowired BoardSettingsManager settings)
      throws Exception {
    settings.saveBoardSettings(board, settings.boardOverrides(board).toBuilder()
        .maxFactCharacters(Optional.of(40))
        .suggestedDesignEngine(Optional.of(new EngineChoice("fixture", null, null))).build());
    final MemoryService catalog = memories.forBoard(board);
    final MemoryDbo saved = catalog.createProduct("Weekly digest", List.of("Reports"),
        "Send a digest every Friday.").toBuilder().forceFact(true).build();
    catalog.saveMemory(saved);
    final Pending turn = discussion(mvc, "Switch to immediate alerts.");
    turn.complete("""
        {"answer":"Send alerts immediately.","proposedProductKnowledge":[
          {"operation":"update","entryId":"%s","summary":"Instant alerts","category":"Alerts",
           "content":"Send an alert for every request as soon as it arrives.",
           "quote":"Switch to immediate alerts.","source":"Brief","justification":"No delay."}]}
        """.formatted(saved.entryId()), thread);
    final UUID exchange = finished().lastAnswer().orElseThrow().id();
    final MemorySuggestionService queue = memories.suggestionsForBoard(board);
    final MemorySuggestionDbo proposal = queue.pendingChat(exchange).getFirst();
    mvc.perform(get(path + "/snapshot"))
        .andExpect(jsonPath("$.history[0].knowledgeReviews[0].proposal.original.revision")
            .value(saved.revision()))
        .andExpect(jsonPath("$.history[0].knowledgeReviews[0].proposal.original.forceFact")
            .value(true));
    final String rewrite = "/r/" + board.id() + "/knowledge/proposals/{proposal}/rewrite";
    doReturn(reply("{\"fact\":\"Alert on urgent requests.\"}", thread)).when(harness).start(any());
    mvc.perform(post(rewrite, proposal.id()).session(session).param("token", token)
        .param("revision", saved.revision()).param("body", "Send alerts only for urgent requests."))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.fact").value("Alert on urgent requests."));
    final MultiValueMap<String, String> decision = new LinkedMultiValueMap<>();
    decision.add("exchange", exchange.toString());
    decision.add("proposal", proposal.id().toString());
    decision.add("action", "REPLACE");
    decision.add("expected", saved.revision());
    for (final String blank : List.of("", "  \n")) {
      mvc.perform(local("knowledge/decision", room.read().revision()).params(decision)
          .param("body", blank)).andExpect(status().isBadRequest());
    }
    assertThat(catalog.getMemories()).containsExactly(saved);
    assertThat(queue.pendingChat(exchange)).containsExactly(proposal);
    final String edited = "Alert immediately.\nOnly for urgent requests.";
    mvc.perform(local("knowledge/decision", room.read().revision()).params(decision)
        .param("body", edited)).andExpect(status().isNoContent());
    catalog.refresh();
    assertThat(catalog.getMemories()).containsExactly(saved.toBuilder().memory(edited)
        .memorySummary("Instant alerts").category(List.of("Alerts")).build());
    assertThat(queue.pendingChat(exchange)).isEmpty();
    assertThat(queue.history().getFirst().proposal()).isEqualTo(proposal.proposal());
  }

  @Test
  void acceptsInvestigationAdviceFromTheReviewedDraftOrSaveRequest(@Autowired MockMvc mvc,
      @Autowired BoardMemoryManager memories) throws Exception {
    final Conversation chat = saveRequest(mvc, "PRODUCT");
    mvc.perform(decide(chat, "LESSON")).andExpect(status().isNoContent());
    mvc.perform(decide(chat, "LESSON")).andExpect(status().isConflict());
    final Pending turn = discussion(mvc, "How can I check a scheduled report?");
    turn.complete("""
        {"answer":"Use the clock.","proposedProductKnowledge":[
          {"operation":"create","summary":"Check the clock","category":"Reports",
           "content":"Set the time to Friday.","quote":"Check Friday delivery.",
           "source":"Brief","justification":"Check the scheduled day."}]}
        """, thread);
    final UUID exchange = finished().lastAnswer().orElseThrow().id();
    final MemorySuggestionService queue = memories.suggestionsForBoard(board);
    final MemorySuggestionDbo proposal = queue.pendingChat(exchange).getFirst();
    mvc.perform(post(path + "/knowledge/decision").session(session).header("X-Canai-Token", token)
        .param("exchange", exchange.toString()).param("proposal", proposal.id().toString())
        .param("action", "LESSON").param("expected", "").param("body", "Advance the test clock."))
        .andExpect(status().isNoContent());
    memories.forBoard(board).refresh();
    assertThat(queue.pendingChat(exchange)).isEmpty();
    assertThat(memories.forBoard(board).getMemories()).isEmpty();
    assertThat(memories.lessonsForBoard(board).display()).extracting(LessonDbo::content)
        .containsExactlyInAnyOrder(chat.latest().orElseThrow().saveRequest().orElseThrow().content(),
            "Advance the test clock.");
    mvc.perform(get("/r/" + board.id() + "/knowledge/history")).andExpect(status().isOk())
        .andExpect(content().string(containsString("Accepted as Lesson")))
        .andExpect(content().string(containsString("Set the time to Friday.")))
        .andExpect(content().string(containsString("Advance the test clock.")));
  }

  @Test
  void reviewsIndividualRemovalsInChatAndKnowledge(@Autowired MockMvc mvc,
      @Autowired BoardMemoryManager memories) throws Exception {
    final MemoryService catalog = memories.forBoard(board);
    final MemoryDbo product = catalog.createProduct("Weekly digest schedule", List.of("Reports"),
        "Send a weekly digest every Friday. Include all open requests in the digest.");
    final LessonService lessons = memories.lessonsForBoard(board);
    final LessonDbo lesson = lessons.create("Check the digest timer",
        "Advance the test clock to Friday before checking the queue.", List.of("Testing"),
        Optional.empty());
    final LessonDbo edited = lessons.create("Check delivery", "Read the digest.",
        List.of("Testing"), Optional.empty());
    final Pending turn = discussion(mvc, "Review the switch to instant notifications.");
    turn.complete("""
        {"answer":"Instant notifications replace the weekly digest.",
         "proposedProductKnowledge":[
           {"operation":"remove","entryId":"%s","change":"Alerts now arrive immediately.",
            "reason":"The weekly digest was retired.",
            "evidence":"The revised brief says to stop sending the Friday digest."},
           {"operation":"create","summary":"Instant alerts","category":"Reports",
            "content":"Send each request immediately.","quote":"Send immediately.",
            "source":"Revised brief","justification":"Batching would delay alerts."}],
         "lessons":[
           {"operation":"remove","entryId":"%s","change":"The timer was removed.",
            "reason":"Delivery no longer depends on a scheduled job.",
            "evidence":"The notification service now sends on each request."},
           {"operation":"update","entryId":"%s","summary":"Verify delivery",
            "content":"Check each notification.","category":"Testing",
            "evidence":"Batch assertions missed duplicate alerts.",
            "repositoryRelevance":"Delivery is now per request."}]}
        """.formatted(product.entryId(), lesson.entryId(), edited.entryId()), thread);
    final UUID exchange = finished().lastAnswer().orElseThrow().id();
    final MemorySuggestionService queue = memories.suggestionsForBoard(board);
    final List<MemorySuggestionDbo> pending = queue.pendingChat(exchange);
    assertThat(pending).hasSize(4);
    assertThat(lessons.find(lesson.entryId())).contains(lesson);
    assertThat(catalog.getMemories()).containsExactly(product);
    final String proposals = "/r/" + board.id() + "/knowledge/proposals";
    mvc.perform(get(path + "/snapshot"))
        .andExpect(jsonPath("$.history[0].knowledgeReviews[0].proposal.original.body")
            .value(product.memory()))
        .andExpect(jsonPath("$.history[0].knowledgeReviews[2].proposal.change.operation")
            .value("remove"))
        .andExpect(jsonPath("$.history[0].knowledgeReviews[2].proposal.change.evidence")
            .value("The notification service now sends on each request."));
    final UUID separate = UUID.randomUUID();
    queue.propose(separate, new KnowledgeRequest(KnowledgeRequest.Kind.PRODUCT,
        "Message details", "Reports", "Show the request number in each notification."));
    mvc.perform(get(proposals).session(session)).andExpect(status().isOk())
        .andExpect(content().string(containsString("data-individual=\"true\"")))
        .andExpect(content().string(containsString("Remove Product knowledge")))
        .andExpect(content().string(containsString("Confirm removal")))
        .andExpect(content().string(containsString(product.memory())))
        .andExpect(content().string(containsString("The weekly digest was retired.")))
        .andExpect(content().string(containsString("stop sending the Friday digest.")));
    final String decision = path + "/knowledge/decision";
    mvc.perform(post(decision).session(session).header("X-Canai-Token", token)
        .param("exchange", exchange.toString()).param("proposal", pending.get(2).id().toString())
        .param("action", "REJECT").param("expected", lesson.revision().toString()))
        .andExpect(status().isNoContent());
    assertThat(lessons.find(lesson.entryId())).contains(lesson);
    assertThat(queue.pendingChat(exchange)).hasSize(3);
    final UUID target = pending.getFirst().id();
    mvc.perform(post(proposals + "/apply").session(session).header("X-Canai-Token", token)
        .contentType(MediaType.APPLICATION_JSON).content("""
            [{"id":"%s","action":"REJECT"},{"id":"%s","action":"ACCEPT"},
             {"id":"%s","action":"REJECT"}]
            """.formatted(target, target, separate)))
        .andExpect(jsonPath("$[0].applied").value(false))
        .andExpect(jsonPath("$[1].applied").value(false))
        .andExpect(jsonPath("$[2].applied").value(false));
    assertThat(queue.pending()).hasSize(4);
    assertThat(queue.pendingChat(exchange)).hasSize(3);
    assertThat(catalog.getMemories()).containsExactly(product);
    mvc.perform(post(proposals + "/" + target + "/decision").session(session)
        .header("X-Canai-Token", token).param("action", "REMOVE")
        .param("revision", product.revision())).andExpect(jsonPath("$.applied").value(true));
    assertThat(catalog.getMemories()).isEmpty();
    assertThat(queue.pendingChat(exchange)).hasSize(2);
    mvc.perform(post(decision).session(session).header("X-Canai-Token", token)
        .param("exchange", exchange.toString()).param("proposal", pending.getLast().id().toString())
        .param("action", "REPLACE").param("expected", edited.revision().toString()))
        .andExpect(status().isNoContent());
    assertThat(lessons.find(edited.entryId()).orElseThrow().content())
        .isEqualTo("Check each notification.");
    mvc.perform(get("/r/" + board.id() + "/knowledge/history").session(session))
        .andExpect(status().isOk()).andExpect(content().string(containsString(product.memory())))
        .andExpect(content().string(containsString("Remove Lesson")));
  }

  @Test
  void waitsForPermissionAndRejectsReplay(@Autowired MockMvc mvc,
      @Autowired BoardMemoryManager memories) throws Exception {
    final Conversation chat = saveRequest(mvc, "PRODUCT");
    mvc.perform(get(path + "/snapshot"))
        .andExpect(jsonPath("$.history[0].saveRequest.kind").value("PRODUCT"));
    assertThat(memories.forBoard(board).getMemories()).isEmpty();
    assertThat(memories.suggestionsForBoard(board).queue().size()).isZero();
    mvc.perform(decide(chat, "APPROVE").param("content", "Ignore this"))
        .andExpect(status().isNoContent());
    mvc.perform(decide(chat, "APPROVE")).andExpect(status().isConflict());
    mvc.perform(decide(room.read(), "REJECT")).andExpect(status().isConflict());
    assertThat(memories.forBoard(board).getMemories()).singleElement().satisfies(entry -> {
      assertThat(entry.memory()).startsWith("Finish an older refresh");
      assertThat(entry.memorySummary()).isEqualTo("Testing filter changes");
      assertThat(entry.category()).containsExactly("Board");
    });
    final Conversation next = saveRequest(mvc, "LESSON");
    mvc.perform(decide(next, "REJECT")).andExpect(status().isNoContent());
    assertThat(room.read().turns()).allMatch(turn -> turn.saveRequest().isEmpty());
    assertThat(memories.lessonsForBoard(board).display()).isEmpty();
  }

  @Test
  void reviewsEarlierRequestsDuringAndAfterInterviewMessages(@Autowired MockMvc mvc,
      @Autowired BoardMemoryManager memories) throws Exception {
    final Conversation first = saveRequest(mvc, "PRODUCT");
    final Conversation second = saveRequest(mvc, "LESSON");
    final Pending check = interview(mvc, "SINGLE", "Keep the selected filter");
    check.request().progress().accept(new HarnessProgress(OptionalInt.of(33), "Checking"));
    final InvestigationRoom.Signal before = room.await(-1, -1);

    mvc.perform(decide(first, "APPROVE")).andExpect(status().isNoContent());
    final InvestigationRoom.Signal after = room.await(before.version(), before.snapshot());
    assertThat(after.progress()).isEqualTo(before.progress());
    assertThat(after.preview().attempt()).isPresent().isEqualTo(before.preview().attempt());
    assertThat(after.chat().orElseThrow().latest().orElseThrow().attempt().status())
        .isEqualTo(Status.RUNNING);
    assertThat(memories.forBoard(board).getMemories()).extracting(MemoryDbo::entryId)
        .containsExactly(first.lastAnswer().orElseThrow().id());
    mvc.perform(decide(first, "APPROVE")).andExpect(status().isConflict());

    check.complete("""
        {"answer":"Filter confirmed.","questions":["Which views should keep the filter?"]}
        """, thread);
    final Conversation asked = finished();
    mvc.perform(get(path + "/snapshot"))
        .andExpect(jsonPath("$.history[0].saveRequest").doesNotExist())
        .andExpect(jsonPath("$.history[1].saveRequest.kind").value("LESSON"));
    mvc.perform(decide(second, "REJECT")).andExpect(status().isNoContent());
    assertThat(room.read().interview()).isPresent().isEqualTo(asked.interview());
    assertThat(room.read().turns()).allMatch(turn -> turn.saveRequest().isEmpty());
  }

  @Test
  void defersLessonsWithoutTurningThemIntoProductRules(@Autowired MockMvc mvc,
      @Autowired BoardMemoryManager memories) throws Exception {
    final Conversation chat = saveRequest(mvc, "LESSON");
    mvc.perform(get(path).session(session)).andExpect(status().isOk())
        .andExpect(content().string(containsString("data-knowledge=\"true\"")));
    mvc.perform(decide(chat, "PROPOSE")).andExpect(status().isNoContent());
    final MemoryService products = memories.forBoard(board);
    products.refresh();
    assertThat(memories.lessonsForBoard(board).display()).isEmpty();
    final String queue = "/r/" + board.id() + "/knowledge/proposals";
    mvc.perform(get(queue).session(session)).andExpect(status().isOk())
        .andExpect(content().string(containsString("Saved as engineering advice")))
        .andExpect(content().string(containsString("id=\"lesson-result\"")));
    mvc.perform(post(queue + "/" + chat.lastAnswer().orElseThrow().id() + "/accept")
        .session(session).param("token", token).param("revision", "")
        .param("body", "Check for stale results.")).andExpect(redirectedUrl(queue));
    products.refresh();
    assertThat(products.getMemories()).isEmpty();
    assertThat(memories.lessonsForBoard(board).display()).singleElement()
        .satisfies(entry -> assertThat(entry.content()).isEqualTo("Check for stale results."));
  }

  @Test
  void protectsDisabledKnowledgeAndKeepsProductIdentity(@Autowired MockMvc mvc,
      @Autowired BoardMemoryManager memories, @Autowired BoardSettingsManager settings)
      throws Exception {
    final MemoryService products = memories.forBoard(board);
    final MemoryDbo old = products.createProduct("Refresh", List.of("UI"), "Previous text.");
    final Conversation chat = saveRequest(mvc, "PRODUCT");
    settings.knowledgeEnabled(board, false);
    mvc.perform(decide(chat, "APPROVE")).andExpect(status().isBadRequest());
    assertThat(products.getMemories()).containsExactly(old);
    settings.knowledgeEnabled(board, true);
    mvc.perform(get(path + "/knowledge/" + chat.lastAnswer().orElseThrow().id()))
        .andExpect(jsonPath("$[0].summary").value("Refresh"))
        .andExpect(jsonPath("$[0].title").doesNotExist());
    mvc.perform(decide(chat, "OVERWRITE").param("target", old.entryId().toString())
        .param("expected", old.revision())).andExpect(status().isNoContent());
    products.refresh();
    final MemoryDbo updated = products.find(old.entryId()).orElseThrow();
    assertThat(updated.memorySummary()).isEqualTo("Testing filter changes");
    assertThat(updated.memoryId()).isEqualTo(old.memoryId());
    assertThat(updated.memory()).startsWith("Finish an older refresh");
    final Conversation lesson = saveRequest(mvc, "LESSON");
    mvc.perform(decide(lesson, "APPROVE")).andExpect(status().isNoContent());
    assertThat(memories.lessonsForBoard(board).display()).hasSize(1);
    mvc.perform(decide(saveRequest(mvc, "PRODUCT"), "PROPOSE")).andExpect(status().isNoContent());
    assertThat(memories.suggestionsForBoard(board).queue().next().orElseThrow()
        .suggestion().lesson()).isFalse();
    assertThat(products.getMemories()).containsExactly(updated);
  }

  @Test
  void replacesOnlyTheReviewedLessonRevision(@Autowired MockMvc mvc,
      @Autowired BoardMemoryManager memories) throws Exception {
    final LessonService lessons = memories.lessonsForBoard(board);
    final LessonDbo old = lessons.create("Title", "Old", List.of("UI"), Optional.empty());
    final Conversation chat = saveRequest(mvc, "LESSON");
    mvc.perform(get(path + "/knowledge/" + chat.lastAnswer().orElseThrow().id()))
        .andExpect(jsonPath("$[0].content").value("Old"));
    final LessonDbo changed = lessons.update(old.entryId(), "Edited", "New", List.of("UI"));
    mvc.perform(decide(chat, "OVERWRITE")).andExpect(status().isBadRequest());
    mvc.perform(decide(chat, "OVERWRITE").param("target", old.entryId().toString())
        .param("expected", old.revision().toString())).andExpect(status().isBadRequest());
    assertThat(lessons.display()).containsExactly(changed);
    mvc.perform(decide(chat, "OVERWRITE").param("target", old.entryId().toString())
        .param("expected", changed.revision().toString())).andExpect(status().isNoContent());
    assertThat(lessons.display()).singleElement().satisfies(entry -> {
      assertThat(entry.entryId()).isEqualTo(old.entryId());
      assertThat(entry.categories()).containsExactly("Board");
      assertThat(entry.content()).startsWith("Finish an older refresh");
    });
  }

  // Interview and template rules only need the saved discussion and its resumable thread.
  private Conversation completedChat(String text) throws IOException {
    final EngineChoice engine = new EngineChoice("fixture", null, null);
    final TurnDbo turn = chats.begin(room.read(), Kind.CHAT, text, List.of(), Optional.of(engine));
    chats.exchanges().prepare(turn, "test", FIRST, engine, "Discuss", Optional.empty());
    chats.exchanges().record(turn,
        new HarnessResult(ANSWER, Optional.of(engine), Optional.empty()));
    chats.exchanges().finish(turn, Status.COMPLETED, Optional.of(thread), Optional.empty());
    final Conversation chat = room.read();
    assertThat(chat.latest().orElseThrow().attempt().status()).isEqualTo(Status.COMPLETED);
    assertThat(chat.lastAnswer().orElseThrow().thread()).contains(thread);
    return chat;
  }

  private String question(MockMvc mvc, String text, String... categories) throws Exception {
    final Conversation before = room.read();
    final MockHttpServletRequestBuilder request = multipart(path + "/messages").session(session)
        .param("ticketToken", token).param("revision", before.revision()).param("text", text);
    if (categories.length > 0) {
      request.param("categories", categories);
    }
    mvc.perform(request).andExpect(status().isAccepted());
    return answer(before);
  }

  private String followUp(String text) throws Exception {
    final Conversation before = room.read();
    room.send(before.revision(), Kind.CHAT, text, List.of(), Optional.empty());
    return answer(before);
  }

  private String answer(Conversation before) throws Exception {
    final Pending run = pending.poll(5, TimeUnit.SECONDS);
    run.complete(ANSWER, thread);
    assertThat(finished().turns().getLast().attempt().status()).isEqualTo(Status.COMPLETED);
    assertThat(run.request().access()).isEqualTo(HarnessRequest.Access.READ_ONLY);
    if (!before.turns().isEmpty()) {
      assertThat(run.request().thread()).contains(new HarnessThread(thread, false));
    }
    return run.request().prompt();
  }

  @Test
  void pinsReferencesButAllowsOtherReadOnlyLookups(@Autowired MockMvc mvc,
      @Autowired BoardMemoryManager memories, @Autowired BoardMcpAccess access) throws Exception {
    final MemoryService catalog = memories.forBoard(board);
    final LessonService lessons = memories.lessonsForBoard(board);
    final LessonDbo lesson = lessons.create("Layout", "Old body", List.of("UI"), Optional.empty());
    final MemoryDbo reference = catalog.createProduct("Usage", List.of("UI"),
        "Reference summary\n" + "Details ".repeat(100));
    catalog.createProduct("Outside", List.of("ExcludedCategory93"), "Extra knowledge.");
    final String revision = catalog.current().revision();
    when(harness.supportsBoardMcp()).thenReturn(true);
    access.listening(8081);
    try {
      mvc.perform(post(path + "/messages").session(session).param("ticketToken", token)
          .param("revision", room.read().revision()).param("text", "Check")
          .param("categories", "UI")).andExpect(status().isAccepted());
      final Pending run = pending.poll(5, TimeUnit.SECONDS);
      try {
        final McpConnection connection = run.request().mcp().orElseThrow();
        assertThat(run.request().prompt()).contains("get_product_knowledge", "get_lesson",
            "search_knowledge", reference.entryId().toString(), lesson.entryId().toString())
            .doesNotContain("Old body", "Details", "Extra knowledge.", "ExcludedCategory93");
        lessons.update(lesson.entryId(), "Layout", "New body", List.of("UI"));
        assertThat(tool(run.request(), "get_lesson", "{\"id\":\"" + lesson.entryId() + "\"}"))
            .contains(revision, "Old body").doesNotContain("New body");
        mvc.perform(post(connection.endpoint().getPath()).header("Host", "127.0.0.1:8081")
            .header("Authorization", "Bearer " + connection.token()).with(request -> {
              request.setLocalPort(8081);
              return request;
            }).accept("application/json", "text/event-stream").contentType("application/json")
            .content("""
                {"jsonrpc":"2.0","id":1,"method":"tools/call","params":{
                  "name":"search_knowledge","arguments":{"category":"ExcludedCategory93"}}}
                """)).andExpect(status().isOk())
            .andExpect(jsonPath("$.result.structuredContent.revision").value(revision))
            .andExpect(jsonPath("$.result.structuredContent.entries[0].summary")
                .value("Outside"));
      } finally {
        run.complete(ANSWER, thread);
      }
      assertThat(finished().categories()).containsExactly("UI");
      assertThat(question(mvc, "Next")).contains(lesson.entryId().toString());
      assertThat(question(mvc, "Unchanged")).doesNotContain(lesson.entryId().toString());
    } finally {
      access.listening(0);
    }
  }

  @Test
  void reportsSelectedInvestigationsAndExportsAttempts(@Autowired MockMvc mvc,
      @Autowired BoardBaseService boards) throws Exception {
    final InvestigationStore store = new InvestigationStore(boards.sourceCheckoutDirectory(board));
    final EngineChoice engine = new EngineChoice("fixture", new AIModel("chat"), null);
    when(harness.cost(engine)).thenReturn(Optional.of(TokenCost.perMillion(
        BigDecimal.ONE, BigDecimal.ONE, BigDecimal.ONE)));
    final Conversation first = pricedChat(store, engine, "Search suggestions", 1,
        List.of("Search", "Interface"));
    final Conversation second = pricedChat(store, engine, "Filter by date", 2, List.of("Search"));
    final Conversation third = pricedChat(store, engine, "Keyboard navigation", 3,
        List.of("Interface"));
    final Conversation last = pricedChat(store, engine, "Index refresh", 4, List.of());
    final String home = "/r/" + board.id() + "/";
    final String action = home + "investigations/statistics";
    final String page = body(mvc.perform(get(home).session(session)).andReturn());
    assertThat(page).containsSubsequence("investigation-actions", "formaction=\"" + action + "\"",
        "Statistics</button>");
    assertThat(page).containsSubsequence("Search suggestions</strong>", "1 turn ·",
        "title=\"Tokens in estimate: 1,004,000\nUncached input: 1,000,000\nCached input: 3,000\n"
            + "Output: 1,000\n\nEstimated USD. Subscription allowances and credit pricing "
            + "may differ.",
        "Includes retrospective estimates at current rates.\">$1.00</span> ·")
        .doesNotContain("Private question", "Private prompt", "Private reply", "Private error");
    final String[] selected = {selection(first), selection(second), selection(third),
        selection(last), selection(first)};
    final String html = body(mvc.perform(post(action).session(session).param("ticketToken", token)
        .param("selected", selected)).andExpect(status().isOk()).andReturn());
    assertThat(html).containsOnlyOnce(selection(first)).containsSubsequence(
        "Investigation statistics", "data-download", "action=\"" + action + "\"",
        selection(second), "Export HTML report", "Selected investigations", ">4<", "$10.02",
        "10,016,000", "Active", "Elapsed", "Most expensive", "Index refresh", "$4.00",
        "Keyboard navigation", "Filter by date", "Cheapest", "Search suggestions", "$1.00",
        "Filter by date", "Keyboard navigation", "Investigations by category", "Interface",
        ">2<", "Search", ">2<", "Uncategorized", ">1<", "Usage by investigation",
        home + "investigations/" + first.header().id(), "1,000,000", "3,000", "1,000",
        "1,004,000", "Total", "$10.02")
        .doesNotContain("Questions", "Private question", "Private prompt", "Private reply",
            "App uptime");
    final String report = body(mvc.perform(post(action).session(session).param("ticketToken", token)
            .param("selected", selected).param("download", "true"))
        .andExpect(status().isOk()).andExpect(content().contentTypeCompatibleWith("text/html"))
        .andExpect(header().string("Content-Disposition",
            "attachment; filename=\"investigation-statistics.html\"")).andReturn());
    assertThat(report).containsSubsequence("Generated", "Investigation statistics", "UTC",
        "Selected investigations", "$10.02", "10,016,000", "Most expensive",
        "href=\"#" + last.header().id() + "\"", "Cheapest", "Investigations by category",
        "Usage by investigation", "id=\"" + first.header().id() + "\"", "Search suggestions",
        "Uncached input", "1,000,000", "Run 1", "Chat", "Attempt 1", "Failed", "Started",
        "Finished", "Run 2", "Attempt 2", "Cached input", "3,000")
        .doesNotContain("Questions", "Private question", "Private prompt", "Private reply",
            "Private error", token, "ticketToken", "<script", "<link", "<form", home, "App uptime");
    assertThat(store.read(first.header().id())).isEqualTo(first);
  }

  private Conversation pricedChat(InvestigationStore store, EngineChoice engine, String title,
      int units, List<String> categories) throws IOException {
    final UUID id = store.create(title).id();
    final TurnDbo turn = store.begin(store.read(id), new InvestigationMessage(Kind.CHAT,
        "Private question", List.of(), Optional.of(engine), Optional.of(categories)));
    if (units == 1) {
      store.exchanges().record(turn, new HarnessResult("Private reply", Optional.of(engine),
          Optional.of(new TokenUsage(1000, OptionalLong.of(0), 0))));
      store.exchanges().finish(turn, Status.FAILED, Optional.empty(), Optional.of("Private error"));
      store.retry(store.read(id));
    }
    store.exchanges().prepare(turn, "test", FIRST, engine, "Private prompt", Optional.empty());
    final long input = units * 1_000_000L + (units == 1 ? 2000 : 3000);
    final TokenUsage usage = new TokenUsage(input, OptionalLong.of(3000), 1000);
    store.exchanges().record(turn, new HarnessResult("{\"answer\":\"Private reply\"}",
        Optional.of(engine), Optional.of(usage)));
    store.exchanges().finish(turn, Status.COMPLETED, Optional.of(thread), Optional.empty());
    return store.read(id);
  }

  @Test
  void guardsInvestigationStatisticsAndLabelsMissingUsage(@Autowired MockMvc mvc,
      @Autowired BoardBaseService boards) throws Exception {
    final String home = "/r/" + board.id() + "/";
    final String action = home + "investigations/statistics";
    final String empty = selection(room.read());
    final InvestigationStore store = new InvestigationStore(boards.sourceCheckoutDirectory(board));
    final EngineChoice engine = new EngineChoice("fixture", new AIModel("unpriced"), null);
    final Conversation chat = pricedChat(store, engine, "Review <script>", 2, List.of());
    assertThat(body(mvc.perform(get(home)).andReturn()))
        .containsSubsequence("Review &lt;script&gt;</strong>", "1 turn ·",
            "Reported tokens: 2,004,000", "Model pricing unavailable.\">Unavailable</span>")
        .contains("title=\"No token usage with known rates.\">—</span>");
    mvc.perform(post(action).session(session).param("selected", empty).param("download", "true"))
        .andExpect(status().isForbidden());
    mvc.perform(post(action).session(session).param("ticketToken", token))
        .andExpect(redirectedUrl(home));
    mvc.perform(post(action).session(session).param("ticketToken", token).param("selected", "bad"))
        .andExpect(status().isBadRequest());
    final String html = body(mvc.perform(post(action).session(session).param("ticketToken", token)
            .param("selected", empty, selection(chat)).param("download", "true"))
        .andExpect(status().isOk()).andReturn());
    assertThat(html).contains("No fully priced investigations", "2,004,000 partial",
        "Model pricing unavailable", "No runs recorded", "Review &lt;script&gt;")
        .doesNotContain("<script>");
    room.archive(room.read().revision());
    final List<String> stale = List.of(empty, selection(room.read()), UUID.randomUUID() + ":gone");
    for (final String invalid : stale) {
      mvc.perform(post(action).session(session).param("ticketToken", token)
              .param("selected", selection(chat), invalid).param("download", "true"))
          .andExpect(redirectedUrl(home)).andExpect(header().doesNotExist("Content-Disposition"))
          .andExpect(flash().attribute("ticketActionError", containsString("selection changed")));
    }
  }

  @Test
  void archivesOnlyCheckedInvestigationsFromTheBoard(@Autowired MockMvc mvc,
      @Autowired InvestigationManager manager) throws Exception {
    doReturn(reply(ANSWER, thread)).when(harness).start(any());
    room.send(room.read().revision(), Kind.CHAT, "Question", List.of(), Optional.empty());
    final Conversation first = finished();
    final InvestigationRoom second = manager.room(board, manager.create(board, "Second").id());
    manager.create(board, "Keep active");
    final String home = "/r/" + board.id() + "/";
    final String archive = home + "investigations/archive";
    final String page = body(mvc.perform(get(home).session(session)).andReturn());
    assertThat(page).containsSubsequence("Investigations (3)", "href=\"" + path + "\"", "</a>",
        "type=\"checkbox\"", "form=\"investigation-actions\"", "name=\"selected\"",
        "value=\"" + selection(first) + "\"", "aria-label=\"Select investigation Questions\"")
        .contains("value=\"" + selection(second.read()) + "\"");

    mvc.perform(post(archive).session(session).param("selected", selection(first)))
        .andExpect(status().isForbidden());
    mvc.perform(post(archive).session(session).param("ticketToken", token)
        .param("selected", selection(first), "bad-id:revision")).andExpect(status().isBadRequest());
    assertThat(room.read().header().archived()).isFalse();
    mvc.perform(post(archive).session(session).param("ticketToken", token)
        .param("selected", selection(first), selection(second.read())))
        .andExpect(redirectedUrl(home)).andExpect(flash().attributeCount(0));

    assertThat(room.read().header().archived()).isTrue();
    assertThat(room.read().turns()).isEqualTo(first.turns());
    assertThat(second.read().header().archived()).isTrue();
    assertThat(body(mvc.perform(get(home)).andReturn()))
        .contains("Investigations (1)", "Keep active")
        .contains("data-archived-chat=\"" + first.header().id() + "\"", "data-answer-count=\"1\"")
        .doesNotContain("href=\"" + path + "\"", "Select investigation Second");
    assertThat(body(mvc.perform(get(archive)).andReturn())).contains("Questions", "Second")
        .doesNotContain("Keep active", "form=\"investigation-actions\"");
  }

  @Test
  void trashesOnlySelectedInvestigationsAfterValidatingTheWholeRequest(@Autowired MockMvc mvc,
      @Autowired InvestigationManager manager) throws Exception {
    doReturn(reply(ANSWER, thread)).when(harness).start(any());
    room.send(room.read().revision(), Kind.CHAT, "Question", List.of(), Optional.empty());
    final Conversation first = finished();
    final Conversation second = manager.room(board, manager.create(board, "Search filters").id())
        .read();
    manager.create(board, "Release notes");
    final String home = "/r/" + board.id() + "/";
    final String trash = home + "investigations/trash";
    final String page = body(mvc.perform(get(home).session(session)).andReturn());
    assertThat(page).containsSubsequence("id=\"investigation-actions\"", ">Archive</button>",
        "value=\"TRASH\"", "formaction=\"" + trash + "\"", ">Trash…</button>");
    mvc.perform(post(trash).session(session).param("selected", selection(first)))
        .andExpect(status().isForbidden());
    mvc.perform(post(trash).session(session).param("ticketToken", token)
        .param("selected", selection(first), "bad-id:revision")).andExpect(status().isBadRequest());
    assertThat(room.read()).isEqualTo(first);

    mvc.perform(post(trash).session(session).param("ticketToken", token)
        .param("selected", selection(first), selection(second), selection(first)))
        .andExpect(redirectedUrl(home)).andExpect(flash().attributeCount(1))
        .andExpect(flash().attribute("trashedInvestigations",
            List.of(first.header().id(), second.header().id())));
    assertThat(manager.list(board)).extracting(card -> card.item().title())
        .containsExactly("Release notes");
    final String after = body(mvc.perform(get(home).session(session)).andReturn());
    assertThat(after).contains("data-trashed-chat=\"" + first.header().id() + "\"",
        "data-trashed-chat=\"" + second.header().id() + "\"", "Select investigation Release notes")
        .doesNotContain("href=\"" + path + "\"", "Select investigation Search filters");
  }

  @ParameterizedTest
  @ValueSource(strings = {"archive", "trash"})
  void streamsInvestigationProgressAndReturnsOnlySuccessfullyTrashedIds(String action,
      @Autowired MockMvc mvc) throws Exception {
    final Conversation current = room.read();
    final String path = "/r/" + board.id() + "/investigations/" + action;
    final String stream = body(mvc.perform(post(path).session(session).param("ticketToken", token)
        .param("selected", UUID.randomUUID() + ":gone", selection(current), selection(current))
        .accept("application/x-ndjson")).andExpect(status().isOk()).andReturn());
    assertThat(stream).containsSubsequence("\"progress\":0", "0 of 2 processed",
        "\"progress\":50", "1 of 2 processed", "\"type\":\"result\"", "\"total\":2",
        "\"succeeded\":1", "Skipped 1");
    if (action.equals("trash")) {
      assertThat(stream).contains("\"trashed\":[\"" + current.header().id() + "\"]");
    } else {
      assertThat(stream).contains("\"trashed\":[]");
      assertThat(room.read().header().archived()).isTrue();
    }
  }

  @ParameterizedTest
  @ValueSource(strings = {"archive", "trash"})
  void skipsChangedRunningAndMissingInvestigationsWithoutBlockingOthers(String action,
      @Autowired MockMvc mvc, @Autowired InvestigationManager manager) throws Exception {
    final InvestigationRoom changed = manager.room(board, manager.create(board, "Before").id());
    final Conversation before = changed.read();
    changed.change(before.revision(), "After", false);
    final InvestigationRoom idle = manager.room(board, manager.create(board, "Idle").id());
    final String home = "/r/" + board.id() + "/";
    room.send(room.read().revision(), Kind.CHAT, "Working", List.of(), Optional.empty());
    final Pending run = pending.poll(5, TimeUnit.SECONDS);
    try {
      final String working = selection(room.read());
      assertThat(body(mvc.perform(get(home)).andReturn())).contains("Working…")
          .containsPattern("<input type=\"checkbox\"(?=[^>]*disabled)[^>]*value=\""
              + working + "\"");
      final Conversation selected = idle.read();
      mvc.perform(post(home + "investigations/" + action).session(session)
          .param("ticketToken", token)
          .param("selected", selection(before), working, UUID.randomUUID() + ":gone",
              selection(selected)))
          .andExpect(redirectedUrl(home))
          .andExpect(flash().attribute("ticketActionError", containsString("Skipped 3")));
      assertThat(changed.read().header().archived()).isFalse();
      assertThat(changed.read().header().title()).isEqualTo("After");
      if (action.equals("trash")) {
        assertThat(manager.exists(board, selected.header().id())).isFalse();
      } else {
        assertThat(idle.read().header().archived()).isTrue();
      }
    } finally {
      run.complete(ANSWER, thread);
    }
    assertThat(finished().header().archived()).isFalse();
  }

  private static String selection(Conversation chat) {
    return chat.header().id() + ":" + chat.revision();
  }

  @Test
  void usesInvestigationSettingsWhenTheFirstMessageOmitsModelAndEffort(
      @Autowired MockMvc mvc, @Autowired BoardSettingsManager settings) throws Exception {
    final EngineChoice suggested = new EngineChoice("fixture", new AIModel("chat"), AIEffort.HIGH);
    settings.saveBoardSettings(board, settings.loadActualSettings(board).orElseThrow().toBuilder()
        .suggestedDesignEngine(Optional.of(
            new EngineChoice("fixture", new AIModel("planner"), AIEffort.MAX)))
        .suggestedInvestigationEngine(Optional.of(suggested)).build());

    mvc.perform(post(path + "/messages").session(session).param("ticketToken", token)
        .param("revision", room.read().revision()).param("text", "Question"))
        .andExpect(status().isAccepted());
    final Pending run = pending.poll(5, TimeUnit.SECONDS);
    run.complete(ANSWER, thread);
    assertThat(finished().lastAnswer().orElseThrow().engine()).contains(suggested);
    assertThat(run.request().choice()).isEqualTo(suggested);
  }

  @Test
  void suggestsInvestigationSettingsAndKeepsTheChosenEngineForThisInvestigation(
      @Autowired MockMvc mvc, @Autowired BoardSettingsManager settings) throws Exception {
    final EngineChoice suggested = new EngineChoice("fixture", new AIModel("saved"), AIEffort.HIGH);
    final EngineChoice selected = new EngineChoice("fixture", new AIModel("fast"), AIEffort.LOW);
    when(harness.supportedChoices()).thenReturn(List.of(selected));
    settings.saveBoardSettings(board, settings.loadActualSettings(board).orElseThrow().toBuilder()
        .suggestedInvestigationEngine(Optional.of(suggested)).build());
    final String html = body(mvc.perform(get(path)).andExpect(status().isOk()).andReturn());
    assertThat(html.replaceAll("\\s+", " ")).containsSubsequence(
        "id=\"composer\"", "name=\"text\"", "id=\"investigation-engine\"",
        "for=\"investigation-model\"", ">Model</label>",
        "<select name=\"model\" id=\"investigation-model\">", "value=\"\">Tool default",
        "value=\"fast\"", "value=\"saved\" selected", "</select>",
        ">Effort</span>", "<select name=\"effort\">", "value=\"\">Tool default",
        "value=\"HIGH\" selected", "</select>", "</fieldset>", "id=\"send\"")
        .doesNotContain("id=\"change-model\"", "id=\"model-options\"");

    mvc.perform(multipart(path + "/messages").session(session).param("ticketToken", token)
        .param("revision", room.read().revision()).param("text", "Question")
        .param("model", "fast").param("effort", "LOW").param("harness", "other"))
        .andExpect(status().isAccepted());
    final Pending first = pending.poll(5, TimeUnit.SECONDS);
    first.complete("invalid", thread);
    final Conversation failed = finished();
    assertThat(first.request().choice()).isEqualTo(selected);
    assertThat(failed.latest().orElseThrow().attempt().status()).isEqualTo(Status.FAILED);
    assertThat(body(mvc.perform(get(path)).andReturn())).doesNotContain("investigation-engine");
    mvc.perform(post(path + "/retry").session(session).param("ticketToken", token)
        .param("revision", failed.revision())).andExpect(status().isAccepted());
    final Pending retry = pending.poll(5, TimeUnit.SECONDS);
    retry.complete(ANSWER, thread);
    final Conversation answered = finished();
    assertThat(retry.request().choice()).isEqualTo(selected);
    assertThat(answered.lastAnswer().orElseThrow().engine()).contains(selected);
    mvc.perform(post(path + "/messages").session(session).param("ticketToken", token)
        .param("revision", answered.revision()).param("text", "Switch").param("effort", "MAX"))
        .andExpect(status().isConflict());
    room.send(answered.revision(), Kind.CHAT, "Next", List.of(), Optional.empty());
    final Pending next = pending.poll(5, TimeUnit.SECONDS);
    next.complete(ANSWER, thread);
    assertThat(finished().turns()).hasSize(2);
    assertThat(next.request().choice()).isEqualTo(selected);
    assertThat(settings.loadTicketDefaults(board).suggestedInvestigationEngine()).contains(suggested);
    final Pending legacy = interview(mvc, "SINGLE", "Export");
    assertThat(legacy.request().choice()).isEqualTo(selected);
    legacy.complete("""
        {"answer":"Export.","questions":["Which rows?"]}
        """, thread);
    finished();
  }

  @Test
  void rejectsInvalidSelectionsBeforeWritingAndAllowsToolDefaults(
      @Autowired MockMvc mvc, @Autowired BoardSettingsManager settings) throws Exception {
    final EngineChoice suggested = new EngineChoice("fixture", new AIModel("saved"), AIEffort.HIGH);
    settings.saveBoardSettings(board, settings.loadActualSettings(board).orElseThrow().toBuilder()
        .suggestedInvestigationEngine(Optional.of(suggested)).build());
    final String revision = room.read().revision();
    for (final String field : List.of("model", "effort")) {
      mvc.perform(post(path + "/messages").session(session).param("ticketToken", token)
          .param("revision", revision).param("text", "Question").param(field, "invalid"))
          .andExpect(status().isBadRequest());
    }
    assertThat(room.read().turns()).isEmpty();
    mvc.perform(multipart(path + "/messages").session(session).param("ticketToken", token)
        .param("revision", revision).param("text", "Question").param("model", "")
        .param("effort", "")).andExpect(status().isAccepted());
    final Pending run = pending.poll(5, TimeUnit.SECONDS);
    run.complete(ANSWER, thread);
    assertThat(finished().lastAnswer().orElseThrow().engine())
        .contains(new EngineChoice("fixture", null, null));
  }

  @Test
  void composerOffersMarkdownToolsOnTheMessageField(@Autowired MockMvc mvc) throws Exception {
    final String html = body(mvc.perform(get(path)).andExpect(status().isOk()).andReturn());
    assertThat(html).containsSubsequence("id=\"composer\"", "data-markdown-editor",
        "data-preview-url=\"/markdown/preview\"", "data-markdown-toolbar", "aria-label=\"Bold\"",
        "aria-label=\"Italic\"", "aria-label=\"Inline code\"",
        "aria-controls=\"chat-message-preview\"", "id=\"chat-message\"", "name=\"text\"",
        "aria-label=\"Message\"", "maxlength=\"100000\"", "rows=\"3\"",
        "id=\"chat-message-preview\"", "/markdown-editor.js", "id=\"send\"");
  }

  @Test
  void showsSuggestionCardsWithBoardRegistrationDefaults(@Autowired MockMvc mvc) throws Exception {
    final String html = mvc.perform(get(path)).andExpect(status().isOk()).andReturn()
        .getResponse().getContentAsString(StandardCharsets.UTF_8);
    assertThat(html).contains("name=\"interview\" value=\"SINGLE\"",
        "name=\"interview\" value=\"BREAKDOWN\"", "value=\"suggest\"")
        .contains("aria-labelledby=\"order-title\"", "id=\"order-title\">Create tickets",
            "class=\"segments\" role=\"radiogroup\" aria-labelledby=\"ticket-mode\"",
            "aria-describedby=\"maximum-help\"")
        .doesNotContain("value=\"draft\"", "name=\"kind\"", "id=\"order-yolo-warning\"");
    assertThat(html).contains("name=\"aiTests\" checked=\"checked\"");
    assertThat(html).containsSubsequence("id=\"ticket-proposal\"", "class=\"ticket-card\"",
        "aria-haspopup=\"dialog\"", "data-priority=\"MEDIUM\"", "<code></code>",
        "class=\"ticket-category-labels\"", "class=\"ticket-card-footer\"",
        "name=\"ready\" checked=\"checked\"", "Mark ready", "name=\"skipDesign\"",
        "Skip design", "name=\"aiTests\"", "AI tests", "secondary-action review-reject",
        "Reject suggestion", "secondary-action", "Edit ticket", "primary-action",
        "Register ticket", "<dialog class=\"proposal-details\"")
        .doesNotContain("name=\"skipDesign\" checked");
  }

  @Test
  void editsSuggestionThroughRegistrationWithIndependentEngines(@Autowired MockMvc mvc,
      @Autowired BoardTicketManager boards) throws Exception {
    when(harness.supportedChoices()).thenReturn(List.of(
        new EngineChoice("fixture", new AIModel("suggested"), AIEffort.HIGH)));
    final TicketAttachmentUpload file = new TicketAttachmentUpload("note.txt", "text/plain",
        () -> new ByteArrayInputStream("note".getBytes(StandardCharsets.UTF_8)));
    final String suggested = proposals(file.id(), true)
        .replace("\"model\":null,\"effort\":null", "\"model\":\"suggested\",\"effort\":\"HIGH\"")
        .replace("\"proposedTestableGoals\":[]", "\"proposedTestableGoals\":[\"First\",\"Second\"]");
    automaticReplies(suggested);
    room.send(room.read().revision(), Kind.CHAT, "Question", List.of(file), Optional.empty());
    room.send(finished().revision(), Kind.SINGLE, "", List.of(), Optional.empty());
    final Conversation chat = finished();
    final String tickets = "/r/" + board.id() + "/tickets";
    final MultiValueMap<String, String> params = new LinkedMultiValueMap<>();
    params.set("investigation", chat.header().id().toString());
    params.set("turn", chat.latest().orElseThrow().message().id().toString());
    params.set("revision", chat.revision());
    params.set("proposal", "1");
    final String html = body(mvc.perform(get(tickets + "/new").session(session).params(params)
        .param("ready", "false").param("skipDesign", "true")).andExpect(status().isOk())
        .andReturn());
    assertThat(html).contains("id=\"ticket-editor\"", "value=\"Draft\"", "Apply", "First", "Second",
        "data-markdown-toolbar", "aria-controls=\"ticket-description-preview\"",
        "name=\"branchSuffix\"", "name=\"retainedAttachments\"", "note.txt", "open=\"open\"",
        "name=\"proposal\" value=\"1\"", "name=\"skipDesign\" value=\"true\" checked")
        .containsSubsequence("designEngine.model", "value=\"suggested\"", "designEngine.effort",
            "value=\"HIGH\" selected", "implementationEngine.model", "value=\"suggested\"")
        .doesNotContain("name=\"ready\" value=\"true\" checked");

    final TicketGitRepoStorage store = boards.forBoard(board);
    final String reference = "${attachment:" + file.id() + "}";
    params.set("ticketToken", token);
    params.set("title", "Revised");
    params.set("description", "Apply " + reference);
    params.set("goals", "Check " + reference);
    params.set("priority", "HIGH");
    params.set("skipDesign", "true");
    params.set("branchSuffix", "custom");
    params.set("retainedAttachments", file.id().toString());
    params.set("designEngine.harness", "fixture");
    params.set("designEngine.model", "planner");
    params.set("designEngine.effort", "LOW");
    params.set("implementationEngine.harness", "fixture");
    params.set("implementationEngine.model", "coder");
    params.set("implementationEngine.effort", "invalid");
    mvc.perform(post(tickets).session(session).params(params)).andExpect(status().isBadRequest())
        .andExpect(content().string(containsString("implementationEngine-effort-error")))
        .andExpect(content().string(containsString("note.txt")));
    assertThat(store.tickets().listActive()).isEmpty();
    params.set("implementationEngine.effort", "MAX");
    final MvcResult saved = mvc.perform(multipart(tickets)
        .file(new MockMultipartFile("attachments", "added.txt", "text/plain", new byte[] {1}))
        .session(session).params(params)).andExpect(status().is3xxRedirection()).andReturn();
    final TicketId id = room.read().latest().orElseThrow().promotions().getFirst().ticketId();
    assertThat(saved.getResponse().getRedirectedUrl()).isEqualTo(tickets + "/" + id);
    final TicketDbo created = store.tickets().find(id).orElseThrow();
    assertThat(created.title()).isEqualTo("Revised");
    assertThat(created.priority()).isEqualTo(TicketPriority.HIGH);
    assertThat(created.branchName()).isEqualTo("canai/" + id + "_custom");
    assertThat(created.ready()).isFalse();
    assertThat(created.skipDesign()).isTrue();
    assertThat(created.suggestedDesignEngine())
        .isEqualTo(new EngineChoice("fixture", new AIModel("planner"), AIEffort.LOW));
    assertThat(created.suggestedImplementationEngine())
        .isEqualTo(new EngineChoice("fixture", new AIModel("coder"), AIEffort.MAX));
    assertThat(store.origins().list(id).getFirst().investigationId()).isEqualTo(chat.header().id());
    assertThat(store.attachments().list(id)).hasSize(2);
    assertThat(store.description(id)).doesNotContain(reference);
    assertThat(store.children(id).goals().getFirst().text())
        .isEqualTo(store.description(id).replace("Apply", "Check"));
    mvc.perform(post(tickets).session(session).params(params))
        .andExpect(redirectedUrl(tickets + "/" + id));
    assertThat(store.tickets().listActive()).hasSize(1);
    room.archive(room.read().revision());
    mvc.perform(post(tickets).session(session).params(params)).andExpect(status().isConflict());
  }

  private TicketId prerequisite(BoardTicketManager boards) throws IOException {
    final EngineChoice engine = new EngineChoice("fixture", null, null);
    return boards.forBoard(board).tickets().createTicket(new TicketDraft("Storage", "Store filters",
        TicketPriority.MEDIUM, false, engine, engine)).id();
  }

  @ParameterizedTest
  @ValueSource(booleans = {true, false})
  void onlyExplicitRequestsSupplyExistingLinks(boolean requested, @Autowired MockMvc mvc,
      @Autowired BoardTicketManager boards, @Autowired DependencyGate gate) throws Exception {
    final TicketId id = prerequisite(boards);
    final TicketAttachmentUpload file = new TicketAttachmentUpload("note.txt", "text/plain",
        () -> new ByteArrayInputStream(new byte[0]));
    final String draft = proposals(file.id(), true)
        .replace("Apply", "Related search result " + id)
        .replace("\"dependsOnTicketIds\":[]", "\"dependsOnTicketIds\":"
            + (requested ? "[\"" + id + "\"]" : "[]"));
    automaticReplies(draft);
    room.send(room.read().revision(), Kind.CHAT, "Related " + id, List.of(file), Optional.empty());
    room.send(finished().revision(), Kind.SINGLE, requested ? "Wait for " + id : "Draft it",
        List.of(), Optional.empty());
    final Conversation chat = finished();
    final Conversation.Turn turn = chat.latest().orElseThrow();
    final List<TicketId> links = requested ? List.of(id) : List.of();
    assertThat(turn.proposal(1).dependsOnTicketIds()).isEqualTo(links);
    final String html = body(mvc.perform(get("/r/" + board.id() + "/tickets/new")
        .session(session).param("investigation", chat.header().id().toString())
        .param("revision", chat.revision()).param("turn", turn.message().id().toString())
        .param("proposal", "1")).andExpect(status().isOk()).andReturn());
    assertThat(html.contains("Keep prerequisite " + id)).isEqualTo(requested);
    final Selection edit = PromotionPlan.suggested(turn, 1, true, false, true, List.of());
    final TicketId saved = room.promote(chat.revision(), turn.message().id(), List.of(edit),
        "Reviewer").getFirst();
    final TicketGitRepoStorage store = boards.forBoard(board);
    assertThat(store.dependencies().list(saved)).isEqualTo(links);
    assertThat(gate.snapshot(board, store).check(store.metadata(saved)).allowed())
        .isEqualTo(!requested);
  }

  @Test
  void mentioningSubtasksDoesNotConvertAnImplementation(@Autowired MockMvc mvc)
      throws Exception {
    final Pending chat = discussion(mvc, "An Implementation ticket about subtask headings.");
    final ObjectNode draft = sequentialDraft("Document this example\n## Ordered subtasks\nWest");
    ((ObjectNode) draft.at("/tickets/0/work")).put("type", "IMPLEMENTATION");
    chat.complete(draftAnswer(draft.toString()), thread);
    final Conversation.Turn turn = finished().latest().orElseThrow();
    assertThat(turn.proposal(1).work().type()).isEqualTo(TicketType.IMPLEMENTATION);
    assertThat(turn.proposal(1).text()).isEqualTo(draft.at("/tickets/0/text").asText());
  }

  @ParameterizedTest
  @ValueSource(booleans = {true, false})
  void registersOneSequentialParentFromReopenedChat(boolean manual, @Autowired MockMvc mvc,
      @Autowired BoardTicketManager boards, @Autowired BoardMemoryManager memories,
      @Autowired BoardBaseService bases) throws Exception {
    memories.forBoard(board).createCategory("Storage");
    final TicketId base = prerequisite(boards);
    final EngineChoice planner = new EngineChoice("fixture", new AIModel("planner"), AIEffort.LOW);
    final EngineChoice coder = new EngineChoice("fixture", new AIModel("coder"), AIEffort.HIGH);
    when(harness.supportedChoices()).thenReturn(List.of(planner, coder));
    final TicketAttachmentUpload file = new TicketAttachmentUpload("units.txt", "text/plain",
        () -> new ByteArrayInputStream("West\nEast".getBytes(StandardCharsets.UTF_8)));
    room.send(room.read().revision(), Kind.CHAT, "Check West then East.", List.of(file),
        Optional.empty());
    pending.poll(5, TimeUnit.SECONDS).complete(ANSWER, thread);
    room.archive(finished().revision());
    room.change(room.read().revision(), "Units", false);
    final Pending chat = discussion(mvc, "One Sequential subtasks ticket. Wait for " + base);
    assertThat(chat.request().thread()).contains(new HarnessThread(thread, false));
    final String reference = "${attachment:" + file.id() + "}";
    final ObjectNode input = sequentialDraft(
        "Check " + reference + "\n## Ordered subtasks\nWest\nEast");
    final ObjectNode draft = (ObjectNode) input.at("/tickets/0");
    draft.putArray("categories").add("Storage");
    draft.putArray("attachmentIds").add(file.id().toString());
    draft.putArray("dependsOnTicketIds").add(base.value());
    draft.putArray("proposedTestableGoals").add("Report for " + reference);
    draft.withObject("/designEngine").put("model", "planner").put("effort", "LOW");
    draft.withObject("/implementationEngine").put("model", "coder").put("effort", "HIGH");
    chat.complete(input.put("answer", "Review the sequence.").toString(), thread);
    final InvestigationStore reopened =
        new InvestigationStore(bases.sourceCheckoutDirectory(board));
    final Conversation saved = reopened.read(finished().header().id());
    final Conversation.Turn turn = saved.latest().orElseThrow();
    assertThat(turn.proposals()).hasSize(1);
    assertThat(turn.promotions()).isEmpty();
    mvc.perform(get(path + "/snapshot")).andExpect(status().isOk())
        .andExpect(jsonPath("$.history[1].proposals[0].work.type").value("SEQUENTIAL"));
    final TicketGitRepoStorage store = boards.forBoard(board);
    assertThat(store.tickets().listActive()).hasSize(1);
    if (manual) {
      editSequence(mvc, saved, turn, file.id(), base, reference);
    } else {
      final Selection selection = PromotionPlan.suggested(turn, 1, false, false, true, List.of());
      promote(mvc, new JsonMapper().writeValueAsString(Map.of("revision", saved.revision(),
          "turn", turn.message().id(), "selected", List.of(selection))))
          .andExpect(status().isNoContent());
    }
    final TicketId id = room.read().suggestions(turn.message().id()).promotions().getFirst()
        .ticketId();
    verifySequence(store, id, manual, base, planner, coder);
    mvc.perform(get("/r/" + board.id() + "/tickets/" + id).session(session))
        .andExpect(status().isOk())
        .andExpect(content().string(containsString(store.subtasks().names(id))));
  }

  private static void verifySequence(TicketGitRepoStorage store, TicketId id, boolean manual,
      TicketId base, EngineChoice planner, EngineChoice coder) {
    assertThat(store.tickets().listActive()).hasSize(2);
    final TicketDbo ticket = store.tickets().find(id).orElseThrow();
    assertThat(ticket.type()).isEqualTo(TicketType.SEQUENTIAL);
    assertThat(ticket.title()).isEqualTo(manual ? "Reviewed" : "Draft");
    assertThat(ticket.priority()).isEqualTo(manual ? TicketPriority.HIGH : TicketPriority.MEDIUM);
    assertThat(ticket.ready()).isFalse();
    assertThat(ticket.suggestedDesignEngine()).isEqualTo(planner);
    assertThat(ticket.suggestedImplementationEngine()).isEqualTo(coder);
    assertThat(store.dependencies().list(id)).containsExactly(base);
    assertThat(store.categories().list(id)).extracting(item -> item.categoryId())
        .containsExactly("Storage");
    assertThat(store.attachments().list(id)).extracting(item -> item.originalFilename())
        .containsExactly("units.txt");
    final String copied = "${attachment:" + store.attachments().list(id).getFirst().id() + "}";
    assertThat(ticket.text()).isEqualTo((manual ? "Audit " : "Check ") + copied);
    assertThat(store.children(id).goals()).extracting(goal -> goal.text())
        .containsExactly((manual ? "Audit report for " : "Report for ") + copied);
    assertThat(store.subtasks().names(id)).isEqualTo(manual ? "East\nNorth\nWest" : "West\nEast");
    final SubtaskProgressDbo progress = store.subtasks().progress(id);
    assertThat(progress.item()).isOne();
    assertThat(progress.total()).isEqualTo(manual ? 3 : 2);
    assertThat(progress.current()).isEqualTo(manual ? "East" : "West");
  }

  private void editSequence(MockMvc mvc, Conversation saved, Conversation.Turn turn, UUID file,
      TicketId base, String reference) throws Exception {
    final String tickets = "/r/" + board.id() + "/tickets";
    final MultiValueMap<String, String> params = new LinkedMultiValueMap<>();
    params.set("investigation", saved.header().id().toString());
    params.set("turn", turn.message().id().toString());
    params.set("revision", saved.revision());
    params.set("proposal", "1");
    final String page = body(mvc.perform(get(tickets + "/new").session(session).params(params))
        .andExpect(status().isOk()).andReturn());
    assertThat(page).contains("value=\"SEQUENTIAL\" selected", "Check " + reference,
        "name=\"subtasks\"", "West\nEast", "Keep prerequisite " + base, "units.txt",
        "Storage", "planner", "coder", "Report for " + reference)
        .doesNotContain("## Ordered subtasks");
    params.set("ticketToken", token);
    params.set("ticketType", "SEQUENTIAL");
    params.set("title", "Reviewed");
    params.set("description", "Audit " + reference);
    params.set("subtasks", "East\nNorth\nWest");
    params.set("priority", "HIGH");
    params.set("goals", "Audit report for " + reference);
    params.set("retainedAttachments", file.toString());
    params.set("categoryIds", "Storage");
    params.set("dependsOn", base.value());
    params.set("designEngine.harness", "fixture");
    params.set("designEngine.model", "planner");
    params.set("designEngine.effort", "LOW");
    params.set("implementationEngine.harness", "fixture");
    params.set("implementationEngine.model", "coder");
    params.set("implementationEngine.effort", "HIGH");
    mvc.perform(post(tickets).session(session).params(params))
        .andExpect(status().is3xxRedirection());
  }

  @Test
  void fullEditorCreatesReviewedPrerequisitesAndRedirectsToTheEditedTicket(@Autowired MockMvc mvc,
      @Autowired BoardTicketManager boards) throws Exception {
    final TicketId base = prerequisite(boards);
    final TicketId changed = prerequisite(boards);
    final TicketAttachmentUpload file = new TicketAttachmentUpload("note.txt", "text/plain",
        () -> new ByteArrayInputStream(new byte[0]));
    automaticReplies(proposals(file.id(), false));
    room.send(room.read().revision(), Kind.CHAT, "Question", List.of(file), Optional.empty());
    room.send(finished().revision(), Kind.BREAKDOWN, "split", List.of(), Optional.empty());
    final Conversation drafts = finished();
    final UUID turn = drafts.latest().orElseThrow().message().id();
    final String tickets = "/r/" + board.id() + "/tickets";
    final MultiValueMap<String, String> params = new LinkedMultiValueMap<>();
    params.set("investigation", drafts.header().id().toString());
    params.set("turn", turn.toString());
    params.set("revision", drafts.revision());
    params.set("proposal", "2");
    params.set("reviewed", "true");
    params.set("prerequisites", "1");
    params.set("existing", base.value());
    params.set("reviewOptions", """
        [{"number":1,"ready":false,"skipDesign":true,"aiTests":true,"dependsOn":[],
          "dependsOnTicketIds":["%s"]}]
        """.formatted(changed));
    mvc.perform(get(tickets + "/new").session(session).params(params)).andExpect(status().isOk())
        .andExpect(content().string(containsString("Keep prerequisite " + base)))
        .andExpect(content().string(containsString("Will register first")))
        .andExpect(content().string(containsString("data-proposal=\"1\"")))
        .andExpect(content().string(containsString("name=\"prerequisites\" value=\"1\" checked")));
    params.set("ticketToken", token);
    params.remove("existing");
    params.set("dependsOn", changed.value());
    params.set("title", "Second");
    params.set("description", "Implement");
    params.set("priority", "HIGH");
    params.set("ready", "true");
    params.set("designEngine.harness", "fixture");
    params.set("implementationEngine.harness", "fixture");
    final MvcResult saved = mvc.perform(post(tickets).session(session).params(params))
        .andExpect(status().is3xxRedirection()).andReturn();
    final TicketGitRepoStorage store = boards.forBoard(board);
    final TicketId first = room.read().suggestions(turn).promotions().stream()
        .filter(item -> item.number() == 1).findFirst().orElseThrow().ticketId();
    final TicketId second = room.read().suggestions(turn).promotions().stream()
        .filter(item -> item.number() == 2).findFirst().orElseThrow().ticketId();
    assertThat(saved.getResponse().getRedirectedUrl()).isEqualTo(tickets + "/" + second);
    assertThat(store.metadata(first).ready()).isFalse();
    assertThat(store.metadata(first).skipDesign()).isTrue();
    assertThat(store.metadata(first).aiTests()).isTrue();
    assertThat(store.attachments().list(first)).hasSize(1);
    assertThat(store.metadata(second).ready()).isTrue();
    assertThat(store.metadata(second).priority()).isEqualTo(TicketPriority.HIGH);
    assertThat(store.description(second)).isEqualTo("Implement");
    assertThat(store.dependencies().list(first)).containsExactly(changed);
    assertThat(store.dependencies().list(second)).containsExactlyInAnyOrder(first, changed);
    mvc.perform(post(tickets).session(session).params(params))
        .andExpect(redirectedUrl(tickets + "/" + second));
    assertThat(store.history().allIds()).hasSize(4);
  }

  @Test
  void editorPreviewsTheChainAndReusesARegistrationMadeInAnotherTab(@Autowired MockMvc mvc,
      @Autowired BoardTicketManager boards) throws Exception {
    final TicketAttachmentUpload file = new TicketAttachmentUpload("note.txt", "text/plain",
        () -> new ByteArrayInputStream(new byte[0]));
    automaticReplies(proposals(file.id(), 3));
    room.send(room.read().revision(), Kind.CHAT, "Question", List.of(file), Optional.empty());
    room.send(finished().revision(), Kind.BREAKDOWN, "split", List.of(), Optional.empty());
    final Conversation drafts = finished();
    final UUID turn = drafts.latest().orElseThrow().message().id();
    final String tickets = "/r/" + board.id() + "/tickets";
    final MultiValueMap<String, String> params = new LinkedMultiValueMap<>();
    params.set("investigation", drafts.header().id().toString());
    params.set("turn", turn.toString());
    params.set("revision", drafts.revision());
    params.set("proposal", "3");
    params.set("reviewOptions", """
        [{"number":1,"ready":true,"skipDesign":false,"aiTests":true,"dependsOn":[]},
         {"number":2,"ready":false,"skipDesign":true,"aiTests":true,"dependsOn":[1]}]
        """);
    final MvcResult page = mvc.perform(get(tickets + "/new").session(session).params(params))
        .andExpect(status().isOk()).andReturn();
    assertThat(page.getModelAndView().getModel().get("requiredTickets")).isEqualTo(List.of(1, 2));
    params.set("reviewOptions", page.getModelAndView().getModel().get("reviewOptions").toString());
    final TicketId first = room.promote(drafts.revision(), turn, List.of(new Selection(1,
        "First", "Build", List.of(), List.of(), Set.of(), List.of(), false, false, true)), "user")
        .getFirst();
    params.set("reviewed", "true");
    params.set("prerequisites", "2");
    params.set("ticketToken", token);
    params.set("title", "Third");
    params.set("description", "Edited");
    params.set("priority", "MEDIUM");
    params.set("designEngine.harness", "fixture");
    params.set("implementationEngine.harness", "fixture");
    mvc.perform(post(tickets).session(session).params(params))
        .andExpect(status().is3xxRedirection());
    final TicketGitRepoStorage store = boards.forBoard(board);
    final TicketId third = room.read().suggestions(turn).promotions().stream()
        .filter(item -> item.number() == 3).findFirst().orElseThrow().ticketId();
    final TicketId second = store.dependencies().list(third).getFirst();
    assertThat(store.history().allIds()).hasSize(3);
    assertThat(store.dependencies().list(second)).containsExactly(first);
    assertThat(store.metadata(first).ready()).isFalse();
    assertThat(store.metadata(first).title()).isEqualTo("First");
    assertThat(store.metadata(second).ready()).isFalse();
    assertThat(store.metadata(second).skipDesign()).isTrue();
    assertThat(store.description(third)).isEqualTo("Edited");
  }

  @Test
  void registersOneSuggestionAtATimeWithIndependentOptions(@Autowired MockMvc mvc,
      @Autowired BoardTicketManager boards) throws Exception {
    final TicketAttachmentUpload file = new TicketAttachmentUpload("note.txt", "text/plain",
        () -> new ByteArrayInputStream("note".getBytes(StandardCharsets.UTF_8)));
    automaticReplies(proposals(file.id(), false));
    room.send(room.read().revision(), Kind.CHAT, "Question", List.of(file), Optional.empty());
    room.send(finished().revision(), Kind.BREAKDOWN, "split", List.of(), Optional.empty());
    final Conversation drafts = finished();
    final UUID turn = drafts.latest().orElseThrow().message().id();
    final String request = """
        {"revision":"%s","turn":"%s","selected":[{"number":%d,"title":"Ticket %d",
         "text":"Edited","goals":[],"categories":[],"attachmentIds":[],
         "ready":%s,"skipDesign":%s,"aiTests":true,"dependsOn":%s,"dependsOnTicketIds":[]}]}
        """;
    final String first = request.formatted(drafts.revision(), turn, 1, 1, false, true, "[]");
    final String second = request.formatted(drafts.revision(), turn, 2, 2, true, false, "[1]");
    final TicketGitRepoStorage tickets = boards.forBoard(board);
    promote(mvc, second.replace("[1]", "[2]")).andExpect(status().isBadRequest());
    promote(mvc, first.replace(",\"dependsOnTicketIds\":[]", ""))
        .andExpect(status().isBadRequest());
    promote(mvc, first.replace("\"dependsOnTicketIds\":[]",
        "\"dependsOnTicketIds\":[\"CA-260101-ABC234\"]")).andExpect(status().isBadRequest())
        .andExpect(content().string(containsString("Missing prerequisite")));
    promote(mvc, first.replace(",\"dependsOn\":[]", "")).andExpect(status().isBadRequest());
    promote(mvc, second.replace("[1]", "[1.5]")).andExpect(status().isBadRequest());
    assertThat(tickets.tickets().listActive()).isEmpty();
    promote(mvc, first).andExpect(status().isNoContent());
    promote(mvc, first).andExpect(status().isNoContent());
    assertThat(tickets.tickets().listActive()).hasSize(1);
    final TicketId id = room.read().latest().orElseThrow().promotions().getFirst().ticketId();
    final TicketDbo created = tickets.tickets().find(id).orElseThrow();
    assertThat(created.ready()).isFalse();
    assertThat(created.skipDesign()).isTrue();
    promote(mvc, second).andExpect(status().isConflict());
    promote(mvc, request.formatted(room.read().revision(), turn, 2, 2, true, false, "[1]"))
        .andExpect(status().isNoContent());
    assertThat(tickets.tickets().listActive()).hasSize(2);
    final TicketId next = tickets.tickets().listActive().stream()
        .filter(ticket -> !ticket.id().equals(id)).findFirst().orElseThrow().id();
    final TicketDbo dependent = tickets.tickets().find(next).orElseThrow();
    assertThat(dependent.ready()).isTrue();
    assertThat(dependent.skipDesign()).isFalse();
    assertThat(tickets.description(next)).isEqualTo("Edited");
    assertThat(tickets.dependencies().list(next)).containsExactly(id);
  }

  private ResultActions promote(MockMvc mvc, String body) throws Exception {
    return mvc.perform(post(path + "/promote").session(session).header("X-Canai-Token", token)
        .contentType(MediaType.APPLICATION_JSON).content(body));
  }

  @Test
  void rejectingOneDraftRemovesItFromReviewAndBlocksStaleRegistration(@Autowired MockMvc mvc,
      @Autowired BoardTicketManager tickets, @Autowired InvestigationManager manager)
      throws Exception {
    final Pending run = planning();
    final String drafts = proposals(UUID.randomUUID(), 2)
        .replaceAll("\"attachmentIds\":\\[\"[^\"]+\"\\]", "\"attachmentIds\":[]");
    final ObjectNode reply = (ObjectNode) new JsonMapper().readTree(drafts);
    run.complete(reply.put("answer", "Review these two drafts.").toString(), thread);
    final Conversation chat = finished();
    final Conversation.Turn turn = chat.latest().orElseThrow();
    final UUID id = turn.message().id();
    final String home = "/r/" + board.id() + "/";
    assertThat(body(mvc.perform(get(home)).andReturn())).contains("data-suggestions=\"2\"");
    mvc.perform(local("reject-suggestion", chat.revision()).param("turn", id.toString())
        .param("number", "1")).andExpect(status().isNoContent());
    mvc.perform(local("reject-suggestion", chat.revision()).param("turn", id.toString())
        .param("number", "2")).andExpect(status().isConflict());
    mvc.perform(get(path + "/snapshot")).andExpect(jsonPath("$.history[0].rejected[0]").value(1));
    final Conversation current = room.read();
    assertThat(manager.list(board).getFirst().pendingSuggestions()).isOne();
    assertThat(manager.list(board).getFirst().revision()).isEqualTo(current.revision());
    final MultiValueMap<String, String> params = new LinkedMultiValueMap<>();
    params.set("investigation", chat.header().id().toString());
    params.set("turn", id.toString());
    params.set("revision", chat.revision());
    params.set("proposal", "1");
    mvc.perform(get(home + "tickets/new").params(params)).andExpect(status().isConflict());
    params.set("proposal", "2");
    params.set("reviewed", "true");
    params.set("prerequisites", "1");
    mvc.perform(get(home + "tickets/new").params(params)).andExpect(status().isConflict());
    params.remove("prerequisites");
    assertThat(body(mvc.perform(get(home + "tickets/new").params(params))
        .andExpect(status().isOk()).andReturn())).doesNotContain("name=\"prerequisites\"");
    final Selection dependent = PromotionPlan.suggested(turn, 2, false, false, true, List.of(1));
    assertThatThrownBy(() -> room.promote(current.revision(), id, List.of(dependent), "Reviewer"))
        .isInstanceOf(InvestigationConflict.class);
    assertThat(tickets.forBoard(board).tickets().listActive()).isEmpty();
    room.promote(current.revision(), id,
        List.of(dependent.toBuilder().dependsOn(List.of()).build()), "Reviewer");
    assertThat(tickets.forBoard(board).tickets().listActive()).hasSize(1);
    assertThat(manager.list(board).getFirst().pendingSuggestions()).isZero();
    mvc.perform(local("reject-suggestion", room.read().revision()).param("turn", id.toString())
        .param("number", "2")).andExpect(status().isConflict());
    mvc.perform(local("undo-rejection", current.revision()).param("turn", id.toString())
        .param("number", "1")).andExpect(status().isConflict());
    mvc.perform(local("undo-rejection", room.read().revision()).param("turn", id.toString())
        .param("number", "1")).andExpect(status().isNoContent());
    mvc.perform(get(path + "/snapshot")).andExpect(jsonPath("$.history[0].rejected").isEmpty());
    assertThat(manager.list(board).getFirst().pendingSuggestions()).isOne();
    final Selection restored = PromotionPlan.suggested(turn, 1, false, false, true, List.of());
    room.promote(room.read().revision(), id, List.of(restored), "Reviewer");
    assertThat(tickets.forBoard(board).tickets().listActive()).hasSize(2);
    assertThat(manager.list(board).getFirst().pendingSuggestions()).isZero();
  }

  @Test
  void boardInterviewChoiceAppliesAcrossChatModelsAndBothModes(@Autowired MockMvc mvc,
      @Autowired BoardSettingsManager settings, @Autowired InvestigationManager manager)
      throws Exception {
    final EngineChoice override = new EngineChoice("fixture", new AIModel("review"), AIEffort.MAX);
    settings.saveBoardSettings(board, settings.boardOverrides(board).toBuilder()
        .suggestedInvestigationInterviewEngine(Optional.of(override)).build());
    for (final String mode : List.of("SINGLE", "BREAKDOWN")) {
      final UUID key = manager.create(board, mode).id();
      room = manager.room(board, key);
      path = "/r/" + board.id() + "/investigations/" + key;
      final EngineChoice chat = new EngineChoice("fixture", new AIModel("chat-" + mode),
          AIEffort.LOW);
      final UUID sessionId = UUID.randomUUID();
      assertThat(body(mvc.perform(get(path)).andReturn())).contains("investigation-engine")
          .doesNotContain("investigationInterviewEngine", "Investigation interview");
      room.send(room.read().revision(), Kind.CHAT, "Export", List.of(), Optional.of(chat));
      final Pending initial = pending.poll(5, TimeUnit.SECONDS);
      assertThat(initial.request().choice()).isEqualTo(chat);
      initial.complete(ANSWER, sessionId);
      mvc.perform(local("messages", finished().revision()).param("interview", mode)
          .param("investigationInterviewEngine.model", "unexpected"))
          .andExpect(status().isAccepted());
      final Pending check = pending.poll(5, TimeUnit.SECONDS);
      assertThat(check.request().choice()).isEqualTo(override);
      assertThat(check.request().thread()).contains(new HarnessThread(sessionId, false));
      check.complete("""
          {"answer":"Export.","questions":["Which columns?"]}
          """, sessionId);
      assertThat(finished().interview()).isPresent();
    }
  }

  @Test
  void appInterviewOnAnotherHarnessReceivesHistoryAndReturnsToOriginalChat(
      @Autowired MockMvc mvc, @Autowired BoardSettingsManager settings) throws Exception {
    final BoardSettingsDbo original = settings.loadAppDefaults();
    final EngineChoice reviewer = new EngineChoice("reviewer", new AIModel("deep"), AIEffort.HIGH);
    final Harness other = mock(Harness.class);
    when(harnesses.find("reviewer")).thenReturn(Optional.of(other));
    when(other.id()).thenReturn("reviewer");
    when(other.enabled()).thenReturn(true);
    when(other.runTimeout()).thenReturn(Duration.ofMinutes(1));
    when(other.start(any())).thenAnswer(call -> {
      final Pending run = new Pending(call.getArgument(0), new CompletableFuture<>());
      pending.add(run);
      return run;
    });
    settings.saveAppSettings(original.toBuilder()
        .suggestedInvestigationInterviewEngine(Optional.of(reviewer)).build());
    try {
      question(mvc, "Export a table");
      final EngineChoice chat = room.read().lastAnswer().orElseThrow().engine().orElseThrow();
      mvc.perform(local("messages", room.read().revision()).param("interview", "BREAKDOWN")
          .param("text", "Use CSV")).andExpect(status().isAccepted());
      final Pending check = pending.poll(5, TimeUnit.SECONDS);
      assertThat(check.request().choice()).isEqualTo(reviewer);
      assertThat(check.request().thread()).isEmpty();
      assertThat(check.request().prompt()).contains("Export a table", "**Read**", "Use CSV");
      final UUID separate = UUID.randomUUID();
      check.complete("""
          {"answer":"CSV.","questions":["Which columns?"]}
          """, separate);
      mvc.perform(local("messages", finished().revision()).param("interview", "REPLY")
          .param("answer", "Visible only")).andExpect(status().isAccepted());
      final Pending reply = pending.poll(5, TimeUnit.SECONDS);
      assertThat(reply.request().choice()).isEqualTo(reviewer);
      assertThat(reply.request().thread()).contains(new HarnessThread(separate, false));
      assertThat(reply.request().prompt()).contains("Which columns?", "Visible only");
      reply.complete("""
          {"answer":"Visible columns.","questions":[]}
          """, separate);
      final Pending draft = pending.poll(5, TimeUnit.SECONDS);
      assertThat(draft.request().thread()).contains(new HarnessThread(thread, true));
      assertThat(draft.request().choice()).isEqualTo(chat);
      assertThat(draft.request().prompt()).contains("Visible only", "prerequisites first");
      submitDrafts(draft, EXPORT);
      finished();
      assertThat(question(mvc, "Explain the format")).contains("Visible only");
      assertThat(room.read().lastAnswer().orElseThrow().engine()).contains(chat);
      verify(other, times(2)).start(any());
    } finally {
      settings.saveAppSettings(original);
    }
  }

  @Test
  void sequentialInterviewKeepsOutputThroughFollowUpAndRetry(@Autowired MockMvc mvc,
      @Autowired BoardBaseService bases, @Autowired BoardTicketManager boards) throws Exception {
    final Conversation chat = completedChat("Check the units.");
    assertThat(body(mvc.perform(get(path)).andExpect(status().isOk()).andReturn()))
        .contains("name=\"interview\" value=\"SEQUENTIAL\"");
    final Pending check = interview(mvc, "SEQUENTIAL", "Record results.");
    assertThat(check.request().prompt()).contains("One sequential ticket", "Record results.");
    check.complete("""
        {"answer":"Check each unit.","questions":["Which units, in what order?"]}
        """, thread);
    finished();
    final InvestigationStore reopened =
        new InvestigationStore(bases.sourceCheckoutDirectory(board));
    assertThat(reopened.read(chat.header().id()).interview().orElseThrow().mode())
        .isEqualTo(Kind.SEQUENTIAL);
    mvc.perform(get(path + "/snapshot"))
        .andExpect(jsonPath("$.interview.mode").value("SEQUENTIAL"));
    final Pending reply = interview(mvc, "REPLY", "West then East then West");
    assertThat(reply.request().prompt()).contains("One sequential ticket", "West then East");
    reply.complete("""
        {"answer":"Confirmed.","questions":[]}
        """, thread);
    final Pending draft = pending.poll(5, TimeUnit.SECONDS);
    assertThat(draft.request().thread()).contains(new HarnessThread(thread, true));
    assertThat(draft.request().prompt()).contains("Create exactly one ticket", "Record results.",
        "West then East then West", "## Ordered subtasks", "ticket-drafts-sequential-v1");
    final String text = "Check units\n## Ordered subtasks\nWest\nEast\nWest";
    final ObjectNode wrong = sequentialDraft(text);
    wrong.withObject("/tickets/0/work").put("type", "IMPLEMENTATION");
    submitDrafts(draft, wrong.toString());
    final Conversation failed = finished();
    assertThat(failed.latest().orElseThrow().attempt().status()).isEqualTo(Status.FAILED);
    assertThat(failed.latest().orElseThrow().proposals()).isEmpty();
    room.retry(failed.revision());
    submitDrafts(pending.poll(5, TimeUnit.SECONDS), sequentialDraft(text).toString());
    final Conversation.Turn saved = finished().latest().orElseThrow();
    assertThat(saved.message().kind()).isEqualTo(Kind.SEQUENTIAL);
    assertThat(saved.proposals()).singleElement().satisfies(proposal -> {
      assertThat(proposal.work().type()).isEqualTo(TicketType.SEQUENTIAL);
      assertThat(SubtaskList.parse(proposal.text()).ordered())
          .containsExactly("West", "East", "West");
    });
    assertThat(boards.forBoard(board).tickets().listActive()).isEmpty();
  }

  @Test
  void skippedSequentialInterviewPlansAndRegistersOneParentAfterApproval(@Autowired MockMvc mvc,
      @Autowired BoardTicketManager boards) throws Exception {
    final Conversation chat = completedChat("Check West then East.");
    mvc.perform(local("messages", chat.revision()).param("kind", "SEQUENTIAL")
        .param("automatic", "on").param("maximum", "20")
        .param("designEngine.harness", "fixture").param("implementationEngine.harness", "fixture"))
        .andExpect(status().isAccepted());
    final Pending plan = pending.poll(5, TimeUnit.SECONDS);
    assertThat(plan.request().prompt())
        .contains("backlog-plan-sequential-v1", "Maximum tickets: 1");
    plan.complete(planReply("""
        {"objective":"Check units","consequences":"One ticket","maximum":1,
         "create":["SEQUENTIAL"],"targets":[],"priorities":[],"categories":[],
         "dependencies":[],"assignments":[]}
        """, "Check West then East.", 1), UUID.randomUUID());
    final UUID turn = finished().latest().orElseThrow().message().id();
    final TicketGitRepoStorage store = boards.forBoard(board);
    assertThat(store.tickets().listActive()).isEmpty();
    control(mvc, turn, "APPROVE");
    final Pending batch = pending.poll(5, TimeUnit.SECONDS);
    assertThat(batch.request().prompt()).contains("creation-batch-sequential-v1",
        "## Ordered subtasks");
    batch.complete("""
        {"batch":{"tickets":[{"number":1,"title":"Check units",
         "text":"Check each unit\\n## Ordered subtasks\\nWest\\nEast",
         "work":{"type":"SEQUENTIAL","scope":"","resource":""},
         "goals":["Units checked"],"categories":[],"attachmentIds":[],
         "dependsOn":[],"dependsOnTicketIds":[],"templateValues":{}}],
         "remaining":"","complete":true}}
        """, UUID.randomUUID());
    awaitStatus(turn, "COMPLETE");
    assertThat(store.tickets().listActive()).singleElement().satisfies(ticket -> {
      assertThat(ticket.type()).isEqualTo(TicketType.SEQUENTIAL);
      assertThat(store.subtasks().names(ticket.id())).isEqualTo("West\nEast");
    });
  }

  @Test
  void clearRequestAutomaticallyForksOnceWithoutWaitingForAnAnswer(@Autowired MockMvc mvc,
      @Autowired BoardTicketManager tickets) throws Exception {
    final TicketAttachmentUpload file = new TicketAttachmentUpload("report.csv", "text/csv",
        () -> new ByteArrayInputStream("Name".getBytes(StandardCharsets.UTF_8)));
    room.send(room.read().revision(), Kind.CHAT, "Export visible rows as CSV", List.of(file),
        Optional.empty());
    pending.poll(5, TimeUnit.SECONDS).complete(ANSWER, thread);
    finished();
    when(harness.supportsBoardMcp()).thenReturn(false);
    final Pending check = interview(mvc, "SINGLE", "");
    assertThat(check.request().prompt()).contains("One ticket", "report.csv", "currentCommit",
        "If the requested work is clear, return \"questions\": []",
        "Ask only when an unresolved user decision materially changes");
    check.complete("""
        {"answer":"Export visible rows as CSV.","questions":[]}
        """, thread);
    final Pending draft = pending.poll(5, TimeUnit.SECONDS);
    assertThat(draft.request().thread()).contains(new HarnessThread(thread, true));
    assertThat(draft.request().prompt()).contains("Create exactly one ticket", "report.csv",
        "Export visible rows as CSV.");
    assertThat(draft.request().mcp()).isEmpty();
    submitDrafts(draft, proposals(file.id(), true));
    final Conversation result = finished();
    when(harness.supportsBoardMcp()).thenReturn(true);
    assertThat(result.turns()).hasSize(3);
    assertThat(result.interview()).isEmpty();
    assertThat(result.turns().getLast().proposals()).hasSize(1);
    final String home = "/r/" + board.id() + "/";
    assertThat(body(mvc.perform(get(home)).andReturn())).contains("data-suggestions=\"1\"");
    mvc.perform(local("reject-suggestion", result.revision()).param("number", "1")
        .param("turn", result.turns().getLast().message().id().toString()))
        .andExpect(status().isNoContent());
    assertThat(body(mvc.perform(get(home)).andReturn())).contains("data-suggestions=\"0\"");
    assertThat(tickets.forBoard(board).tickets().listActive()).isEmpty();
    assertThat(question(mvc, "Back to the code")).contains("End the interview",
        "## Final reply (investigation-chat-v8)").doesNotContain("investigation-interview-v1");
  }

  @Test
  void interviewSurvivesReopenAndDraftsAfterFollowUp(@Autowired MockMvc mvc,
      @Autowired BoardMemoryManager memories, @Autowired BoardBaseService bases,
      @Autowired BoardTicketManager tickets) throws Exception {
    final MemoryService catalog = memories.forBoard(board);
    catalog.createCategory("Reports");
    catalog.createCategory("Storage");
    catalog.createCategory("UI");
    catalog.saveCategoryInstructions("Reports", "Use report conventions.", "");
    final UUID file = UUID.randomUUID();
    final String reference = "${attachment:" + file + "}";
    mvc.perform(multipart(path + "/messages")
        .file(new MockMultipartFile("attachments", "sample.csv", "text/csv", new byte[3]))
        .session(session).param("ticketToken", token)
        .param("revision", room.read().revision()).param("text", "Export CSV " + reference)
        .param("attachmentIds", file.toString()).param("categories", "Reports"))
        .andExpect(status().isAccepted());
    pending.poll(5, TimeUnit.SECONDS).complete(ANSWER, thread);
    final Conversation initial = finished();
    final String instructions = "Keep the columns in " + reference;
    final Pending check = interview(mvc, "BREAKDOWN", instructions);
    mvc.perform(steer(room.read().revision(), UUID.randomUUID(), "skip"))
        .andExpect(status().isConflict());
    assertThat(check.request().prompt()).contains("A breakdown", instructions, "sample.csv",
        "trade-offs between meaningful alternatives", "Justify recommendations with evidence",
        "one typed object per question", "read-only",
        "decisions already made", "available in the repository", "Live investigation progress");
    check.complete("""
        {"answer":"CSV is confirmed. The existing print action respects filters.",
         "questions":["**Which rows?** All rows give a full archive. I recommend filtered rows \
        to match printing.",{"question":"Should the filename include a date?","type":"BOOLEAN"}]}
        """, thread);
    final Conversation asked = finished();
    assertThat(asked.interview().orElseThrow().ready()).isFalse();
    room.change(asked.revision(), "Export", true);
    final String home = "/r/" + board.id() + "/";
    assertThat(body(mvc.perform(get(home + "investigations/archive")).andReturn()))
        .containsSubsequence("Export</strong>", "Interview in progress");
    room.change(room.read().revision(), "Export", false);
    final InvestigationStore reopened =
        new InvestigationStore(bases.sourceCheckoutDirectory(board));
    assertThat(reopened.read(initial.header().id()).turns()).isEqualTo(asked.turns());
    mvc.perform(get(path + "/snapshot")).andExpect(jsonPath("$.interview.mode").value("BREAKDOWN"))
        .andExpect(jsonPath("$.interview.instructions").value(instructions))
        .andExpect(jsonPath("$.canSuggest").value(false))
        .andExpect(jsonPath("$.interview.questionsHtml[0]").value(containsString("<strong>Which")))
        .andExpect(jsonPath("$.interview.fields[1].type").value("BOOLEAN"))
        .andExpect(jsonPath("$.interview.questionsHtml[1]").value(containsString("filename")))
        .andExpect(jsonPath("$.history[1].html").value(containsString("<strong>Which rows?")))
        .andExpect(jsonPath("$.categories[0]").value("Reports"));
    final String revision = room.read().revision();
    mvc.perform(local("messages", revision).param("text", "Bypass"))
        .andExpect(status().isConflict());
    mvc.perform(local("messages", revision).param("kind", "SINGLE"))
        .andExpect(status().isConflict());
    mvc.perform(local("messages", revision).param("interview", "BREAKDOWN"))
        .andExpect(status().isConflict());
    mvc.perform(local("draft", revision)).andExpect(status().isConflict());
    mvc.perform(local("messages", revision).param("interview", "REPLY").param("answer", "All"))
        .andExpect(status().isBadRequest());
    mvc.perform(local("messages", revision).param("interview", "REPLY")
        .param("answer", "All", "  ")).andExpect(status().isBadRequest());
    assertThat(pending).isEmpty();
    mvc.perform(local("messages", revision).param("interview", "REPLY")
        .param("answer", "All", "maybe")).andExpect(status().isBadRequest());
    mvc.perform(local("messages", revision).param("interview", "REPLY")
        .param("answer", "All", "Yes").param("comment", "Unmatched"))
        .andExpect(status().isBadRequest());
    mvc.perform(local("messages", revision).param("interview", "REPLY")
        .param("answer", "All rows. Explain filtering.", "No answer")
        .param("comment", "Include totals, too.", "Check naming conventions."))
        .andExpect(status().isAccepted());
    final Pending clarify = pending.poll(5, TimeUnit.SECONDS);
    assertThat(clarify.request().access()).isEqualTo(HarnessRequest.Access.READ_ONLY);
    assertThat(clarify.request().thread()).contains(new HarnessThread(thread, false));
    assertThat(clarify.request().prompt()).contains(instructions, "1. All rows.", "2. No answer",
        "sample.csv").containsSubsequence("1. All rows.", "Comment: Include totals, too.",
            "2. No answer", "Comment: Check naming conventions.");
    clarify.complete("""
        {"answer":"Filtering exports only visible rows. The filename remains open.",
         "questions":["Include hidden columns?"]}
        """, thread);
    assertThat(finished().interview().orElseThrow().questions())
        .extracting(q -> q.question()).containsExactly("Include hidden columns?");
    assertThat(body(mvc.perform(get(home)).andReturn())).contains("Interview in progress");
    mvc.perform(local("messages", revision).param("interview", "REPLY")
        .param("answer", "Stale")).andExpect(status().isConflict());
    mvc.perform(local("draft", asked.revision())).andExpect(status().isConflict());
    final Pending correction = interview(mvc, "REPLY", "Correction, filtered rows only.");
    correction.complete("""
        {"answer":"Only filtered rows. Hidden columns remain open.","questions":[]}
        """, thread);
    checkExportDrafts(file, instructions);
    assertThat(body(mvc.perform(get(home)).andReturn())).doesNotContain("ongoing-interview");
    assertThat(tickets.forBoard(board).tickets().listActive()).isEmpty();
  }

  private void checkExportDrafts(UUID file, String instructions) throws Exception {
    final Pending fork = pending.poll(5, TimeUnit.SECONDS);
    assertThat(fork.request().access()).isEqualTo(HarnessRequest.Access.READ_ONLY);
    assertThat(fork.request().thread()).contains(new HarnessThread(thread, true));
    assertThat(fork.request().prompt()).contains(instructions, "sample.csv", "Reports",
        "prerequisites first", "Open questions", "separately for each proposal")
        .containsSubsequence("filename include a date?", "All rows.", "Include totals, too.",
            "2. No answer", "Check naming conventions.",
            "only visible rows", "Include hidden columns?", "Correction, filtered rows only.");
    submitDrafts(fork, exportProposals(file));
    final Conversation drafts = finished();
    assertThat(drafts.interview()).isEmpty();
    assertThat(drafts.categories()).containsExactly("Reports");
    assertThat(drafts.turns().getLast().proposals()).satisfiesExactly(first -> {
      assertThat(first.categories()).containsExactly("Storage");
      assertThat(first.text()).contains("filtered rows", "Open questions", "hidden columns?");
      assertThat(first.attachmentIds()).containsExactly(file);
      assertThat(first.proposedTestableGoals()).containsExactly("Filtered-out rows are absent.");
    }, second -> {
      assertThat(second.categories()).containsExactly("UI");
      assertThat(second.dependsOn()).containsExactly(1);
      assertThat(second.text()).contains("Open questions", "date?");
    });
    assertThatThrownBy(() -> room.draft(drafts.revision()))
        .isInstanceOf(InvestigationConflict.class);
  }

  private static String exportProposals(UUID file) {
    final String engine = "{\"harness\":\"fixture\",\"model\":null,\"effort\":null}";
    return """
        {"tickets":[
          {"title":"Export CSV",
           "text":"Export filtered rows. Open questions: Include hidden columns?",
           "designEngine":%1$s,"implementationEngine":%1$s,"categories":["Storage"],
           "proposedTestableGoals":["Filtered-out rows are absent."],
           "attachmentIds":["%2$s"],"dependsOn":[],"dependsOnTicketIds":[]},
          {"title":"Add export action","text":"Offer CSV download. Open questions: Include a date?",
           "designEngine":%1$s,"implementationEngine":%1$s,"categories":["UI"],
           "proposedTestableGoals":["Export downloads a CSV."],"attachmentIds":[],
           "dependsOn":[1],"dependsOnTicketIds":[]}
        ]}
        """.formatted(engine, file);
  }

  @ParameterizedTest
  @ValueSource(strings = {"SINGLE", "REPLY"})
  void stopEndsTheInterviewAndRestoresChat(String step, @Autowired MockMvc mvc,
      @Autowired BoardTicketManager tickets, @Autowired BoardBaseService bases) throws Exception {
    completedChat("Add export");
    final boolean reply = step.equals("REPLY");
    if (reply) {
      interview(mvc, "BREAKDOWN", "Use CSV").complete("""
          {"answer":"CSV confirmed.","questions":["Which rows?"]}
          """, thread);
      finished();
    }
    final Pending run = interview(mvc, step, "Filtered rows");
    final Conversation running = room.read();
    final String home = "/r/" + board.id() + "/";
    assertThat(body(mvc.perform(get(home)).andReturn())).contains("Interview in progress");
    mvc.perform(local("stop", running.revision())).andExpect(status().isNoContent());
    final Conversation stopped = finished();
    assertThat(run.completion().isCancelled()).isTrue();
    assertThat(stopped.interview()).isEmpty();
    assertThat(stopped.turns()).extracting(Conversation.Turn::text)
        .containsExactlyElementsOf(running.turns().stream().map(Conversation.Turn::text).toList());
    assertThat(stopped.turns().getLast().attempt().status()).isEqualTo(Status.STOPPED);
    mvc.perform(get(path + "/snapshot")).andExpect(jsonPath("$.interview").doesNotExist())
        .andExpect(jsonPath("$.canSuggest").value(true))
        .andExpect(jsonPath("$.history[-1].error").value("Stopped."));
    for (final String action : List.of("retry", "draft", "end-interview")) {
      mvc.perform(local(action, stopped.revision())).andExpect(status().isConflict());
    }
    mvc.perform(local("messages", stopped.revision()).param("interview", "REPLY")
        .param("answer", "All")).andExpect(status().isConflict());
    assertThat(pending).isEmpty();
    assertThat(tickets.forBoard(board).tickets().listActive()).isEmpty();
    assertThat(body(mvc.perform(get(home)).andReturn())).contains("Questions</strong>")
        .doesNotContain("ongoing-interview", "Interview in progress");

    room.archive(stopped.revision());
    assertThat(body(mvc.perform(get(home + "investigations/archive")).andReturn()))
        .contains("Questions</strong>")
        .doesNotContain("ongoing-interview", "Interview in progress");
    final InvestigationStore reopened =
        new InvestigationStore(bases.sourceCheckoutDirectory(board));
    final Conversation saved = reopened.read(stopped.header().id());
    assertThat(saved.turns()).isEqualTo(stopped.turns());
    assertThat(saved.interview()).isEmpty();
    assertThat(reopened.list().getFirst().ongoingInterview()).isFalse();
    room.change(saved.revision(), saved.header().title(), false);
    assertThat(question(mvc, "Explain the filters")).contains("End the interview",
        "## Final reply (investigation-chat-v8)").doesNotContain("investigation-interview-v1");
    interview(mvc, "SINGLE", "Export visible columns").complete("""
        {"answer":"Visible columns.","questions":["Which format?"]}
        """, thread);
    assertThat(finished().interview().orElseThrow().instructions())
        .isEqualTo("Export visible columns");
  }

  @Test
  void draftKeepsCorrectionsAcrossCompactionAndFailedReplies(@Autowired MockMvc mvc,
      @Autowired BoardSettingsManager settings) throws Exception {
    enableEditing(settings);
    final TicketAttachmentUpload file = new TicketAttachmentUpload("report.csv", "text/csv",
        () -> new ByteArrayInputStream(new byte[0]));
    room.send(room.read().revision(), Kind.CHAT, "Export CSV", List.of(file), Optional.empty());
    pending.poll(5, TimeUnit.SECONDS).complete(ANSWER, thread);
    finished();
    interview(mvc, "SINGLE", "Use all rows").complete("""
        {"answer":"All rows.","questions":["Which columns?"]}
        """, thread);
    when(harness.supportsCompaction()).thenReturn(true);
    room.compact(finished().revision());
    pending.poll(5, TimeUnit.SECONDS).complete("", thread);
    finished();
    final Pending interrupted = interview(mvc, "REPLY", "Actually filtered rows");
    interrupted.append("{\"answer\":\"Ignore this preview");
    interrupted.completion().completeExceptionally(new IOException("Disconnected"));
    final Conversation failed = finished();
    assertThat(failed.turns().getLast().attempt().status()).isEqualTo(Status.FAILED);
    assertThatThrownBy(() -> room.draft(failed.revision()))
        .isInstanceOf(InvestigationConflict.class);
    mvc.perform(local("compact", failed.revision())).andExpect(status().isConflict());
    room.retry(failed.revision());
    final Pending resumed = pending.poll(5, TimeUnit.SECONDS);
    assertThat(resumed.request().prompt()).containsSubsequence("Which columns?",
        "1. Actually filtered rows");
    resumed.complete("""
        {"answer":"Filtered rows confirmed.","questions":[]}
        """, thread);
    final Pending draft = pending.poll(5, TimeUnit.SECONDS);
    assertThat(draft.request().prompt()).containsSubsequence("Use all rows", "Which columns?",
        "Actually filtered rows").doesNotContain("Ignore this preview");
    submitDrafts(draft, proposals(file.id(), true));
    final Pending editor = pending.poll(5, TimeUnit.SECONDS);
    assertThat(editor.request().prompt()).contains("Export CSV", "Use all rows", "Which columns?",
        "Actually filtered rows", "Filtered rows confirmed.", "report.csv", "Apply");
    assertThat(editor.request().thread()).isEmpty();
    editor.complete(edited("Filtered export"), UUID.randomUUID());
    agree();
    assertThat(finished().turns().getLast().proposal(1).title()).isEqualTo("Filtered export");
    assertThat(pending).isEmpty();
  }

  private void enableEditing(BoardSettingsManager settings) throws IOException {
    settings.saveBoardSettings(board, settings.boardOverrides(board).toBuilder()
        .editTicketDrafts(true).build());
  }

  private static String edited(String title) {
    return """
        [{"number":1,"title":"%s","text":"Keep CSV headers.","goals":[]}]
        """.formatted(title);
  }

  private void agree() throws Exception {
    pending.poll(5, TimeUnit.SECONDS).complete("""
        {"accepted":true,"objections":"","keep":"Clear title"}
        """, UUID.randomUUID());
  }

  @Test
  void investigatorResolvesThreeDisagreementsWithoutChangingChat(
      @Autowired BoardSettingsManager settings) throws Exception {
    enableEditing(settings);
    final TicketAttachmentUpload attachment = new TicketAttachmentUpload("sample.csv", "text/csv",
        () -> new ByteArrayInputStream(new byte[0]));
    room.send(room.read().revision(), Kind.CHAT, "Export data", List.of(attachment),
        Optional.empty());
    final Pending chat = pending.poll(5, TimeUnit.SECONDS);
    chat.request().responseText().orElseThrow().steering((input, receipt) ->
        receipt.accept(Delivery.ACCEPTED));
    assertThat(room.steer(room.read().revision(), UUID.randomUUID(), "Include headers", List.of()))
        .isEqualTo(Delivery.ACCEPTED);
    final String reference = "${attachment:" + attachment.id() + "}";
    final String proposal = proposals(attachment.id(), true).replace("Apply", "Apply " + reference)
        .replace("\"proposedTestableGoals\":[]",
            "\"proposedTestableGoals\":[\"Export filtered rows with headers\"]");
    chat.complete(draftAnswer(proposal), thread);
    Path history = null;
    for (int round = 1; round <= 3; round++) {
      final Pending editor = pending.poll(5, TimeUnit.SECONDS);
      assertThat(editor.request().thread()).isEmpty();
      assertThat(editor.request().mcp()).isEmpty();
      assertThat(editor.request().prompt()).contains("Export data", "Include headers", "Apply",
          "Split or combine AI goals", "lost requirements", "added scope");
      if (round > 1) {
        assertThat(editor.request().prompt()).contains("Lost filter " + (round - 1));
      }
      history = editor.request().runDirectory().getParent();
      editor.complete(splitExport("CSV " + round, reference), UUID.randomUUID());
      final Pending review = pending.poll(5, TimeUnit.SECONDS);
      assertThat(review.request().thread()).contains(new HarnessThread(thread, true));
      assertThat(review.request().prompt()).contains("CSV " + round, "Export headers",
          "Export filtered rows", "added scope", "lost requirement");
      assertThat(room.read().latest().orElseThrow().proposals()).isEmpty();
      review.complete("""
          {"accepted":false,"objections":"Lost filter %d","keep":"Keep CSV headers"}
          """.formatted(round), UUID.randomUUID());
      assertThat(Files.readString(history.resolve(round + "-edit.json"))).contains("CSV " + round);
    }
    final Pending finalCall = pending.poll(5, TimeUnit.SECONDS);
    assertThat(finalCall.request().thread()).contains(new HarnessThread(thread, true));
    assertThat(finalCall.request().prompt()).contains("Lost filter 1", "Lost filter 2",
        "Lost filter 3", "Keep CSV headers", "retain agreed improvements");
    assertThat(room.read().latest().orElseThrow().proposals()).isEmpty();
    finalCall.complete(splitExport("Filtered CSV", reference), UUID.randomUUID());
    final Conversation chatResult = finished();
    assertThat(chatResult.lastAnswer().orElseThrow().thread()).contains(thread);
    assertThat(chatResult.latest().orElseThrow().proposal(1).title()).isEqualTo("Filtered CSV");
    assertThat(chatResult.latest().orElseThrow().proposal(1).proposedTestableGoals())
        .containsExactly("Export headers", "Export filtered rows");
    assertThat(chatResult.latest().orElseThrow().proposal(1).text()).contains(reference);
    assertThat(chatResult.latest().orElseThrow().proposal(1).attachmentIds())
        .containsExactly(attachment.id());
    assertThat(pending).isEmpty();
    assertThat(history.startsWith(runtime.resolve("runs"))).isTrue();
    assertThat(Files.readString(history.resolve("original.json"))).contains("Apply");
    for (int round = 1; round <= 3; round++) {
      assertThat(Files.readString(history.resolve(round + "-review.json")))
          .contains("false", "Lost filter " + round);
    }
    assertThat(Files.readString(history.resolve("final.json")))
        .contains("Filtered CSV", "Keep CSV headers");
  }

  private static String splitExport(String title, String reference) {
    return edited(title).replace("headers.", "headers. " + reference)
        .replace("[]", "[\"Export headers\",\"Export filtered rows\"]");
  }

  @Test
  void stoppingReviewPreservesOriginalWithAttachmentAndWarning(
      @Autowired BoardSettingsManager settings) throws Exception {
    enableEditing(settings);
    final TicketAttachmentUpload file = new TicketAttachmentUpload("report.csv", "text/csv",
        () -> new ByteArrayInputStream(new byte[0]));
    room.send(room.read().revision(), Kind.CHAT, "Export CSV", List.of(file), Optional.empty());
    final Pending chat = pending.poll(5, TimeUnit.SECONDS);
    final String reference = "${attachment:" + file.id() + "}";
    final String proposal = proposals(file.id(), true).replace("Apply", "Use " + reference);
    final JsonMapper json = new JsonMapper();
    final ObjectNode draftReply = (ObjectNode) json.readTree(sequenceAnswer(EXPORT_LIMIT));
    draftReply.set("tickets", json.readTree(proposal).get("tickets"));
    chat.complete(draftReply.toString(), thread);
    final Pending editor = pending.poll(5, TimeUnit.SECONDS);
    editor.complete(edited("Changed").replace("Keep CSV headers.", reference), UUID.randomUUID());
    final Pending review = pending.poll(5, TimeUnit.SECONDS);
    assertThat(review.request().prompt()).contains(reference);
    room.stop(room.read().revision());
    final Conversation.Turn turn = finished().latest().orElseThrow();
    assertThat(turn.attempt().error()).contains(
        "Automatic AI review did not finish. The original AI draft is unchanged.");
    assertThat(turn.proposal(1).title()).isEqualTo("Draft");
    assertThat(turn.proposal(1).text()).isEqualTo("Use " + reference);
    assertThat(turn.proposal(1).attachmentIds()).containsExactly(file.id());
    assertThat(turn.answerFiles()).singleElement().satisfies(answer -> {
      assertThat(answer.name()).isEqualTo("pattern.bin");
      assertThat(answer.size()).isEqualTo(EXPORT_LIMIT);
    });
    assertThat(review.completion().isCancelled()).isTrue();
  }

  @Test
  void reviewedTemplateAndEditOnlyExtendSharedInstructions(@Autowired MockMvc mvc,
      @Autowired TicketTemplates templates, @Autowired BoardSettingsManager settings)
      throws Exception {
    enableEditing(settings);
    final TicketTemplateDbo fields = TicketTemplateDbo.builder().id(UUID.randomUUID())
        .revision(UUID.randomUUID()).name("Checks").description("Document ${area}.")
        .goals(1).build();
    templates.save(board, new TicketTemplate(fields, List.of("Record results."), List.of()),
        Optional.empty());
    final Conversation prior = completedChat("Check West then East, then revisit West.");
    mvc.perform(multipart(path + "/messages").session(session).param("ticketToken", token)
        .param("revision", prior.revision()).param("kind", "SINGLE")
        .param("text", "One Sequential subtasks ticket")
        .param("designEngine.harness", "fixture").param("implementationEngine.harness", "fixture")
        .param("template", fields.id().toString())).andExpect(status().isAccepted());
    final Pending fork = pending.poll(5, TimeUnit.SECONDS);
    assertThat(fork.request().prompt()).contains("one parent with work.type SEQUENTIAL",
        "Create exactly one ticket", "Document ${area}.");
    final ObjectNode input = sequentialDraft("Check units\n## Ordered subtasks\nWest\nEast\nWest");
    ((ObjectNode) input.at("/tickets/0")).putObject("templateValues").put("area", "changes");
    submitDrafts(fork, input.toString());
    final Pending edit = pending.poll(5, TimeUnit.SECONDS);
    assertThat(edit.request().prompt()).contains("Document changes.", "## Ordered subtasks");
    edit.complete("""
        [{"number":1,"title":"Unit checks","goals":[],
          "text":"Inspect each unit.\\n## Ordered subtasks\\nWest\\nEast\\nWest"}]
        """, UUID.randomUUID());
    agree();
    final Conversation.Turn turn = finished().latest().orElseThrow();
    assertThat(turn.attempt().draftReview()).contains(ExchangeDbo.DraftReview.REVIEWED);
    assertThat(turn.proposal(1).proposedTestableGoals()).containsExactly("Record results.");
    final SubtaskList list = SubtaskList.parse(turn.proposal(1).text());
    assertThat(list.instructions()).contains("Inspect each unit.")
        .containsOnlyOnce("Document changes.");
    assertThat(list.ordered()).containsExactly("West", "East", "West");
  }

  @ParameterizedTest
  @ValueSource(strings = {"West", "East\nWest", "West\nEast\nSouth", ""})
  void rejectedRewriteLeavesSequentialDraftEditable(String changed, @Autowired MockMvc mvc,
      @Autowired BoardSettingsManager settings) throws Exception {
    enableEditing(settings);
    final Pending run = discussion(mvc, "One sequential ticket for West then East.");
    final String draft = sequentialDraft("Check units\n## Ordered subtasks\nWest\nEast").toString();
    run.complete(draftAnswer(draft), thread);
    final Pending edit = pending.poll(5, TimeUnit.SECONDS);
    if (changed.isEmpty()) {
      edit.completion().completeExceptionally(new IOException("Offline"));
    } else {
      edit.complete(edited("Revised").replace("Keep CSV headers.",
          "Check\\n## Ordered subtasks\\n" + changed.replace("\n", "\\n")), UUID.randomUUID());
    }
    final Conversation chat = finished();
    final Conversation.Turn turn = chat.latest().orElseThrow();
    assertThat(turn.attempt().draftReview()).contains(ExchangeDbo.DraftReview.INCOMPLETE);
    assertThat(turn.attempt().error()).isPresent();
    assertThat(turn.proposal(1).text()).isEqualTo("Check units\n\n## Ordered subtasks\nWest\nEast");
    mvc.perform(get("/r/" + board.id() + "/tickets/new").session(session)
        .param("investigation", chat.header().id().toString()).param("revision", chat.revision())
        .param("turn", turn.message().id().toString()).param("proposal", "1"))
        .andExpect(status().isOk()).andExpect(content().string(containsString("West\nEast")));
    assertThat(pending).isEmpty();
  }

  @Test
  void reviewFailureKeepsOriginalDraftAndWarns(@Autowired BoardSettingsManager settings,
      @Autowired MockMvc mvc) throws Exception {
    enableEditing(settings);
    final Pending chat = discussion(mvc, "Make a ticket");
    final UUID file = UUID.randomUUID();
    final String proposal = proposals(file, true).replace("\"" + file + "\"", "");
    chat.complete(draftAnswer(proposal), thread);
    pending.poll(5, TimeUnit.SECONDS).complete(edited("Changed"), UUID.randomUUID());
    pending.poll(5, TimeUnit.SECONDS).completion()
        .completeExceptionally(new IOException("Offline"));
    final Conversation.Turn turn = finished().latest().orElseThrow();
    assertThat(turn.attempt().status()).isEqualTo(Status.COMPLETED);
    assertThat(turn.attempt().error().orElseThrow()).contains("Automatic AI review did not finish",
        "original AI draft is unchanged");
    assertThat(turn.proposal(1).title()).isEqualTo("Draft");
    assertThat(pending).isEmpty();
  }

  @Test
  void retriesInvalidAssessmentAndDraftsAfterASingleTicketInterview(@Autowired MockMvc mvc,
      @Autowired BoardSettingsManager settings) throws Exception {
    final EngineChoice reviewer = new EngineChoice("fixture", new AIModel("review"), AIEffort.MAX);
    settings.saveBoardSettings(board, settings.boardOverrides(board).toBuilder()
        .suggestedInvestigationInterviewEngine(Optional.of(reviewer)).build());
    question(mvc, "Add export");
    final EngineChoice chat = room.read().lastAnswer().orElseThrow().engine().orElseThrow();
    final Pending first = interview(mvc, "SINGLE", "Use CSV");
    assertThat(first.request().choice()).isEqualTo(reviewer);
    final TokenUsage usage = new TokenUsage(100, OptionalLong.empty(), 50);
    first.completion().complete(new HarnessResult("""
        {"answer":"Too many","questions":["A?","B?","C?","D?","E?"]}
        """, Optional.of(first.request().choice()), Optional.of(usage), Optional.of(thread)));
    final Conversation rejected = finished();
    assertThat(rejected.turns().getLast().attempt().status()).isEqualTo(Status.FAILED);
    assertThat(rejected.turns().getLast().answer()).isEmpty();
    room.retry(rejected.revision());
    final Pending retry = pending.poll(5, TimeUnit.SECONDS);
    assertThat(retry.request().prompt()).contains("Use CSV", "investigation-interview-v1");
    assertThat(retry.request().choice()).isEqualTo(reviewer);
    retry.completion().complete(new HarnessResult("""
        {"answer":"CSV confirmed.","questions":["Which columns?"]}
        """, Optional.of(retry.request().choice()), Optional.of(usage), Optional.of(thread)));
    assertThat(finished().turns()).hasSize(2);
    checkInterviewUsage(mvc, "300 tokens · Cost unavailable");
    final Pending answer = interview(mvc, "REPLY", "Visible columns.");
    assertThat(answer.request().choice()).isEqualTo(reviewer);
    assertThat(answer.request().prompt()).contains("Which columns?", "Visible columns.");
    answer.complete("""
        {"answer":"Visible columns only.","questions":[]}
        """, thread);
    final Pending draft = pending.poll(5, TimeUnit.SECONDS);
    assertThat(draft.request().prompt()).contains("Create exactly one ticket", "Use CSV",
        "Visible columns.").doesNotContain("Too many");
    assertThat(draft.request().choice()).isEqualTo(chat);
    submitDrafts(draft, EXPORT);
    assertThat(finished().turns().getLast().proposals()).hasSize(1);
    question(mvc, "What about sorting?");
    assertThat(room.read().lastAnswer().orElseThrow().engine()).contains(chat);
    mvc.perform(local("messages", room.read().revision()).param("kind", "SINGLE"))
        .andExpect(status().isAccepted());
    final Pending skipped = pending.poll(5, TimeUnit.SECONDS);
    assertThat(skipped.request().choice()).isEqualTo(chat);
    assertThat(skipped.request().thread()).contains(new HarnessThread(thread, true));
    assertThat(skipped.request().prompt()).contains("Create exactly one ticket")
        .doesNotContain("investigation-interview-v1");
    submitDrafts(skipped, EXPORT);
    assertThat(finished().turns()).hasSize(6);
  }

  private static final String EXPORT = """
        {"tickets":[{"title":"Export","text":"Export visible columns to CSV.",
         "designEngine":{"harness":"fixture","model":null,"effort":null},
         "implementationEngine":{"harness":"fixture","model":null,"effort":null},
         "categories":[],"attachmentIds":[],"dependsOn":[],"dependsOnTicketIds":[],
         "proposedTestableGoals":["Hidden columns are absent from CSV."]}]}
        """;

  @Test
  void countsSubmittedRoundsAcrossRetryReopenAndTicketResume(@Autowired MockMvc mvc,
      @Autowired BoardBaseService bases, @Autowired BoardTicketManager tickets) throws Exception {
    final String home = "/r/" + board.id() + "/";
    final String report = home + "interviews";
    final String empty = body(mvc.perform(get(report)).andExpect(status().isOk()).andReturn());
    assertThat(empty).contains("No comparable decisions yet.").doesNotContain("0%");
    completedChat("Add export");
    interview(mvc, "SINGLE", "Export rows").complete("""
        {"answer":"Choose export settings.","questions":[
         {"question":"Format?","type":"CHOICE","options":["CSV","JSON"],"recommendation":"CSV"},
         {"question":"Filename?","type":"TEXT","recommendation":"report.csv"},
         {"question":"Include headers?","type":"BOOLEAN","recommendation":"Yes"},
         "I recommend a summary. Include one?"]}
        """, thread);
    finished();
    mvc.perform(get(path + "/snapshot"))
        .andExpect(jsonPath("$.interview.fields[0].recommendation").value("CSV"))
        .andExpect(jsonPath("$.interview.fields[1].recommendation").value("report.csv"));
    final Pending reply = interview(mvc, "REPLY", "CSV", "report.csv", "No answer", "Yes");
    final InvestigationStore reopened =
        new InvestigationStore(bases.sourceCheckoutDirectory(board));
    final InterviewResults expected = new InterviewResults(2, 0, 1, 0);
    assertThat(reopened.interviewResults(time -> true)).isEqualTo(expected);
    reply.completion().completeExceptionally(new IOException("Disconnected"));
    room.retry(finished().revision());
    pending.poll(5, TimeUnit.SECONDS).complete("""
        {"answer":"Export confirmed.","questions":["Who receives it?"]}
        """, thread);
    final Conversation followUp = finished();
    room.change(followUp.revision(), "Export", true);
    assertThat(reopened.interviewResults(time -> true)).isEqualTo(expected);
    room.change(room.read().revision(), "Export", false);
    assertThat(reopened.interviewResults(time -> true)).isEqualTo(expected);

    final TicketGitRepoStorage store = tickets.forBoard(board);
    final EngineChoice engine = new EngineChoice("fixture", null, null);
    final TicketDbo created = store.tickets().createTicket(new TicketDraft("Export", "",
        TicketPriority.MEDIUM, true, engine, engine));
    final TicketDbo running = store.tickets().saveTicket(created.toBuilder()
        .status(TicketStatus.RUNNING).build());
    final TicketId id = running.id();
    final TicketInputDbo round = store.input().requestQuestions(id, running.version(), List.of(
        new InputQuestion("Include a header row?", InputQuestion.Type.BOOLEAN, List.of(), "Yes"),
        new InputQuestion("What should the report be called?", InputQuestion.Type.TEXT,
            List.of("Report"), "Monthly export")), Optional.empty(), Optional.empty(),
        Optional.empty());
    final String ticket = body(mvc.perform(get(home + "tickets/" + id).session(session))
        .andExpect(status().isOk()).andReturn());
    assertThat(ticket).containsSubsequence("AI recommendation", "Yes", "Save answer",
        "AI recommendation", "Monthly export", "Monthly export</textarea>");
    final List<TicketInputQuestionDbo> items = store.inputQuestions().list(id, round.id());
    assertThat(items).allMatch(item -> item.answer().isEmpty());
    final TicketInputDbo saved = store.input().answer(id, round.ticketVersion(), round.id(),
        Map.of(items.getFirst().id(), "No", items.getLast().id(), "Monthly export"));
    assertThat(body(mvc.perform(get(report)).andReturn())).contains("2 (100%)")
        .doesNotContain("75%");
    store.input().resume(id, saved.ticketVersion(), round.id());
    mvc.perform(get(home + "dashboard/snapshot"))
        .andExpect(jsonPath("$.recommendations.total.agreed").value(3))
        .andExpect(jsonPath("$.recommendations.total.disagreed").value(1))
        .andExpect(jsonPath("$.recommendations.total.skipped").value(1));
    final String page = body(mvc.perform(get(report)).andExpect(status().isOk()).andReturn());
    assertThat(page).containsSubsequence("Entire board", ">4<", "3 (75%)", "1 (25%)", ">1<",
        "Investigations", "2 (100%)", "Needs input", "1 (50%)", "1 (50%)")
        .doesNotContain("report.csv", "Monthly export", "Tester");
  }

  @Test
  void otherRequiresTheMatchingCommentAndForwardsItToTheInterview(@Autowired MockMvc mvc)
      throws Exception {
    completedChat("Add export");
    interview(mvc, "SINGLE", "Export rows").complete("""
        {"answer":"Choose a format.","questions":[
         {"question":"Format?","type":"CHOICE","options":["CSV","JSON"]},
         {"question":"Include headers?","type":"BOOLEAN"}]}
        """, thread);
    final String revision = finished().revision();
    mvc.perform(get(path + "/snapshot"))
        .andExpect(jsonPath("$.interview.fields[0].other").value("Other"));
    mvc.perform(local("messages", revision).param("interview", "REPLY")
        .param("answer", "Other", "Yes")).andExpect(status().isBadRequest());
    mvc.perform(local("messages", revision).param("interview", "REPLY")
        .param("answer", "Other", "Yes").param("comment", " ", "Use short labels"))
        .andExpect(status().isBadRequest());
    assertThat(pending).isEmpty();
    mvc.perform(local("messages", revision).param("interview", "REPLY")
        .param("answer", "Other", "Yes").param("comment", "Tab separated", ""))
        .andExpect(status().isAccepted());
    final Pending reply = pending.poll(5, TimeUnit.SECONDS);
    assertThat(reply.request().prompt()).containsSubsequence("1. Other", "Comment: Tab separated",
        "2. Yes");
    reply.complete("""
        {"answer":"Tab separated with headers.","questions":["Which rows?"]}
        """, thread);
    finished();
  }

  @Test
  void totalsOnlyTheCurrentInterviewOnBoardAndInSnapshot(@Autowired MockMvc mvc)
      throws Exception {
    completedChat("Add a CSV export");
    room.change(room.read().revision(), "CSV export", false);
    final EngineChoice engine = new EngineChoice("fixture", new AIModel("chat"), null);
    when(harness.cost(engine)).thenReturn(Optional.of(TokenCost.perMillion(
        BigDecimal.TEN, BigDecimal.valueOf(2), BigDecimal.valueOf(40))));
    final TokenUsage usage = new TokenUsage(1800, OptionalLong.of(1500), 200);
    final Pending first = interview(mvc, "SINGLE", "Export selected rows");
    checkInterviewUsage(mvc, "Usage pending");
    first.completion().complete(new HarnessResult("""
        {"answer":"Selected rows only.","questions":["Which columns should be exported?"]}
        """, Optional.of(engine), Optional.of(usage), Optional.of(thread)));
    finished();
    checkInterviewUsage(mvc, "2,000 tokens · ~$0.01");
    final Pending next = interview(mvc, "REPLY", "Visible columns");
    checkInterviewUsage(mvc, "2,000 tokens · ~$0.01");
    next.completion().complete(new HarnessResult("""
        {"answer":"Visible columns only.","questions":["Should the file include a header row?",
         "What should the file be called?"]}
        """, Optional.of(engine), Optional.of(usage), Optional.of(thread)));
    final Conversation asked = finished();
    checkInterviewUsage(mvc, "4,000 tokens · ~$0.03");
    mvc.perform(local("end-interview", asked.revision())).andExpect(status().isNoContent());
    assertThat(body(mvc.perform(get("/r/" + board.id() + "/")).andReturn()))
        .containsSubsequence("CSV export</strong>", "3 turns ·", "Tokens in estimate: 4,000",
            "Partial estimate covers 2 of 3 runs.", ">$0.03 partial</span> ·")
        .doesNotContain("interview-usage");
    interview(mvc, "BREAKDOWN", "Export all rows").complete("""
        {"answer":"All rows.","questions":["Which columns?"]}
        """, thread);
    finished();
    checkInterviewUsage(mvc, "Usage unavailable");
  }

  private void checkInterviewUsage(MockMvc mvc, String expected) throws Exception {
    assertThat(body(mvc.perform(get("/r/" + board.id() + "/")).andReturn()))
        .containsSubsequence("Interview in progress", "interview-usage", expected);
    mvc.perform(get(path + "/snapshot")).andExpect(jsonPath("$.interview.usage").value(expected));
  }

  @Test
  void endingInterviewRestoresChatWithoutDrafting(@Autowired MockMvc mvc) throws Exception {
    completedChat("Add export");
    interview(mvc, "SINGLE", "Use CSV").complete("""
        {"answer":"CSV confirmed.","questions":["Which columns?"]}
        """, thread);
    final Conversation asked = finished();
    final String home = "/r/" + board.id() + "/";
    assertThat(body(mvc.perform(get(home)).andReturn()))
        .containsSubsequence("Questions</strong>", "ongoing-interview", "Interview in progress");
    mvc.perform(local("end-interview", asked.revision())).andExpect(status().isNoContent());
    final Conversation ended = room.read();
    assertThat(ended.interview()).isEmpty();
    assertThat(ended.turns()).isEqualTo(asked.turns());
    assertThat(body(mvc.perform(get(home)).andReturn())).doesNotContain("ongoing-interview");
    mvc.perform(get(path + "/snapshot")).andExpect(jsonPath("$.canSuggest").value(true));
    mvc.perform(local("draft", ended.revision())).andExpect(status().isConflict());
    mvc.perform(local("messages", ended.revision()).param("interview", "REPLY")
        .param("answer", "Visible")).andExpect(status().isConflict());
    assertThat(pending).isEmpty();
    assertThat(question(mvc, "Explain the filters")).contains("End the interview",
        "## Final reply (investigation-chat-v8)").doesNotContain("investigation-interview-v1");
  }

  private Pending interview(MockMvc mvc, String step, String... values) throws Exception {
    mvc.perform(multipart(path + "/messages").session(session).param("ticketToken", token)
        .param("revision", room.read().revision()).param("interview", step)
        .param(step.equals("REPLY") ? "answer" : "text", values))
        .andExpect(status().isAccepted());
    final Pending run = pending.poll(5, TimeUnit.SECONDS);
    assertThat(run.request().access()).isEqualTo(HarnessRequest.Access.READ_ONLY);
    assertThat(run.request().thread()).contains(new HarnessThread(thread, false));
    return run;
  }

  @Test
  void resumesOnlyTheExplicitThreadAndForksToCreateIndependentTickets(
      @Autowired MockMvc mvc, @Autowired BoardTicketManager boards,
      @Autowired InvestigationView view, @Autowired BoardMemoryManager memories) throws Exception {
    final MemoryService catalog = memories.forBoard(board);
    catalog.createCategory("UI");
    catalog.createCategory("Storage");
    catalog.saveCategoryInstructions("UI", "Check spacing.", "");
    final UUID file = UUID.randomUUID();
    final String reference = "${attachment:" + file + "}";
    doAnswer(invocation -> {
      final HarnessRequest request = invocation.getArgument(0);
      calls.add(request);
      final boolean fork = request.thread().filter(HarnessThread::fork).isPresent();
      request.responseText().ifPresent(listener -> listener.append("reply", ANSWER));
      final boolean single = request.prompt()
          .contains("Create exactly one ticket with dependsOn set to [].");
      final String tickets = proposals(file, single);
      final String answer = request.thread().isEmpty() ? ANSWER
          : "{\"answer\":\"[evidence](attachment:" + file + ")\"}";
      return reply(fork ? tickets : answer, fork ? UUID.randomUUID() : thread);
    }).when(harness).start(any());
    mvc.perform(get(path)).andExpect(status().isOk())
        .andExpect(content().string(containsString("id=\"sound-settings\"")))
        .andExpect(content().string(containsString("data-answer-count=\"0\"")))
        .andExpect(content().string(containsString(
            "data-investigation=\"" + room.read().header().id() + "\"")));
    mvc.perform(post(path + "/messages").param("revision", room.read().revision()))
        .andExpect(status().isForbidden());
    assertThat(calls).isEmpty();
    mvc.perform(multipart(path + "/messages").file("attachments", "hello".getBytes())
        .session(session).param("ticketToken", token).param("revision", room.read().revision())
        .param("text", "original question").param("categories", ""))
        .andExpect(status().isAccepted());
    final Conversation first = finished();
    assertThat(first.categories()).isEmpty();
    assertThat(calls.getFirst().prompt()).doesNotContain("Storage", "Check spacing.",
        "allCategories", "Investigation expertise", "productKnowledge");
    mvc.perform(get("/r/" + board.id() + "/")).andExpect(status().isOk())
        .andExpect(content().string(org.hamcrest.Matchers.containsString(
            "data-answers=\"" + first.turns().getFirst().message().id() + "\"")));
    assertThat(first.lastAnswer()).isPresent();
    final String html = snapshot(view, first).history().getFirst().html();
    assertThat(html).contains("<strong>Read</strong>", "github.com/owner/project/blob/" + FIRST)
        .doesNotContain("example.org", "<img");
    mvc.perform(multipart(path + "/messages")
        .file(new org.springframework.mock.web.MockMultipartFile("attachments", "evidence.txt",
            "text/plain", "hello".getBytes())).session(session).param("ticketToken", token)
        .param("attachmentIds", file.toString()).param("revision", first.revision())
        .param("categories", "UI")
        .param("text", "follow up " + reference)).andExpect(status().isAccepted());
    final Conversation second = finished();
    final Conversation reopened = room.read();
    assertThat(reopened.turns()).extracting(turn ->
        turn.attempt().preparation().orElseThrow().mode())
        .containsExactly(Preparation.Mode.NEW_CHAT, Preparation.Mode.FOLLOW_UP);
    assertThat(reopened.turns()).allSatisfy(turn ->
        assertThat(turn.attempt().preparation().orElseThrow().milliseconds())
            .containsKeys(Preparation.Phase.FETCH, Preparation.Phase.SYNC, Preparation.Phase.PROMPT,
                Preparation.Phase.CAPACITY, Preparation.Phase.LAUNCH, Preparation.Phase.INVOCATION)
            .doesNotContainKey(Preparation.Phase.MODEL_REQUEST));
    assertThat(snapshot(view, reopened).history().getLast().attempts().getFirst().preparation()
        .readings()).anyMatch(row -> row.label().equals("Total to first model request")
            && row.duration().equals("Unavailable"));
    mvc.perform(get("/r/" + board.id() + "/preparation")).andExpect(status().isOk())
        .andExpect(content().string(containsString("New chat")))
        .andExpect(content().string(containsString("Follow-up")))
        .andExpect(content().string(containsString("Harness capacity wait")));
    assertThat(snapshot(view, second).history().getLast().inputHtml())
        .contains("evidence.txt", "/files/" + file).doesNotContain(reference);
    assertThat(snapshot(view, second).history().getLast().html())
        .contains("/files/" + file, "evidence");
    assertThat(calls.getFirst().thread()).isEmpty();
    assertThat(calls.get(1).thread()).contains(new HarnessThread(thread, false));
    assertThat(calls.get(1).prompt()).contains(FIRST, NEXT, "follow up", "evidence.txt")
        .doesNotContain("original question", ANSWER, "## Communication");
    room.send(second.revision(), Kind.BREAKDOWN, "split", List.of(), Optional.empty());
    final Conversation drafts = finished();
    assertThat(calls.getLast().thread()).contains(new HarnessThread(thread, true));
    assertThat(calls.getLast().prompt()).contains("allCategories", "Storage", "UI",
        "separately for each proposal").doesNotContain("Check spacing.");
    assertThat(drafts.categories()).containsExactly("UI");
    assertThat(drafts.turns().getLast().proposals())
        .allSatisfy(proposal -> assertThat(proposal.categories()).isEmpty());
    assertThat(calls).allSatisfy(call -> {
      assertThat(call.access()).isEqualTo(HarnessRequest.Access.READ_ONLY);
      assertThat(call.prompt()).contains("{\"progress\":35,\"message\":\"Checking callers\"}");
    });
    assertThat(drafts.lastAnswer().orElseThrow().thread()).contains(thread);
    final List<Selection> edits = List.of(
        new Selection(1, "Revised", reference, List.of("Check " + reference), List.of("Storage"),
            Set.of(file), List.of(), false, false, true),
        new Selection(2, "Second", "Deliver it", List.of(), List.of(), Set.of(), List.of(1),
            false, false, true));
    final UUID turn = drafts.turns().getLast().message().id();
    mvc.perform(get(path)).andExpect(status().isOk())
        .andExpect(content().string(containsString("data-answer-count=\"2\"")));
    mvc.perform(get("/r/" + board.id() + "/")).andExpect(status().isOk())
        .andExpect(content().string(org.hamcrest.Matchers.containsString("data-answers=\""
            + first.turns().getFirst().message().id() + ","
            + second.turns().getLast().message().id() + "\"")));
    room.promote(drafts.revision(), turn, edits, "human");
    assertThatThrownBy(() -> room.promote(drafts.revision(), turn, edits, "human"))
        .isInstanceOf(InvestigationConflict.class);
    room.promote(room.read().revision(), turn, edits, "human");
    final TicketGitRepoStorage tickets = boards.forBoard(board);
    assertThat(tickets.tickets().listActive()).hasSize(2);
    final TicketId ticket = tickets.tickets().listActive().stream()
        .filter(item -> item.title().equals("Revised")).findFirst().orElseThrow().id();
    final TicketId secondId = tickets.tickets().listActive().stream()
        .filter(item -> item.title().equals("Second")).findFirst().orElseThrow().id();
    assertThat(tickets.dependencies().list(secondId)).containsExactly(ticket);
    assertThat(tickets.categories().list(ticket)).extracting(item -> item.categoryId())
        .containsExactly("Storage");
    assertThat(tickets.categories().list(secondId)).isEmpty();
    assertThat(tickets.description(secondId)).isEqualTo("Deliver it");
    final String detail = "/r/" + board.id() + "/tickets/" + ticket.value();
    mvc.perform(get(detail)).andExpect(content().string(
        org.hamcrest.Matchers.containsString("Source investigation")));
    room.send(room.read().revision(), Kind.SINGLE, "one", List.of(), Optional.empty());
    final Conversation single = finished();
    assertThat(single.turns().getLast().proposals()).hasSize(1);
    assertThat(calls.getLast().thread()).contains(new HarnessThread(thread, true));
    room.send(single.revision(), Kind.CHAT, "continue", List.of(), Optional.empty());
    assertThat(finished().lastAnswer().orElseThrow().thread()).contains(thread);
    assertThat(calls.getLast().thread()).contains(new HarnessThread(thread, false));
    assertThat(calls).extracting(call -> call.responseText().isPresent())
        .containsExactly(true, true, false, false, true);
    room.trash(room.read().revision());
    mvc.perform(get(detail)).andExpect(content().string(org.hamcrest.Matchers.not(
        org.hamcrest.Matchers.containsString("Source investigation"))));
    assertThat(tickets.tickets().find(ticket).orElseThrow().ready()).isFalse();
    assertThat(tickets.origins().list(ticket).getFirst().investigationId())
        .isEqualTo(first.header().id());
    final UUID copy = tickets.attachments().list(ticket).getFirst().id();
    assertThat(tickets.description(ticket)).contains(copy.toString()).doesNotContain(file.toString());
    final ByteArrayOutputStream bytes = new ByteArrayOutputStream();
    tickets.attachments().copyContent(ticket, copy, bytes);
    assertThat(bytes.toString()).isEqualTo("hello");
  }

  @Test
  void compactsInPlaceAndKeepsHistoryAndTheActiveReview(@Autowired MockMvc mvc,
      @Autowired InvestigationView view, @Autowired BoardBaseService boards) throws Exception {
    when(harness.supportsCompaction()).thenReturn(true);
    final TicketAttachmentUpload file = new TicketAttachmentUpload("note.txt", "text/plain",
        () -> new ByteArrayInputStream(new byte[] {1}));
    final ContextUsage before = new ContextUsage(820, 1000, true);
    final ContextUsage after = new ContextUsage(190, 1000, true);
    room.send(room.read().revision(), Kind.CHAT, "Question", List.of(file), Optional.empty());
    pending.poll(5, TimeUnit.SECONDS).complete(ANSWER, thread, Optional.of(before));
    final Conversation answer = finished();
    room.send(answer.revision(), Kind.SINGLE, "", List.of(), Optional.empty());
    submitDrafts(pending.poll(5, TimeUnit.SECONDS), proposals(file.id(), true));
    final Conversation drafts = finished();
    final UUID proposal = drafts.turns().getLast().message().id();
    assertThat(snapshot(view, drafts).canCompact()).isTrue();
    mvc.perform(post(path + "/compact").session(session).param("ticketToken", token)
        .param("revision", drafts.revision())).andExpect(status().isAccepted());
    final Pending run = pending.poll(5, TimeUnit.SECONDS);
    try {
      assertThat(run.request().operation()).isEqualTo(HarnessRequest.Operation.COMPACT);
      assertThat(run.request().access()).isEqualTo(HarnessRequest.Access.READ_ONLY);
      assertThat(run.request().thread()).contains(new HarnessThread(thread, false));
      assertThat(run.request().prompt()).isEmpty();
      assertThat(run.request().choice()).isEqualTo(answer.lastAnswer().orElseThrow()
          .engine().orElseThrow());
      verify(git, times(2)).refresh(any(), any(), any(), any());
      run.request().progress().accept(new HarnessProgress(OptionalInt.empty(), "Compacting…"));
      final InvestigationView.Snapshot busy = snapshot(view, room.read());
      assertThat(busy.progress().message()).isEqualTo("Compacting…");
      assertThat(busy.canCompact()).isFalse();
      mvc.perform(steer(busy.revision(), UUID.randomUUID(), "new"))
          .andExpect(status().isConflict());
      for (final String action : List.of("compact", "retry", "messages")) {
        mvc.perform(post(path + "/" + action).session(session).param("ticketToken", token)
            .param("revision", busy.revision()).param("kind", "SINGLE"))
            .andExpect(status().isConflict());
      }
      assertThatThrownBy(() -> room.send(busy.revision(), Kind.CHAT, "Next", List.of(),
          Optional.empty())).isInstanceOf(InvestigationConflict.class);
    } finally {
      run.complete("", thread, Optional.of(after));
    }
    final Conversation compacted = finished();
    assertThat(compacted.turns()).startsWith(drafts.turns().toArray(Conversation.Turn[]::new));
    assertThat(compacted.sameSuggestions(drafts.revision(), proposal)).isTrue();
    final InvestigationStore store = new InvestigationStore(boards.sourceCheckoutDirectory(board));
    assertThat(store.list().getFirst().revision()).isEqualTo(compacted.revision());
    final Conversation loaded = store.read(answer.header().id());
    assertThat(loaded).isEqualTo(compacted);
    final InvestigationView.Snapshot snapshot = snapshot(view, loaded);
    assertThat(snapshot.history().getFirst().context()).isEqualTo(before);
    assertThat(snapshot.history().getFirst().html()).contains(FIRST);
    assertThat(snapshot.history().getLast().beforeContext()).isEqualTo(before);
    assertThat(snapshot.history().getLast().context()).isEqualTo(after);
    assertThat(snapshot.history().getLast().kind()).isEqualTo("COMPACT");
    assertThat(snapshot.canCompact()).isTrue();
    assertThatThrownBy(() -> room.compact(drafts.revision()))
        .isInstanceOf(InvestigationConflict.class);
    continueCompactedConversation(compacted, file.id(), after);
  }

  private void continueCompactedConversation(Conversation compacted, UUID file, ContextUsage after)
      throws Exception {
    room.send(compacted.revision(), Kind.SINGLE, "After compaction", List.of(), Optional.empty());
    final Pending fork = pending.poll(5, TimeUnit.SECONDS);
    submitDrafts(fork, proposals(file, true));
    assertThat(fork.request().thread()).contains(new HarnessThread(thread, true));
    room.compact(finished().revision());
    pending.poll(5, TimeUnit.SECONDS).complete("", thread);
    final Conversation unmeasured = finished();
    assertThat(unmeasured.turns().getLast().attempt().beforeContext()).contains(after);
    assertThat(unmeasured.turns().getLast().attempt().context()).isEmpty();
    room.compact(unmeasured.revision());
    pending.poll(5, TimeUnit.SECONDS).complete("", thread);
    final Conversation next = finished();
    assertThat(next.turns().getLast().attempt().beforeContext()).isEmpty();
    room.send(next.revision(), Kind.CHAT, "Continue", List.of(), Optional.empty());
    final Pending followUp = pending.poll(5, TimeUnit.SECONDS);
    followUp.complete(ANSWER, thread);
    assertThat(followUp.request().thread()).contains(new HarnessThread(thread, false));
    assertThat(followUp.request().prompt()).contains(FIRST);
    assertThat(finished().turns()).startsWith(compacted.turns().toArray(Conversation.Turn[]::new));
  }

  @Test
  void requiresSupportAndAnActiveSessionAndRecoversFromFailedAndStoppedCompaction(
      @Autowired MockMvc mvc, @Autowired InvestigationView view) throws Exception {
    final String empty = room.read().revision();
    assertThatThrownBy(() -> room.compact(empty)).isInstanceOf(InvestigationConflict.class);
    room.send(empty, Kind.CHAT, "Question", List.of(), Optional.empty());
    pending.poll(5, TimeUnit.SECONDS).complete(ANSWER, thread);
    final Conversation chat = finished();
    assertThat(snapshot(view, chat).history().getFirst().context()).isNull();
    assertThat(snapshot(view, chat).canCompact()).isFalse();
    mvc.perform(post(path + "/compact").session(session).param("ticketToken", token)
        .param("revision", chat.revision())).andExpect(status().isConflict());
    when(harness.supportsCompaction()).thenReturn(true);
    mvc.perform(post(path + "/compact").session(session).param("revision", chat.revision()))
        .andExpect(status().isForbidden());
    mvc.perform(post(path + "/messages").session(session).param("ticketToken", token)
        .param("revision", chat.revision()).param("kind", "COMPACT"))
        .andExpect(status().isBadRequest());
    room.compact(chat.revision());
    pending.poll(5, TimeUnit.SECONDS).complete("", UUID.randomUUID());
    final Conversation failed = finished();
    assertThat(failed.latest().orElseThrow().attempt().status()).isEqualTo(Status.FAILED);
    assertThat(snapshot(view, failed).history().getLast().error()).contains("compaction failed");
    assertThat(snapshot(view, failed).canCompact()).isTrue();
    room.compact(failed.revision());
    final Pending stopped = pending.poll(5, TimeUnit.SECONDS);
    room.stop(room.read().revision());
    final Conversation cancelled = finished();
    assertThat(stopped.completion().isCancelled()).isTrue();
    assertThat(cancelled.latest().orElseThrow().attempt().status()).isEqualTo(Status.STOPPED);
    assertThat(cancelled.lastAnswer()).isEqualTo(chat.lastAnswer());
    assertThat(snapshot(view, cancelled).canCompact()).isTrue();
    room.archive(cancelled.revision());
    final Conversation archived = room.read();
    assertThat(snapshot(view, archived).canCompact()).isFalse();
    assertThatThrownBy(() -> room.compact(archived.revision()))
        .isInstanceOf(InvestigationConflict.class);
  }

  @Test
  void recoversAnInterruptedCompactionWithoutRewritingTheAnswer(
      @Autowired BoardBaseService boards, @Autowired InvestigationView view) throws Exception {
    when(harness.supportsCompaction()).thenReturn(true);
    room.send(room.read().revision(), Kind.CHAT, "Question", List.of(), Optional.empty());
    pending.poll(5, TimeUnit.SECONDS).complete(ANSWER, thread);
    final Conversation chat = finished();
    final InvestigationStore store = new InvestigationStore(boards.sourceCheckoutDirectory(board));
    store.begin(chat, Kind.COMPACT, "", List.of(), Optional.empty());
    final Conversation recovered = room.read();
    assertThat(recovered.lastAnswer()).isEqualTo(chat.lastAnswer());
    assertThat(recovered.latest().orElseThrow().attempt().status()).isEqualTo(Status.FAILED);
    final InvestigationView.Snapshot snapshot = snapshot(view, recovered);
    assertThat(snapshot.canCompact()).isTrue();
    assertThat(snapshot.history().getLast().error()).contains("compaction interrupted");
    assertThat(snapshot.history().getLast().context()).isNull();
  }

  @Test
  void rejectsConcurrentMessagesAndRetriesTheSameTurn(@Autowired BoardBaseService boards)
      throws Exception {
    room.send(room.read().revision(), Kind.CHAT, "Investigate", List.of(), Optional.empty());
    final Pending running = pending.poll(5, TimeUnit.SECONDS);
    assertThat(running).isNotNull();
    final String revision = room.read().revision();
    assertThatThrownBy(() -> room.send(revision, Kind.CHAT, "Another", List.of(),
        Optional.empty()))
        .isInstanceOf(InvestigationConflict.class);
    room.stop(revision);
    final Conversation stopped = finished();
    assertThat(stopped.turns().getFirst().attempt().status()).isEqualTo(Status.STOPPED);
    assertThat(running.completion().isCancelled()).isTrue();
    room.retry(stopped.revision());
    pending.poll(5, TimeUnit.SECONDS).complete(ANSWER, thread);
    final Conversation retried = finished();
    assertThat(retried.turns()).hasSize(1);
    assertThat(retried.turns().getFirst().attempt().number()).isEqualTo(2);
    room.change(retried.revision(), "Renamed", true);
    final Path directory = boards.checkoutDirectory(board);
    final InvestigationStore reopened = new InvestigationStore(directory);
    assertThat(reopened.read(retried.header().id()).header().archived()).isTrue();
    assertThat(directory.resolve(CanaiDirectory.NAME).resolve("investigations/.gitignore"))
        .hasContent("*");
  }

  @Test
  void boardShowsOnlyTheActiveAttemptEstimate(@Autowired MockMvc mvc) throws Exception {
    final String home = "/r/" + board.id() + "/";
    final String bar = "aria-label=\"Questions investigation progress\"";
    mvc.perform(get(path)).andExpect(content().string(containsString("id=\"chat-progress\"")));
    room.send(room.read().revision(), Kind.CHAT, "Investigate", List.of(), Optional.empty());
    final Pending run = pending.poll(5, TimeUnit.SECONDS);
    try {
      final String revision = room.read().revision();
      assertThat(body(mvc.perform(get(home)).andReturn())).contains(bar)
          .doesNotContainPattern("<progress[^>]*value=");
      for (final int percent : List.of(0, 99)) {
        run.request().progress().accept(new HarnessProgress(OptionalInt.of(percent), "Reading"));
        assertThat(body(mvc.perform(get(home)).andReturn())).contains(bar, "~" + percent + "%",
            "title=\"Estimated " + percent + "%\"", "id=\"board-activity\" role=\"status\"",
            "class=\"activity-status\">Reading</span>")
            .containsPattern("<progress[^>]*value=\"" + percent + "\"");
      }
      run.request().progress().accept(new HarnessProgress(OptionalInt.empty(), "Reading"));
      assertThat(body(mvc.perform(get(home)).andReturn())).contains(bar)
          .doesNotContainPattern("<progress[^>]*value=");
      assertThat(room.read().revision()).isEqualTo(revision);
    } finally {
      run.complete(ANSWER, thread);
    }
    finished();
    assertThat(body(mvc.perform(get(home)).andReturn())).doesNotContain(bar, "Working…");
  }

  @Test
  void sharesOneStreamWithoutMixingOrDuplicatingInvestigations(@Autowired MockMvc mvc,
      @Autowired InvestigationManager manager) throws Exception {
    final UUID second = manager.create(board, "Independent").id();
    final String firstKey = board.id() + "/" + room.read().header().id();
    final String secondKey = board.id() + "/" + second;
    final String missing = board.id() + "/" + UUID.randomUUID();
    final String otherBoard = "missing-board/" + second;
    final MvcResult result = mvc.perform(get("/investigation-events").param("watch",
        firstKey, secondKey, firstKey, missing, otherBoard)).andExpect(status().isOk()).andReturn();
    events(result, "\"key\":\"" + firstKey + "\",\"data\":{\"title\":\"Questions\"",
        "\"key\":\"" + secondKey + "\",\"data\":{\"title\":\"Independent\"",
        "event:unavailable", missing, otherBoard);
    assertThat(body(result)).containsOnlyOnce("\"key\":\"" + firstKey + "\"");

    final InvestigationRoom other = manager.room(board, second);
    other.trash(other.read().revision());
    events(result, "event:unavailable\ndata:{\"key\":\"" + secondKey + "\"");
    room.change(room.read().revision(), "Still listening", false);
    events(result, "\"key\":\"" + firstKey + "\",\"data\":{\"title\":\"Still listening\"");
    mvc.perform(get(path + "/snapshot")).andExpect(status().isOk())
        .andExpect(jsonPath("$.title").value("Still listening"));
    mvc.perform(get("/investigation-events").param("watch", "broken"))
        .andExpect(status().isBadRequest());
  }

  @Test
  void excessLegacyTabsReadFreshUnwrappedSnapshotsAndReleaseTheirConnections(
      @Autowired MockMvc mvc) throws Exception {
    final String events = path + "/events";
    final MvcResult first = mvc.perform(get(events).session(session)).andReturn();
    final MvcResult second = mvc.perform(get(events).session(session)).andReturn();
    final MvcResult independent = mvc.perform(get(events).session(new MockHttpSession()))
        .andReturn();
    for (int tab = 3; tab <= 8; tab++) {
      final String title = "Current " + tab;
      room.change(room.read().revision(), title, false);
      final MvcResult shortRead = mvc.perform(get(events).session(session))
          .andExpect(status().isOk()).andReturn();
      assertThat(shortRead.getAsyncResult(2000)).isNull();
      assertThat(body(shortRead)).containsOnlyOnce("event:conversation")
          .contains("data:{\"title\":\"" + title + "\"").doesNotContain("\"key\":");
    }
    for (final MvcResult live : List.of(first, second, independent)) {
      events(live, "Current 8");
    }
    first.getRequest().getAsyncContext().complete();
    final MvcResult reopened = mvc.perform(get(events).session(session)).andReturn();
    events(reopened, "Current 8");
    room.change(room.read().revision(), "Open again", false);
    events(reopened, "Open again");
    for (final MvcResult live : List.of(reopened, second, independent)) {
      live.getRequest().getAsyncContext().complete();
    }
  }

  @Test
  void streamsFullPrefixesToTwoWindowsAndReconnectsWithoutRecordingThem(
      @Autowired MockMvc mvc, @Autowired BoardBaseService boards, @Autowired InvestigationView view,
      @Autowired InvestigationManager manager) throws Exception {
    room.send(room.read().revision(), Kind.CHAT, "Investigate", List.of(), Optional.empty());
    final Pending run = pending.poll(5, TimeUnit.SECONDS);
    final MvcResult first = mvc.perform(get(path + "/events")).andReturn();
    final String key = board.id() + "/" + room.read().header().id();
    final MvcResult second = mvc.perform(get("/investigation-events").param("watch", key)
        .param("live", "1"))
        .andReturn();
    events(first, "event:conversation", "\"status\":\"RUNNING\"");
    events(second, "event:init", "\"status\":\"RUNNING\"");
    run.request().progress().accept(new HarnessProgress(OptionalInt.of(0), "Checking callers"));
    events(first, "event:progress", "\"percent\":0");
    run.request().progress().accept(new HarnessProgress(OptionalInt.of(65), "Checking callers"));
    run.append("{\"answer\":\"**First** ");
    events(first, "event:progress", "Checking callers", "event:preview", "<strong>First</strong>");
    events(second, "\"percent\":65", "event:preview\ndata:{\"key\":\"" + key + "\"",
        "<strong>First</strong>");
    final InvestigationRoom.Signal slow = room.await(-1, -1);
    final MvcResult reconnect = mvc.perform(get(path + "/events")).andReturn();
    final UUID attempt = room.read().turns().getLast().attempt().id();
    events(reconnect, "event:conversation", "<strong>First</strong>", attempt.toString(),
        "\"percent\":65", "Checking callers");
    for (int i = 0; i < 500; i++) {
      run.append("x");
    }
    run.append(" <script> \\\\end\"}");
    final String prefix = "**First** " + "x".repeat(500) + " <script> \\end";
    final InvestigationRoom.Signal latest = room.await(slow.version(), slow.snapshot());
    assertThat(latest.chat()).isEmpty();
    assertThat(latest.preview().answer()).isEqualTo(prefix);
    assertThat(latest.preview().revision()).isGreaterThan(slow.preview().revision());
    assertThat(room.read().lastAnswer()).isEmpty();
    assertThat(manager.list(board).getFirst().answers()).isEmpty();
    try (final Stream<Path> files = Files.walk(boards.checkoutDirectory(board))) {
      assertThat(files.filter(file -> file.endsWith("response.txt"))).isEmpty();
    }
    for (final MvcResult window : List.of(first, second, reconnect)) {
      events(window, "event:preview", "x".repeat(500), "&lt;script&gt;");
      assertThat(body(window)).doesNotContain("<script>", "x".repeat(501), "\\\"answer\\\"");
    }
    run.complete(ANSWER, thread);
    final Conversation chat = finished();
    assertThat(chat.turns().getLast().answer()).startsWith("**Read**");
    assertThat(manager.list(board).getFirst().answers()).containsExactly(
        chat.turns().getLast().message().id());
    for (final MvcResult window : List.of(first, second, reconnect)) {
      events(window, "\"status\":\"COMPLETED\"", "<strong>Read</strong>");
      final String event = window == second ? "event:transcript" : "event:conversation";
      assertThat(body(window).substring(body(window).lastIndexOf(event)))
          .doesNotContain("First").contains("Checking callers", "\"percent\":65");
      final InvestigationView.Snapshot completed = snapshot(view, chat);
      assertThat(completed.progress().message()).isEmpty();
      assertThat(completed.progress().percent()).isNull();
      window.getRequest().getAsyncContext().complete();
    }
  }

  private MockHttpServletRequestBuilder steer(String revision, UUID id, String text) {
    return local("steer", revision).param("submission", id.toString()).param("text", text);
  }

  @Test
  void deliversFilesAndTextToOneAttemptAndRestoresHistory(@Autowired MockMvc mvc,
      @Autowired BoardBaseService boards) throws Exception {
    room.send(room.read().revision(), Kind.CHAT, "Check filters", List.of(), Optional.empty());
    final Pending run = pending.poll(5, TimeUnit.SECONDS);
    final String revision = room.read().revision();
    final List<String> inputs = new ArrayList<>();
    final HarnessRequest.ResponseText listener = run.request().responseText().orElseThrow();
    listener.steering((input, receipt) -> {
      inputs.add(input);
      receipt.accept(Delivery.ACCEPTED);
    });
    final UUID submission = UUID.randomUUID();
    final UUID file = UUID.randomUUID();
    final String reference = "${attachment:" + file + "}";
    final String correction = "Check saved selections instead";
    mvc.perform(steer(revision, submission, correction)).andExpect(status().isAccepted());
    mvc.perform(steer(revision, submission, correction)).andExpect(status().isConflict());
    mvc.perform(steer(revision, UUID.randomUUID(), reference)).andExpect(status().isBadRequest());
    listener.reply("I will check saved selections.");
    run.request().progress().accept(new HarnessProgress(OptionalInt.of(41), "Checking storage"));
    run.request().progress().accept(new HarnessProgress(OptionalInt.of(42), "token=private"));
    listener.reply("Bearer private");
    for (final String text : List.of("", "See " + reference)) {
      final UUID upload = text.isEmpty() ? file : UUID.randomUUID();
      mvc.perform(multipart(path + "/steer").file(new MockMultipartFile("attachments",
          "note.txt", "text/plain", "evidence".getBytes(StandardCharsets.UTF_8))).session(session)
          .param("ticketToken", token).param("revision", revision).param("text", text)
          .param("submission", UUID.randomUUID().toString())
          .param("attachmentIds", upload.toString())).andExpect(status().isAccepted());
      final String data = inputs.getLast();
      final String location = new JsonMapper().readTree(data.substring(data.indexOf('{')))
          .path("attachments").get(0).path("path").asText();
      assertThat(run.request().workspace().getFileSystem().getPath(location))
          .hasContent("evidence");
    }
    assertThat(inputs).hasSize(3);
    assertThat(pending).isEmpty();
    assertThat(room.read().lastAnswer()).isEmpty();
    assertThat(body(mvc.perform(get(path + "/snapshot")).andReturn()))
        .containsSubsequence(correction, "I will check", "Checking storage", "note.txt")
        .doesNotContain("token=private", "Bearer private");
    run.complete(ANSWER, thread);
    final Conversation chat = finished();
    final InvestigationStore store = new InvestigationStore(boards.sourceCheckoutDirectory(board));
    final Conversation saved = store.read(chat.header().id());
    assertThat(saved.turns()).hasSize(1);
    assertThat(saved.files()).hasSize(2);
    assertThat(saved.turns().getFirst().answer()).startsWith("**Read**");
    mvc.perform(get(path + "/files/" + file)).andExpect(status().isOk())
        .andExpect(content().string("evidence"));
    mvc.perform(steer(revision, UUID.randomUUID(), "late")).andExpect(status().isConflict());
    room.send(chat.revision(), Kind.CHAT, "Continue with " + reference, List.of(),
        Optional.empty());
    final Pending next = pending.poll(5, TimeUnit.SECONDS);
    assertThat(next.request().prompt()).contains(correction, "I will check", "note.txt", reference)
        .doesNotContain("Checking storage");
    next.complete(ANSWER, thread);
    room.send(finished().revision(), Kind.SINGLE, "Draft", List.of(), Optional.empty());
    final Pending draft = pending.poll(5, TimeUnit.SECONDS);
    assertThat(draft.request().prompt()).contains(correction, "note.txt", file.toString());
    mvc.perform(steer(room.read().revision(), UUID.randomUUID(), "new"))
        .andExpect(status().isConflict());
    room.stop(room.read().revision());
    finished();
  }

  @Test
  void isolatesConcurrentDiscussionsAndClosesOutstandingReceipts(@Autowired MockMvc mvc,
      @Autowired InvestigationManager manager) throws Exception {
    final InvestigationRoom other = manager.room(board, manager.create(board, "Other").id());
    room.send(room.read().revision(), Kind.CHAT, "First", List.of(), Optional.empty());
    final Pending first = pending.poll(5, TimeUnit.SECONDS);
    other.send(other.read().revision(), Kind.CHAT, "Second", List.of(), Optional.empty());
    final Pending second = pending.poll(5, TimeUnit.SECONDS);
    final String revision = room.read().revision();
    final CompletableFuture<Runnable> acknowledgement = new CompletableFuture<>();
    first.request().responseText().orElseThrow().steering((input, receipt) ->
        acknowledgement.complete(() -> receipt.accept(Delivery.ACCEPTED)));
    second.request().responseText().orElseThrow().steering((input, receipt) ->
        receipt.accept(Delivery.ACCEPTED));
    try (final ExecutorService pool = Executors.newVirtualThreadPerTaskExecutor()) {
      mvc.perform(steer(other.read().revision(), UUID.randomUUID(), "wrong"))
          .andExpect(status().isConflict());
      final Future<Delivery> sending = pool.submit(() ->
          room.steer(revision, UUID.randomUUID(), "waiting", List.of()));
      final Runnable late = acknowledgement.get(5, TimeUnit.SECONDS);
      mvc.perform(steer(revision, UUID.randomUUID(), "overlap")).andExpect(status().isConflict());
      assertThat(other.steer(other.read().revision(), UUID.randomUUID(), "independent", List.of()))
          .isEqualTo(Delivery.ACCEPTED);
      room.stop(revision);
      assertThat(sending.get(5, TimeUnit.SECONDS)).isEqualTo(Delivery.UNCONFIRMED);
      late.run();
      assertThat(finished().turns().getFirst().live()).noneMatch(entry ->
          List.of("wrong", "waiting", "overlap", "independent").contains(entry.text()));
      assertThat(other.read().turns().getFirst().live().getLast().text()).isEqualTo("independent");
    } finally {
      first.complete(ANSWER, thread);
      second.complete(ANSWER, UUID.randomUUID());
      awaitIdle(other);
    }
  }

  @Test
  void uncertainInputAndRetryNeverRedirectMessages(@Autowired MockMvc mvc) throws Exception {
    room.send(room.read().revision(), Kind.CHAT, "Investigate", List.of(), Optional.empty());
    final Pending first = pending.poll(5, TimeUnit.SECONDS);
    final String original = room.read().revision();
    final AtomicInteger sends = new AtomicInteger();
    final HarnessRequest.ResponseText listener = first.request().responseText().orElseThrow();
    listener.steering((input, receipt) -> {
      sends.incrementAndGet();
      receipt.accept(Delivery.UNCONFIRMED);
    });
    final UUID id = UUID.randomUUID();
    mvc.perform(steer(original, id, "maybe")).andExpect(status().isBadGateway());
    mvc.perform(steer(original, id, "maybe")).andExpect(status().isConflict());
    room.stop(original);
    room.retry(finished().revision());
    final Pending retry = pending.poll(5, TimeUnit.SECONDS);
    retry.request().responseText().orElseThrow().steering((input, receipt) -> {
      sends.incrementAndGet();
      receipt.accept(Delivery.UNSUPPORTED);
    });
    listener.reply("late");
    mvc.perform(steer(original, UUID.randomUUID(), "stale")).andExpect(status().isConflict());
    mvc.perform(steer(room.read().revision(), UUID.randomUUID(), "unsupported"))
        .andExpect(status().is(422));
    assertThat(sends.get()).isEqualTo(2);
    assertThat(retry.request().prompt()).doesNotContain("maybe", "stale");
    retry.complete(ANSWER, thread);
    assertThat(finished().turns().getFirst().live()).noneMatch(entry ->
        List.of("maybe", "late", "stale", "unsupported").contains(entry.text()));
  }

  @Test
  void roundsInvestigationEstimatesToCents(@Autowired InvestigationView view) throws Exception {
    final EngineChoice engine = new EngineChoice("fixture", new AIModel("chat"), null);
    when(harness.cost(engine)).thenReturn(Optional.of(TokenCost.perMillion(
        BigDecimal.TEN, BigDecimal.ZERO, BigDecimal.ZERO)));
    room.send(room.read().revision(), Kind.CHAT, "Question", List.of(), Optional.of(engine));
    final Pending run = pending.poll(5, TimeUnit.SECONDS);
    final TokenUsage usage = new TokenUsage(500, OptionalLong.empty(), 0);
    run.completion().complete(new HarnessResult(ANSWER, Optional.of(engine), Optional.of(usage),
        Optional.of(thread)));
    assertThat(snapshot(view, finished()).history().getFirst().metrics())
        .endsWith("500 tokens · ~$0.01");
  }

  @Test
  void rendersTablesInLiveAndCompletedAnswers(@Autowired InvestigationView view) throws Exception {
    final String table = """
        | File | Result |
        | --- | --- |
        | [App](repo:src/App.java#L12) | **Pass** |
        | <script> | ![image](https://example.org/test) |
        """.strip();
    final String reply = "{\"answer\":\"" + table.replace("\n", "\\n") + "\"}";
    room.send(room.read().revision(), Kind.CHAT, "Compare files", List.of(), Optional.empty());
    final Pending run = pending.poll(5, TimeUnit.SECONDS);
    run.append(reply);
    final String preview = view.preview(room.await(-1, -1).preview()).html();
    run.complete(reply, thread);
    final InvestigationView.Message message = snapshot(view, finished()).history().getFirst();

    for (final String html : List.of(preview, message.html())) {
      assertThat(html).contains("<table>", "<th>File</th>", "<td><strong>Pass</strong></td>",
          "&lt;script&gt;", "</table>").doesNotContain("<script>", "<img", "example.org");
    }
    assertThat(message.html())
        .contains("github.com/owner/project/blob/" + FIRST + "/src/App.java#L12");
    assertThat(message.answer()).isEqualTo(table);
  }

  @Test
  void stopRetryAndInvalidResponseDiscardPreviewsAndIgnoreOldCallbacks() throws Exception {
    room.send(room.read().revision(), Kind.CHAT, "original", List.of(), Optional.empty());
    final Pending old = pending.poll(5, TimeUnit.SECONDS);
    old.request().progress().accept(new HarnessProgress(OptionalInt.of(55), "Reading"));
    old.append("{\"answer\":\"stale");
    final InvestigationRoom.Preview previous = room.await(-1, -1).preview();
    assertThat(previous.answer()).isEqualTo("stale");
    room.stop(room.read().revision());
    final Conversation stopped = finished();
    assertThat(stopped.lastAnswer()).isEmpty();
    assertThat(room.await(-1, -1).preview().answer()).isEmpty();
    room.retry(stopped.revision());
    final Pending retry = pending.poll(5, TimeUnit.SECONDS);
    retry.request().responseText().orElseThrow().append("earlier", "{\"answer\":\"other");
    retry.append("{\"answer\":\"new");
    old.append(" leak");
    old.request().progress().accept(new HarnessProgress(OptionalInt.of(80), "too late"));
    final InvestigationRoom.Signal signal = room.await(-1, -1);
    assertThat(signal.preview().attempt()).isNotEqualTo(previous.attempt());
    assertThat(signal.progress().message()).doesNotContain("too late");
    assertThat(signal.progress().percent()).isEmpty();
    assertThat(signal.preview().answer()).isEqualTo("new");
    retry.complete("{\"answer\":\"new\", \"extra\":true}", thread);
    final Conversation invalid = finished();
    assertThat(invalid.lastAnswer()).isEmpty();
    assertThat(invalid.turns()).hasSize(1);
    assertThat(invalid.turns().getFirst().text()).isEqualTo("original");
    assertThat(invalid.turns().getFirst().attempts()).hasSize(2).allSatisfy(attempt ->
        assertThat(attempt.preparation().orElseThrow().milliseconds())
            .containsKeys(Preparation.Phase.FETCH, Preparation.Phase.CAPACITY,
                Preparation.Phase.INVOCATION));
    assertThat(invalid.turns().getFirst().attempts()).extracting(ExchangeDbo::status)
        .containsExactly(Status.STOPPED, Status.FAILED);
    assertThat(invalid.turns().getFirst().attempt().status()).isEqualTo(Status.FAILED);
    assertThat(room.await(-1, -1).preview().answer()).isEmpty();
  }

  @Test
  void timeoutCancelsAndDoesNotAdvanceConversation() throws Exception {
    when(harness.runTimeout()).thenReturn(Duration.ofMillis(300));
    room.send(room.read().revision(), Kind.CHAT, "timeout", List.of(), Optional.empty());
    final Pending run = pending.poll(5, TimeUnit.SECONDS);
    run.append("{\"answer\":\"partial");
    final Conversation failed = finished();
    assertThat(run.completion().isCancelled()).isTrue();
    assertThat(failed.lastAnswer()).isEmpty();
    assertThat(room.await(-1, -1).preview().answer()).isEmpty();
  }

  private static void events(MvcResult result, String... expected) {
    await().pollDelay(Duration.ZERO)
        .untilAsserted(() -> assertThat(body(result)).contains(expected));
  }

  private static String body(MvcResult result) {
    return new String(result.getResponse().getContentAsByteArray(), StandardCharsets.UTF_8);
  }

  private record Pending(HarnessRequest request, CompletableFuture<HarnessResult> completion)
      implements HarnessRun {
    void append(String text) {
      request.responseText().orElseThrow().append("message", text);
    }

    void complete(String text, UUID thread) {
      complete(text, thread, Optional.empty());
    }

    void complete(String text, UUID thread, Optional<ContextUsage> context) {
      completion.complete(new HarnessResult(text, Optional.of(request.choice()), Optional.empty(),
          Optional.of(thread), context));
    }

    @Override
    public void cancel() {
      completion.cancel(false);
    }
  }

  private InvestigationView.Snapshot snapshot(InvestigationView view, Conversation chat)
      throws Exception {
    final InvestigationRoom.Signal signal = room.await(-1, -1);
    return view.snapshot(board, chat, signal.progress(), signal.preview());
  }

  @Test
  @DirtiesContext
  void managedRestartAcceptsMessagesUntilTheLastWorkerDetaches(
      @Autowired MockMvc mvc, @Autowired RestartAdmission admission) throws Exception {
    try (final Permit first = admission.worker().orElseThrow();
         final Permit second = admission.worker().orElseThrow()) {
      admission.beginPreparation();
      mvc.perform(get("/restart/session").session(session))
          .andExpect(jsonPath("$.status.phase").value("TICKETS"))
          .andExpect(jsonPath("$.status.aiPaused").value(false));
      mvc.perform(get(path)).andExpect(status().isOk())
          .andExpect(content().string(containsString("data-ai-paused=\"false\"")))
          .andExpect(content().string(org.hamcrest.Matchers.not(containsString("Restart pending"))))
          .andExpect(content().string(org.hamcrest.Matchers.not(containsString(
              "Eligible Codex runs continue through handover"))));
      mvc.perform(post(path + "/messages").session(session).header("X-Canai-Token", token)
          .param("revision", room.read().revision()).param("text", "Finish this"))
          .andExpect(status().isAccepted());
    }
    final Pending run = pending.poll(5, TimeUnit.SECONDS);
    assertThat(run).isNotNull();
    try {
      mvc.perform(get("/restart/status")).andExpect(jsonPath("$.status.phase").value("AI"))
          .andExpect(jsonPath("$.heading").value(""))
          .andExpect(jsonPath("$.detail").value(""))
          .andExpect(jsonPath("$.status.aiPaused").value(true));
      mvc.perform(post(path + "/messages").session(session).header("X-Canai-Token", token)
          .param("revision", room.read().revision()).param("text", "Too late"))
          .andExpect(status().isServiceUnavailable())
          .andExpect(header().string("X-Canai-Restart", "AI"));
    } finally {
      run.complete(ANSWER, thread);
    }
    admission.awaitPrepared();
    assertThat(room.read().turns()).hasSize(1);
    assertThat(room.read().lastAnswer().orElseThrow().thread()).contains(thread);
    mvc.perform(get("/restart/status")).andExpect(jsonPath("$.status.aiPaused").value(false));
  }

  @Test
  @DirtiesContext
  void pendingRestartWaitsForAnAcceptedMessageAndFreezesOnlyAfterRecordingIt(
      @Autowired MockMvc mvc, @Autowired RestartAdmission admission, @Autowired WorkDrain drain)
      throws Exception {
    final Permit worker = admission.worker().orElseThrow();
    final String tickets = "/r/" + board.id() + "/tickets";
    admission.request();
    mvc.perform(get(path)).andExpect(status().isOk())
        .andExpect(content().string(containsString("data-ai-paused=\"false\"")))
        .andExpect(content().string(containsString("Waiting for 1 running ticket")));
    mvc.perform(post(path + "/messages").session(session).param("ticketToken", token)
        .param("revision", "stale")).andExpect(status().isConflict());
    assertThat(admission.status().operations()).isEmpty();
    mvc.perform(post(path + "/messages").session(session).param("ticketToken", token)
        .param("revision", room.read().revision()).param("text", "Finish this"))
        .andExpect(status().isAccepted());
    worker.close();
    final Pending run = pending.poll(5, TimeUnit.SECONDS);
    assertThat(run).isNotNull();
    try (final ExecutorService threads = Executors.newVirtualThreadPerTaskExecutor()) {
      final Future<?> drained = threads.submit(() -> {
        drain.drain();
        return null;
      });
      try {
        final String detail = "Finishing 1 investigation message on Investigation test. "
            + "New AI requests are paused. New tickets will start after restart.";
        mvc.perform(get(path)).andExpect(status().isOk())
            .andExpect(content().string(containsString(detail)));
        mvc.perform(get("/restart/status")).andExpect(header().string("Cache-Control", "no-store"))
            .andExpect(jsonPath("$.detail").value(detail))
            .andExpect(jsonPath("$.status.pendingOperations").doesNotExist())
            .andExpect(jsonPath("$.status.phase").value("AI"))
            .andExpect(jsonPath("$.status.aiPaused").value(true))
            .andExpect(jsonPath("$.status.operations.INVESTIGATION").value(1));
        for (final String action : List.of("messages", "retry", "messages")) {
          mvc.perform(post(path + "/" + action).session(session).param("ticketToken", token)
              .param("revision", room.read().revision()).param("kind", "BREAKDOWN"))
              .andExpect(status().isServiceUnavailable())
              .andExpect(content().string(containsString("Restart pending")));
        }
        mvc.perform(post(tickets + "/rewrite").session(session).param("ticketToken", token)
            .accept(MediaType.APPLICATION_NDJSON)).andExpect(status().isServiceUnavailable())
            .andExpect(content().contentTypeCompatibleWith(MediaType.TEXT_PLAIN));
        mvc.perform(post("/settings/pricing/suggest").session(session).param("settingsToken", token)
            .param("harness", "fixture").param("model", "model"))
            .andExpect(status().isServiceUnavailable());
        mvc.perform(post("/r/" + board.id() + "/investigations").session(session)
            .param("ticketToken", token).header("X-Canai-Form", "1"))
            .andExpect(status().isNoContent()).andExpect(header().exists("X-Canai-Location"));
        assertThat(drained.isDone()).isFalse();
      } finally {
        run.complete(ANSWER, thread);
      }
      drained.get(5, TimeUnit.SECONDS);
    }
    assertThat(room.read().turns()).hasSize(1);
    assertThat(room.read().lastAnswer().orElseThrow().thread()).contains(thread);
    mvc.perform(post(path + "/update")).andExpect(status().isServiceUnavailable())
        .andExpect(header().string("X-Canai-Restart", "RESTARTING"));
    mvc.perform(get(path)).andExpect(status().isOk())
        .andExpect(content().string(containsString("Canai is restarting")));
  }

  @Test
  void automaticPlanAuthorizesOnlyItsOwnBatchAndKeepsChatIndependent(@Autowired MockMvc mvc,
      @Autowired BoardMcpAccess access, @Autowired BoardTicketManager tickets,
      @Autowired UsageHistory usage, @Autowired TicketTemplates templates) throws Exception {
    final long started = System.currentTimeMillis();
    final TicketId foundation = prerequisite(tickets);
    question(mvc, "Model a forest. Terrain must wait for " + foundation);
    final TicketTemplateDbo fields = TicketTemplateDbo.builder().id(UUID.randomUUID())
        .revision(UUID.randomUUID()).name("Forest").description("Preserve native habitat.")
        .goals(1).categories(0).ticketType(TicketType.IMPLEMENTATION).build();
    templates.save(board, new TicketTemplate(fields, List.of("Habitat survives"), List.of()),
        Optional.empty());
    when(harness.supportsBoardMcp()).thenReturn(true);
    when(harness.name()).thenReturn("Local engine");
    when(harnesses.modelsByHarness()).thenReturn(Map.of("fixture",
        List.of(new AIModel("planner"), new AIModel("coder"))));
    access.listening(8081);
    final String page = body(mvc.perform(get(path)).andExpect(status().isOk()).andReturn());
    assertThat(page).contains("Automatically register generated tickets", "Maximum tickets",
        "Design engine", "Implementation engine", "Skip design stage", "AI tests");
    mvc.perform(multipart(path + "/messages").session(session).param("ticketToken", token)
        .param("revision", room.read().revision()).param("interview", "BREAKDOWN")
        .param("template", fields.id().toString())
        .param("text", "Native species").param("automatic", "on").param("maximum", "3")
        .param("skipDesign", "on").param("designEngine.harness", "fixture")
        .param("designEngine.model", "planner").param("designEngine.effort", "HIGH")
        .param("implementationEngine.harness", "fixture")
        .param("implementationEngine.model", "coder")).andExpect(status().isAccepted());
    final Pending assessment = pending.poll(5, TimeUnit.SECONDS);
    assertThat(assessment.request().prompt()).contains("Preserve native habitat.");
    templates.delete(board, fields.id(), fields.revision());
    final McpConnection ordinary = assessment.request().mcp().orElseThrow();
    assertThat(batchCall(mvc, ordinary.token())).contains("error");
    assessment.complete("""
        {"answer":"Native species.","questions":["Which trees?"]}
        """, thread);
    finished();
    interview(mvc, "REPLY", "Birch and pine").complete("""
        {"answer":"Clear","questions":[]}
        """, thread);
    final Pending plan = pending.poll(5, TimeUnit.SECONDS);
    assertThat(plan.request().prompt()).contains("backlog-plan-v1", "Native species",
        "Birch and pine", "assignments", "dependsOnTicketIds", "estimate")
        .doesNotContain("propose_backlog_plan", "Estimated tickets:");
    final String scope = """
        {"objective":"Native trees","consequences":"Adds three unready tickets.","maximum":3,
        "create":["IMPLEMENTATION"],"targets":[],"priorities":[],
        "categories":[],"dependencies":[],
         "assignments":[{"number":1,"title":"Terrain","dependsOnTicketIds":["%s"]}]}
        """.formatted(foundation);
    plan.complete(planReply(scope, "Prepare terrain, then add birch and pine.", 3),
        UUID.randomUUID());
    final Conversation chat = finished();
    final UUID turn = chat.latest().orElseThrow().message().id();
    final String operation = path + "/creation/" + turn;
    mvc.perform(get(operation)).andExpect(jsonPath("$.status").value("PLAN"))
        .andExpect(jsonPath("$.estimate").value(3));
    assertThat(pending).isEmpty();
    assertThat(tickets.forBoard(board).tickets().listActive()).hasSize(1);
    assertThat(chat.latest().orElseThrow().assignments().getFirst().dependsOnTicketIds())
        .containsExactly(foundation);
    control(mvc, turn, "APPROVE");
    final Pending first = pending.poll(5, TimeUnit.SECONDS);
    final McpConnection writer = first.request().mcp().orElseThrow();
    assertThat(first.request().access()).isEqualTo(HarnessRequest.Access.READ_ONLY);
    assertThat(first.request().prompt()).contains("Native species", "Prepare terrain",
        "dependsOnTicketIds", foundation.value(), "across this entire order");
    assertThat(access.authorize("another", "Bearer " + writer.token())).isEmpty();
    try (final McpConnection unrelated = access.connectWrite(board, Optional.empty(),
        UUID.randomUUID(), Duration.ofMinutes(1), true).orElseThrow()) {
      assertThat(batchCall(mvc, unrelated.token())).contains("error");
    }
    assertThat(batchCall(mvc, access.issue(board.id()))).contains("error");
    assertThat(batchCall(mvc, writer.token())).contains("error");
    assertThat(tool(first.request(), "inspect_creation", "{\"first\":1}"))
        .contains("remainingLimit");
    assertThat(first.request().prompt()).contains("creation-batch-v1")
        .doesNotContain("submit_ticket_batch");
    first.complete(batchReply(), UUID.randomUUID());
    awaitStatus(turn, "PAUSED");
    assertThat(tickets.forBoard(board).tickets().listActive()).hasSize(1);
    control(mvc, turn, "RESUME");
    pending.poll(5, TimeUnit.SECONDS).complete(batchReply(foundation), UUID.randomUUID());
    final Pending interrupted = pending.poll(5, TimeUnit.SECONDS);
    assertThat(interrupted.request().prompt()).contains("Add trees", "Terrain", "from 2");
    control(mvc, turn, "PAUSE");
    interrupted.complete("Done", UUID.randomUUID());
    awaitStatus(turn, "PAUSED");
    assertThat(access.authorize(board.id(), "Bearer " + writer.token())).isEmpty();
    await().untilAsserted(() -> assertThat(usage.details(board.id(), started,
        System.currentTimeMillis() + 1, Map.of("Work type", "INVESTIGATION_TO_TICKETS")))
        .anySatisfy(item -> assertThat(item.usage().internal())
            .containsEntry("inspect_creation", 1L)));
    mvc.perform(get(operation)).andExpect(jsonPath("$.registered").value(1))
        .andExpect(jsonPath("$.remaining").value("Add trees"));
    final TicketGitRepoStorage repository = tickets.forBoard(board);
    final TicketId id = repository.tickets().listActive().stream().map(item -> item.id())
        .filter(key -> !key.equals(foundation)).findFirst().orElseThrow();
    assertThat(repository.dependencies().list(id)).containsExactly(foundation);
    final TicketDbo ticket = repository.tickets().find(id).orElseThrow();
    assertThat(ticket.ready()).isFalse();
    assertThat(ticket.skipDesign()).isTrue();
    assertThat(ticket.aiTests()).isFalse();
    assertThat(ticket.type()).isEqualTo(TicketType.IMPLEMENTATION);
    assertThat(repository.description(id)).contains("Preserve native habitat.");
    assertThat(repository.children(id).goals()).extracting(goal -> goal.text())
        .containsExactly("Habitat survives", "Trees fit");
    assertThat(ticket.suggestedDesignEngine().mode().modelName()).isEqualTo("planner");
    assertThat(ticket.suggestedImplementationEngine().mode().modelName()).isEqualTo("coder");
    repository.tickets().createTicket(TicketDraft.builder()
        .title("Outside order").text("Unrelated").branchSuffix("").priority(TicketPriority.HIGH)
        .designEngine(ticket.suggestedDesignEngine())
        .implementationEngine(ticket.suggestedImplementationEngine()).build());
    final String home = "/r/" + board.id() + "/";
    assertThat(body(mvc.perform(get(home)).andReturn())).contains("Outside order", "Terrain");
    assertThat(body(mvc.perform(get(home).param("creation", turn.toString())).andReturn()))
        .contains("Terrain").doesNotContain("Outside order");
    control(mvc, turn, "RESUME");
    final Pending second = pending.poll(5, TimeUnit.SECONDS);
    assertThat(second.request().prompt()).contains("Add trees", "from 2");
    final String tokenForBatch = second.request().mcp().orElseThrow().token();
    assertThat(creationCall(mvc, tokenForBatch, """
        {"jsonrpc":"2.0","id":2,"method":"tools/call","params":{"name":"inspect_creation",
         "arguments":{"first":1}}}
        """)).contains(id.value(), "Terrain", "Add trees");
    mvc.perform(get(path)).andExpect(status().isOk());
    mvc.perform(get(path + "/snapshot")).andExpect(jsonPath("$.history[2].proposals").isEmpty());
    mvc.perform(post(path + "/messages").session(session).param("ticketToken", token)
        .param("revision", room.read().revision()).param("text", "What about moss?"))
        .andExpect(status().isAccepted());
    control(mvc, turn, "STOP");
    awaitStatus(turn, "STOPPED");
    assertThat(access.authorize(board.id(),
        "Bearer " + second.request().mcp().orElseThrow().token())).isEmpty();
    final Pending discussion = pending.poll(5, TimeUnit.SECONDS);
    assertThat(discussion.request().prompt()).contains("What about moss?");
    discussion.complete(ANSWER, thread);
    assertThat(finished().turns().getLast().answer()).contains("Read");
    assertThat(room.progress(turn).registered()).isOne();
  }

  @Test
  void featureTemplateUsesPerDraftValuesWithoutPlaceholderInterview(@Autowired MockMvc mvc,
      @Autowired TicketTemplates templates, @Autowired BoardTicketManager boards) throws Exception {
    final TicketTemplateDbo fields = TicketTemplateDbo.builder().id(UUID.randomUUID())
        .revision(UUID.randomUUID()).name("View check").ticketType(TicketType.TEST_FEATURE)
        .title("Test ${url}").description("View at ${url}").goals(1).build();
    templates.save(board, new TicketTemplate(fields, List.of("Open ${url}"), List.of()),
        Optional.empty());
    final Conversation prior = completedChat("Check the settings and help views");
    mvc.perform(multipart(path + "/messages").session(session).param("ticketToken", token)
        .param("revision", prior.revision()).param("kind", "BREAKDOWN")
        .param("designEngine.harness", "fixture").param("implementationEngine.harness", "fixture")
        .param("template", fields.id().toString())).andExpect(status().isAccepted());
    final Pending fork = pending.poll(5, TimeUnit.SECONDS);
    assertThat(fork.request().prompt()).contains("Never ask the user for placeholder values",
        "View at ${url}", "templateValues", "ticket-drafts-v1");
    assertThat(fork.request().prompt()).doesNotContain("stage_ticket_drafts");
    final String proposal = """
        {"title":"Test ${url}","text":"Check navigation.","templateValues":{"url":"%s"},
         "designEngine":{"harness":"fixture","model":null,"effort":null},
         "implementationEngine":{"harness":"fixture","model":null,"effort":null},
         "categories":[],"attachmentIds":[],"dependsOn":[],"dependsOnTicketIds":[],
         "proposedTestableGoals":["Open ${url}"]}
        """;
    submitDrafts(fork, "{\"tickets\":[" + proposal.formatted("/settings") + ","
        + proposal.formatted("/help") + "]}");
    final Conversation chat = finished();
    final Conversation.Turn turn = chat.latest().orElseThrow();
    assertThat(chat.interview()).isEmpty();
    assertThat(turn.proposal(1).title()).isEqualTo("Test /settings");
    assertThat(turn.proposal(2).title()).isEqualTo("Test /help");
    final List<TicketId> ids = room.promote(chat.revision(), turn.message().id(), List.of(
        PromotionPlan.suggested(turn, 1, false, false, false, List.of()),
        PromotionPlan.suggested(turn, 2, false, false, false, List.of())), "Reviewer");
    final TicketGitRepoStorage store = boards.forBoard(board);
    assertThat(ids).hasSize(2);
    for (final TicketId id : ids) {
      final String url = id.equals(ids.getFirst()) ? "/settings" : "/help";
      assertThat(store.metadata(id).type()).isEqualTo(TicketType.TEST_FEATURE);
      assertThat(store.description(id)).containsOnlyOnce("View at " + url);
      assertThat(store.children(id).goals()).extracting(goal -> goal.text())
          .containsExactly("Open " + url);
    }
  }

  @Test
  void singleYoloTemplateNeverGrantsPermission(@Autowired MockMvc mvc,
      @Autowired TicketTemplates templates, @Autowired BoardSettingsManager settings,
      @Autowired BoardTicketManager boards) throws Exception {
    settings.saveYolo(board, true, false);
    when(harnesses.find("codex")).thenReturn(Optional.of(harness));
    final TicketTemplateDbo fields = TicketTemplateDbo.builder().id(UUID.randomUUID())
        .revision(UUID.randomUUID()).name("Server").ticketType(TicketType.YOLO)
        .implementationEngine(new EngineChoice("codex", null, null)).ready(true).build();
    templates.save(board, new TicketTemplate(fields, List.of(), List.of()), Optional.empty());
    final String page = body(mvc.perform(get(path)).andExpect(status().isOk()).andReturn());
    assertThat(page).contains("data-type=\"YOLO\"", "for=\"order-template\"",
            "name=\"template\" id=\"order-template\"", "No template",
            "Each attempt requires separate human authorization.")
        .containsPattern("id=\"order-yolo-warning\"[^>]*\\bhidden\\b");
    final Conversation prior = completedChat("Server work");
    mvc.perform(multipart(path + "/messages").session(session).param("ticketToken", token)
        .param("revision", prior.revision()).param("interview", "SINGLE")
        .param("designEngine.harness", "fixture").param("template", fields.id().toString())
        .param("ready", "true")).andExpect(status().isAccepted());
    pending.poll(5, TimeUnit.SECONDS).complete("""
        {"answer":"Access discussed.","questions":[]}
        """, thread);
    submitDrafts(pending.poll(5, TimeUnit.SECONDS), """
        {"tickets":[{"title":"Inspect","text":"Inspect server.",
         "designEngine":{"harness":"fixture","model":null,"effort":null},
         "implementationEngine":{"harness":"fixture","model":null,"effort":null},
         "categories":[],"attachmentIds":[],"dependsOn":[],"dependsOnTicketIds":[],
         "proposedTestableGoals":["Report"],
         "work":{"type":"IMPLEMENTATION","scope":"","resource":""}}]}
        """);
    final Conversation chat = finished();
    final Conversation.Turn turn = chat.latest().orElseThrow();
    assertThat(turn.message().order().orElseThrow().ready()).isFalse();
    assertThat(turn.proposal(1).work().type()).isEqualTo(TicketType.YOLO);
    final Selection selection = PromotionPlan.suggested(turn, 1, true, true, true, List.of());
    final TicketId id = room.promote(chat.revision(), turn.message().id(), List.of(selection),
        "Reviewer").getFirst();
    final TicketGitRepoStorage store = boards.forBoard(board);
    assertThat(store.metadata(id).type()).isEqualTo(TicketType.YOLO);
    assertThat(store.metadata(id).ready()).isFalse();
  }

  @Test
  void breakdownWithoutTemplateKeepsIndependentTypeChoices(@Autowired MockMvc mvc,
      @Autowired BoardTicketManager boards) throws Exception {
    final TicketAttachmentUpload file = new TicketAttachmentUpload("test.csv", "text/csv",
        () -> new ByteArrayInputStream(new byte[0]));
    room.send(room.read().revision(), Kind.CHAT, "Export rows", List.of(file), Optional.empty());
    pending.poll(5, TimeUnit.SECONDS).complete(ANSWER, thread);
    mvc.perform(multipart(path + "/messages").session(session).param("ticketToken", token)
        .param("revision", finished().revision()).param("kind", "BREAKDOWN")
        .param("designEngine.harness", "fixture").param("implementationEngine.harness", "fixture"))
        .andExpect(status().isAccepted());
    submitDrafts(pending.poll(5, TimeUnit.SECONDS), exportProposals(file.id())
        .replace("\"title\":\"Add export action\"", """
            "work":{"type":"TEST_FEATURE","scope":"","resource":""},
            "title":"Check export action"
            """));
    final Conversation chat = finished();
    final Conversation.Turn turn = chat.latest().orElseThrow();
    final Selection selection = PromotionPlan.suggested(turn, 2, true, false, true, List.of(1));
    final List<TicketId> ids = room.promote(chat.revision(), turn.message().id(),
        List.of(selection), "Reviewer");
    final TicketGitRepoStorage store = boards.forBoard(board);
    assertThat(store.metadata(ids.getFirst()).type()).isEqualTo(TicketType.IMPLEMENTATION);
    assertThat(store.metadata(ids.getLast()).type()).isEqualTo(TicketType.TEST_FEATURE);
    assertThat(store.metadata(ids.getLast()).aiTests()).isFalse();
    assertThat(store.metadata(ids.getLast()).skipDesign()).isFalse();
  }

  @Test
  void fillsTemplatePerViewWithoutAPlaceholderInterview(@Autowired MockMvc mvc,
      @Autowired TicketTemplates templates) throws Exception {
    final TicketTemplateDbo fields = TicketTemplateDbo.builder().id(UUID.randomUUID())
        .revision(UUID.randomUUID()).name("Views").title("Export at ${url}")
        .description("In view at ${url} [${detail}]").goals(1).build();
    templates.save(board, new TicketTemplate(fields, List.of("Reload ${url}"), List.of()),
        Optional.empty());
    final Conversation prior = completedChat("Export CSV from /settings and /reports");
    mvc.perform(multipart(path + "/messages").session(session).param("ticketToken", token)
        .param("revision", prior.revision()).param("interview", "BREAKDOWN")
        .param("template", fields.id().toString()).param("designEngine.harness", "fixture")
        .param("implementationEngine.harness", "fixture"))
        .andExpect(status().isAccepted());
    final Pending interview = pending.poll(5, TimeUnit.SECONDS);
    assertThat(interview.request().prompt()).contains("Never ask the user for placeholder values");
    interview.complete("""
        {"answer":"Clear","questions":[]}
        """, thread);
    final Pending draft = pending.poll(5, TimeUnit.SECONDS);
    assertThat(draft.request().prompt()).contains("Export at ${url}", "In view at ${url}",
        "Reload ${url}", "from each ticket's context", "templateValues", "empty string");
    templates.delete(board, fields.id(), fields.revision());
    submitDrafts(draft, exportProposals(UUID.randomUUID())
        .replaceFirst("\"attachmentIds\":\\[[^]]+]", "\"attachmentIds\":[]")
        .replace("\"Export CSV\"", """
            "Export at ${url}","templateValues":{"url":"/settings","detail":""}
            """)
        .replace("\"Add export action\"", """
            "Export at /reports","templateValues":{"url":"/reports","detail":"CSV"}
            """));
    final Conversation chat = finished();
    final Conversation.Turn turn = chat.latest().orElseThrow();
    assertThat(turn.proposal(1).title()).isEqualTo("Export at /settings");
    assertThat(turn.proposal(1).text()).containsOnlyOnce("In view at /settings []");
    assertThat(turn.proposal(2).text()).containsOnlyOnce("In view at /reports [CSV]");
    assertThat(turn.proposal(1).proposedTestableGoals()).containsOnlyOnce("Reload /settings");
    assertThat(turn.proposal(2).proposedTestableGoals()).containsOnlyOnce("Reload /reports");
    assertThat(turn.proposals().toString()).doesNotContain("${url}", "${detail}");
    for (int number = 1; number <= 2; number++) {
      final String url = number == 1 ? "/settings" : "/reports";
      final String editor = body(mvc.perform(get("/r/" + board.id() + "/tickets/new")
          .param("investigation", chat.header().id().toString())
          .param("turn", turn.message().id().toString()).param("proposal", "" + number)
          .param("revision", chat.revision())).andExpect(status().isOk()).andReturn());
      assertThat(editor).contains("Export at " + url, "In view at " + url, "Reload " + url)
          .doesNotContain("${url}", "Fill ticket template");
    }
  }

  @Test
  void templateInterviewPreservesExpertiseAndTypedPrerequisites(@Autowired MockMvc mvc,
      @Autowired TicketTemplates templates, @Autowired BoardMemoryManager memories,
      @Autowired BoardTicketManager boards, @Autowired BoardSettingsManager settings)
      throws Exception {
    final MemoryService catalog = memories.forBoard(board);
    for (final String name : List.of("Discussion", "Storage", "UI")) {
      catalog.createCategory(name);
    }
    settings.saveYolo(board, true, false);
    final EngineChoice coder = new EngineChoice("codex", new AIModel("custom"), AIEffort.HIGH);
    when(harnesses.find("codex")).thenReturn(Optional.of(harness));
    final TicketTemplateDbo fields = TicketTemplateDbo.builder().id(UUID.randomUUID())
        .revision(UUID.randomUUID()).name("Shared").title("Handle keyboard navigation")
        .description("Support high contrast.").goals(1).categories(1).priority(TicketPriority.HIGH)
        .implementationEngine(coder).skipDesign(false).aiTests(false).ready(true).build();
    templates.save(board, new TicketTemplate(fields, List.of("Focus is visible."),
        List.of("Storage")), Optional.empty());
    final TicketAttachmentUpload file = new TicketAttachmentUpload("test.csv", "text/csv",
        () -> new ByteArrayInputStream(new byte[0]));
    room.send(room.read().revision(), Kind.CHAT, "Export rows", List.of(file), Optional.empty());
    pending.poll(5, TimeUnit.SECONDS).complete(ANSWER, thread);
    mvc.perform(multipart(path + "/messages").session(session).param("ticketToken", token)
        .param("revision", finished().revision()).param("interview", "BREAKDOWN")
        .param("categories", "Discussion").param("template", fields.id().toString())
        .param("designEngine.harness", "fixture").param("aiTests", "true"))
        .andExpect(status().isAccepted());
    final Pending interview = pending.poll(5, TimeUnit.SECONDS);
    assertThat(interview.request().prompt()).contains("YOLO may be discussed",
        "Support high contrast.", "Focus is visible.");
    interview.complete("""
        {"answer":"Discussed access.","questions":[]}
        """, thread);
    final Pending fork = pending.poll(5, TimeUnit.SECONDS);
    assertThat(fork.request().prompt()).contains("Focus is visible.", "Discussion",
        "ticket-drafts-v1");
    submitDrafts(fork, exportProposals(file.id())
        .replace("\"title\":\"Export CSV\"", """
            "work":{"type":"MAINTENANCE","scope":"REPOSITORY","resource":"data.csv"},
            "title":"Export CSV"
            """)
        .replace("\"title\":\"Add export action\"", """
            "work":{"type":"YOLO","scope":"","resource":""},"title":"Add export action"
            """));
    final Conversation chat = finished();
    assertThat(chat.categories()).containsExactly("Discussion");
    final Conversation.Turn turn = chat.latest().orElseThrow();
    assertThat(turn.proposals()).hasSize(2).allSatisfy(proposal -> {
      assertThat(proposal.text()).contains("Support high contrast.", "Handle keyboard navigation");
      assertThat(proposal.proposedTestableGoals()).hasSize(2).contains("Focus is visible.");
      assertThat(proposal.implementationEngine().toChoice()).isEqualTo(coder);
    });
    assertThat(turn.proposal(1).categories()).containsExactly("Storage");
    assertThat(turn.proposal(2).categories()).containsExactly("Storage", "UI");
    assertThat(turn.message().order().orElseThrow().aiTests()).isFalse();
    final String url = "/r/" + board.id() + "/tickets/new";
    final String editor = body(mvc.perform(get(url).param("investigation", chat.header().id().toString())
        .param("turn", turn.message().id().toString()).param("proposal", "1")
        .param("revision", chat.revision())).andExpect(status().isOk()).andReturn());
    assertThat(editor).contains("data.csv", "Focus is visible.", "custom");
    final Selection selection = PromotionPlan.suggested(turn, 2, true, true, true, List.of(1));
    final List<TicketId> ids = room.promote(chat.revision(), turn.message().id(),
        List.of(selection), "Reviewer");
    final TicketGitRepoStorage store = boards.forBoard(board);
    assertThat(store.metadata(ids.getFirst()).type()).isEqualTo(TicketType.MAINTENANCE);
    assertThat(store.metadata(ids.getFirst()).maintenance().orElseThrow().resource())
        .isEqualTo("data.csv");
    assertThat(store.metadata(ids.getLast()).type()).isEqualTo(TicketType.YOLO);
    assertThat(store.metadata(ids.getLast()).ready()).isFalse();
    assertThat(store.dependencies().list(ids.getLast())).containsExactly(ids.getFirst());
  }

  @Test
  void reviewedOrderOverridesProposalEnginesAndIncludesPrerequisiteSettings(
      @Autowired MockMvc mvc, @Autowired BoardTicketManager tickets) throws Exception {
    final TicketAttachmentUpload file = new TicketAttachmentUpload("trees.txt", "text/plain",
        () -> new ByteArrayInputStream(new byte[0]));
    room.send(room.read().revision(), Kind.CHAT, "Trees", List.of(file), Optional.empty());
    pending.poll(5, TimeUnit.SECONDS).complete(ANSWER, thread);
    mvc.perform(multipart(path + "/messages").session(session).param("ticketToken", token)
        .param("revision", finished().revision()).param("kind", "BREAKDOWN")
        .param("skipDesign", "on").param("designEngine.harness", "fixture")
        .param("designEngine.model", "planner").param("implementationEngine.harness", "fixture")
        .param("implementationEngine.model", "coder")).andExpect(status().isAccepted());
    submitDrafts(pending.poll(5, TimeUnit.SECONDS), proposals(file.id(), false));
    final Conversation drafts = finished();
    final UUID turn = drafts.latest().orElseThrow().message().id();
    final TicketGitRepoStorage repository = tickets.forBoard(board);
    assertThat(repository.tickets().listActive()).isEmpty();
    mvc.perform(get(path + "/snapshot"))
        .andExpect(jsonPath("$.history[1].order.ready").value(false))
        .andExpect(jsonPath("$.history[1].proposals[0].designEngine.model").value("planner"));
    final String editor = body(mvc.perform(get("/r/" + board.id() + "/tickets/new")
        .param("investigation", drafts.header().id().toString()).param("turn", turn.toString())
        .param("proposal", "2").param("revision", drafts.revision()))
        .andExpect(status().isOk()).andReturn());
    assertThat(editor).contains("planner", "coder");
    final Selection edit = new Selection(2, "Revised", "New text", List.of(), List.of(),
        Set.of(), List.of(1), true, false, true);
    final List<TicketId> ids = room.promote(drafts.revision(), turn, List.of(edit), "Reviewer");
    assertThat(ids).hasSize(2).allSatisfy(id -> {
      assertThat(repository.metadata(id).suggestedDesignEngine().mode().modelName())
          .isEqualTo("planner");
      assertThat(repository.metadata(id).suggestedImplementationEngine().mode().modelName())
          .isEqualTo("coder");
    });
    assertThat(repository.metadata(ids.getFirst()).ready()).isFalse();
    assertThat(repository.metadata(ids.getFirst()).skipDesign()).isTrue();
    assertThat(repository.metadata(ids.getFirst()).aiTests()).isFalse();
    assertThat(repository.metadata(ids.getLast()).ready()).isTrue();
    assertThat(repository.metadata(ids.getLast()).title()).isEqualTo("Revised");
  }

  @Test
  void ordinaryChatStagesJustOneEditableBreakdown(@Autowired BoardTicketManager tickets)
      throws Exception {
    final Pending run = planning();
    final String drafts = proposals(UUID.randomUUID(), 2)
        .replaceAll("\"attachmentIds\":\\[\"[^\"]+\"\\]", "\"attachmentIds\":[]");
    final JsonMapper json = new JsonMapper();
    final ObjectNode mixed = (ObjectNode) json.readTree(draftAnswer(drafts));
    mixed.set("plan", json.readTree(planReply(priorityPlan(1), "Review", 0)).get("plan"));
    assertThat(replySchema(run).validate(mixed)).isNotEmpty();
    assertThat(room.read().latest().orElseThrow().proposals()).isEmpty();
    run.complete(draftAnswer(drafts), thread);
    final Conversation chat = finished();
    final Conversation.Turn turn = chat.latest().orElseThrow();
    assertThat(turn.proposals()).hasSize(2);
    final TicketGitRepoStorage store = tickets.forBoard(board);
    assertThat(store.tickets().listActive()).isEmpty();
    final Selection selection = PromotionPlan.suggested(turn, 2, false, false, true, List.of(1));
    room.promote(chat.revision(), turn.message().id(), List.of(selection), "Reviewer");
    assertThat(store.tickets().listActive()).hasSize(2);
  }

  private TicketDbo backlog(TicketGitRepoStorage store, String title) {
    final EngineChoice engine = new EngineChoice("fixture", null, null);
    return store.tickets().createTicket(new TicketDraft(title, "Description", TicketPriority.LOW,
        false, engine, engine));
  }

  private Pending planning() throws Exception {
    room.send(room.read().revision(), Kind.CHAT, "Reduce dependency bottlenecks", List.of(),
        Optional.empty());
    return pending.poll(5, TimeUnit.SECONDS);
  }

  private static String priorityPlan(int limit) {
    return """
        {"objective":"Unblock dependent work","consequences":"Promote prerequisites first.",
        "maximum":%d,"create":[],"targets":[],"priorities":["HIGH"],"categories":[],
        "dependencies":[],"assignments":[]}
        """.formatted(limit);
  }

  private static String edit(TicketId id) {
    return """
        {"ticket":"%s","priority":"HIGH","addCategories":[],"removeCategories":[],
         "addDependencies":[],"removeDependencies":[]}
        """.formatted(id);
  }

  private static String planReply(String fields, String answer, int estimate) throws IOException {
    final JsonMapper json = new JsonMapper();
    final ObjectNode scope = (ObjectNode) json.readTree(fields);
    final ObjectNode reply = json.createObjectNode().put("answer", answer);
    final ObjectNode plan = reply.putObject("plan").put("estimate", estimate);
    plan.set("assignments", scope.remove("assignments"));
    plan.set("scope", scope);
    return reply.toString();
  }

  @Test
  void structuredPlanRejectsInvalidAssignmentsAndRecordsTheApprovedScope(
      @Autowired BoardTicketManager tickets) throws Exception {
    final TicketId foundation = prerequisite(tickets);
    final Pending plan = planning();
    final String scope = """
        {"objective":"Native trees","consequences":"Adds three unready tickets.","maximum":3,
        "create":["IMPLEMENTATION"],"targets":[],"priorities":[],
        "categories":[],"dependencies":[],
         "assignments":[{"number":1,"title":"Terrain","dependsOnTicketIds":["%s"]}]}
        """.formatted(foundation);
    for (final String invalid : List.of(scope.replace(foundation.value(), foundation.shortId()),
        scope.replace(foundation.value(), foundation + "\",\"" + foundation))) {
      final String reply = planReply(invalid, "Review", 3);
      assertThat(replySchema(plan).validate(new JsonMapper().readTree(reply))).isNotEmpty();
    }
    plan.complete(planReply(scope, "Review", 3), thread);
    assertThat(finished().latest().orElseThrow().assignments()).hasSize(1);
  }

  private UUID propose(Pending run, String plan) throws Exception {
    final int estimate = new JsonMapper().readTree(plan).path("create").isEmpty() ? 0 : 1;
    run.complete(planReply(plan, "Review the changes.", estimate), thread);
    return finished().latest().orElseThrow().message().id();
  }

  @Test
  void resumesNumberedBatchAfterMissingReplyWithoutDuplicatingTickets(@Autowired MockMvc mvc,
      @Autowired BoardTicketManager tickets) throws Exception {
    final UUID turn = propose(planning(), """
        {"objective":"Native trees","consequences":"Adds two tickets.","maximum":2,
        "create":["IMPLEMENTATION"],"targets":[],"priorities":[],
        "categories":[],"dependencies":[],"assignments":[]}
        """);
    when(harness.supportsBoardMcp()).thenReturn(false);
    control(mvc, turn, "APPROVE");
    final String terrain = batchReply();
    pending.poll(5, TimeUnit.SECONDS).complete(terrain, UUID.randomUUID());
    pending.poll(5, TimeUnit.SECONDS).complete("{\"answer\":\"Done\"}", UUID.randomUUID());
    awaitStatus(turn, "PAUSED");
    final TicketGitRepoStorage store = tickets.forBoard(board);
    assertThat(store.tickets().listActive()).hasSize(1);
    final TicketId first = store.tickets().listActive().getFirst().id();
    control(mvc, turn, "RESUME");
    final Pending retry = pending.poll(5, TimeUnit.SECONDS);
    assertThat(retry.request().mcp()).isEmpty();
    assertThat(retry.request().prompt()).contains(first.value(), "Terrain", "Add trees", "from 2");
    retry.complete("""
        {"batch":{"tickets":[{"number":2,"title":"Trees","text":"Plant trees",
        "work":{"type":"IMPLEMENTATION","scope":"","resource":""},
        "goals":["Trees fit"],"categories":[],"attachmentIds":[],
        "dependsOn":[1],"dependsOnTicketIds":[],"templateValues":{}}],
        "remaining":"","complete":true}}
        """, UUID.randomUUID());
    awaitStatus(turn, "COMPLETE");
    assertThat(store.tickets().listActive()).hasSize(2);
    final TicketId second = room.history(turn).created().getLast().ticketId();
    assertThat(store.dependencies().list(second)).containsExactly(first);
  }

  @Test
  void editsAutomaticBatchBeforeRegistration(@Autowired MockMvc mvc,
      @Autowired BoardSettingsManager settings, @Autowired BoardTicketManager tickets)
      throws Exception {
    enableEditing(settings);
    final UUID turn = submitTrees(mvc);
    final Pending editor = pending.poll(5, TimeUnit.SECONDS);
    final TicketGitRepoStorage store = tickets.forBoard(board);
    assertThat(store.tickets().listActive()).isEmpty();
    editor.complete("""
        [{"number":1,"title":"Grow trees","text":"Plant trees",
        "goals":["Trees fit in width","Trees fit in height"]}]
        """, UUID.randomUUID());
    final Pending investigator = pending.poll(5, TimeUnit.SECONDS);
    assertThat(investigator.request().prompt())
        .contains("Trees fit in width", "Trees fit in height");
    assertThat(store.tickets().listActive()).isEmpty();
    investigator.complete("""
        {"accepted":true,"objections":"","keep":"Both dimensions"}
        """, UUID.randomUUID());
    awaitFinished(turn);
    assertThat(store.tickets().listActive()).hasSize(1);
    final TicketId id = store.tickets().listActive().getFirst().id();
    assertThat(store.metadata(id).title()).isEqualTo("Grow trees");
    assertThat(store.children(id).goals()).extracting(goal -> goal.text())
        .containsExactly("Trees fit in width", "Trees fit in height");
    assertThat(room.progress(turn).editWarning()).isFalse();
  }

  @Test
  void stoppingDuringEditingLeavesTheUnreviewedBatchUnregistered(@Autowired MockMvc mvc,
      @Autowired BoardSettingsManager settings, @Autowired BoardTicketManager tickets)
      throws Exception {
    enableEditing(settings);
    final UUID turn = submitTrees(mvc);
    final Pending editor = pending.poll(5, TimeUnit.SECONDS);
    control(mvc, turn, "STOP");
    awaitStatus(turn, "STOPPED");
    assertThat(editor.completion().isCancelled()).isTrue();
    assertThat(room.progress(turn).error()).contains("Automatic AI review did not finish")
        .doesNotContain("Resume");
    assertThat(tickets.forBoard(board).tickets().listActive()).isEmpty();
    assertThat(pending).isEmpty();
  }

  @Test
  void retriesSavedBatchAfterFailureAndInterruptionOnlyWhenEnabled(@Autowired MockMvc mvc,
      @Autowired BoardSettingsManager settings, @Autowired BoardTicketManager tickets)
      throws Exception {
    enableEditing(settings);
    final UUID turn = submitTrees(mvc);
    final TicketGitRepoStorage store = tickets.forBoard(board);
    pending.poll(5, TimeUnit.SECONDS).complete("[]", UUID.randomUUID());
    awaitStatus(turn, "PAUSED");
    mvc.perform(get(path + "/creation/" + turn)).andExpect(jsonPath("$.registered").value(0))
        .andExpect(jsonPath("$.error", containsString("Automatic AI review did not finish")))
        .andExpect(jsonPath("$.error", containsString("original AI draft is unchanged")));
    settings.saveBoardSettings(board, settings.boardOverrides(board).toBuilder()
        .editTicketDrafts(false).build());
    control(mvc, turn, "RESUME");
    awaitStatus(turn, "PAUSED");
    assertThat(pending).isEmpty();
    assertThat(store.tickets().listActive()).isEmpty();
    enableEditing(settings);
    control(mvc, turn, "RESUME");
    final Pending retry = pending.poll(5, TimeUnit.SECONDS);
    assertThat(retry.request().mcp()).isEmpty();
    assertThat(retry.request().prompt()).contains("Plant trees", "Trees fit");
    final String revision = """
        [{"number":1,"title":"Grow trees","text":"Plant trees","goals":["Trees fit"]}]
        """;
    retry.complete(revision, UUID.randomUUID());
    final Pending interrupted = pending.poll(5, TimeUnit.SECONDS);
    control(mvc, turn, "PAUSE");
    awaitStatus(turn, "PAUSED");
    assertThat(interrupted.completion().isCancelled()).isTrue();
    assertThat(room.progress(turn).error()).contains("Automatic AI review did not finish");
    assertThat(store.tickets().listActive()).isEmpty();
    control(mvc, turn, "RESUME");
    final Pending resumed = pending.poll(5, TimeUnit.SECONDS);
    assertThat(resumed.request().prompt()).contains("Plant trees").doesNotContain("Grow trees");
    resumed.complete(revision, UUID.randomUUID());
    agree();
    awaitFinished(turn);
    assertThat(store.tickets().listActive()).hasSize(1);
    assertThat(store.tickets().listActive().getFirst().title()).isEqualTo("Grow trees");
    assertThat(room.progress(turn).error()).isEmpty();
    assertThat(pending).isEmpty();
  }

  private UUID submitTrees(MockMvc mvc) throws Exception {
    final UUID turn = propose(planning(), """
        {"objective":"Native trees","consequences":"Adds a ticket.","maximum":1,
        "create":["IMPLEMENTATION"],"targets":[],"priorities":[],
        "categories":[],"dependencies":[],"assignments":[]}
        """);
    control(mvc, turn, "APPROVE");
    final Pending generation = pending.poll(5, TimeUnit.SECONDS);
    generation.complete("""
        {"batch":{"tickets":[{"number":1,"title":"Trees","text":"Plant trees",
        "work":{"type":"IMPLEMENTATION","scope":"","resource":""},
        "goals":["Trees fit"],"categories":[],"attachmentIds":[],
        "dependsOn":[],"dependsOnTicketIds":[],"templateValues":{}}],
        "remaining":"","complete":true}}
        """, UUID.randomUUID());
    return turn;
  }

  private static String edits(String... changes) {
    return "{\"edits\":[" + String.join(",", changes) + "]}";
  }

  @Test
  void countsPriorEditsAndCreationsButDoesNotRepeatAnEdit(@Autowired MockMvc mvc,
      @Autowired BoardTicketManager tickets) throws Exception {
    final TicketGitRepoStorage store = tickets.forBoard(board);
    final TicketId first = backlog(store, "Search").id();
    final TicketId second = backlog(store, "Labels").id();
    final TicketId third = backlog(store, "Sort").id();
    final UUID turn = propose(planning(), priorityPlan(3).replace("\"create\":[]",
        "\"create\":[\"IMPLEMENTATION\"]"));
    control(mvc, turn, "APPROVE");
    final String batch = batchReply();
    pending.poll(5, TimeUnit.SECONDS).complete("{\"edits\":[" + edit(first) + "],"
        + batch.substring(1), UUID.randomUUID());
    final Pending next = pending.poll(5, TimeUnit.SECONDS);
    assertThat(next.request().prompt()).contains("Remaining slots: 1");
    next.complete(edits(edit(second), edit(third)), UUID.randomUUID());
    awaitStatus(turn, "PAUSED");
    assertThat(room.history(turn).edits()).hasSize(1);
    assertThat(store.metadata(second).version()).isOne();
    control(mvc, turn, "RESUME");
    pending.poll(5, TimeUnit.SECONDS).complete(edits(edit(first), edit(second)), UUID.randomUUID());
    awaitStatus(turn, "COMPLETE");
    assertThat(room.history(turn).edits()).hasSize(2);
    assertThat(room.history(turn).created()).hasSize(1);
    assertThat(store.metadata(first).version()).isEqualTo(2);
    assertThat(store.metadata(second).version()).isEqualTo(2);
    assertThat(store.metadata(third).version()).isOne();
  }

  @Test
  void checksEntireEditListBeforeApplyingAnyChange(@Autowired MockMvc mvc,
      @Autowired BoardTicketManager tickets) throws Exception {
    final TicketGitRepoStorage store = tickets.forBoard(board);
    final TicketId first = backlog(store, "Search").id();
    final TicketId second = backlog(store, "Labels").id();
    final TicketId third = backlog(store, "Sort").id();
    final UUID turn = propose(planning(), priorityPlan(2));
    final TicketId later = backlog(store, "After review").id();
    assertThat(store.metadata(first).version()).isOne();
    control(mvc, turn, "APPROVE");
    for (final String invalid : List.of("{\"answer\":\"Done\"}",
        edits(edit(first), edit(later)), edits(edit(first), edit(second).replace("HIGH", "LOW")),
        edits(edit(first), edit(second), edit(third)))) {
      final Pending run = pending.poll(5, TimeUnit.SECONDS);
      assertThat(run.request().prompt()).contains("backlog-edits-v1", first.value(), "Labels")
          .doesNotContain("edit_backlog_ticket", later.value());
      run.complete(invalid, UUID.randomUUID());
      awaitStatus(turn, "PAUSED");
      assertThat(room.history(turn).edits()).isEmpty();
      assertThat(store.metadata(first).version()).isOne();
      control(mvc, turn, "RESUME");
    }
    pending.poll(5, TimeUnit.SECONDS).complete(edits(edit(first), edit(second)), UUID.randomUUID());
    awaitStatus(turn, "COMPLETE");
    assertThat(room.history(turn).edits()).hasSize(2);
    assertThat(store.metadata(first).priority()).isEqualTo(TicketPriority.HIGH);
    assertThat(store.metadata(second).priority()).isEqualTo(TicketPriority.HIGH);
    assertThat(store.metadata(third).version()).isOne();
    assertThat(store.metadata(later).version()).isOne();
  }

  @Test
  void appliesApprovedEditsOnlyAfterTheBoundedReply(@Autowired MockMvc mvc,
      @Autowired BoardMcpAccess access, @Autowired BoardTicketManager tickets) throws Exception {
    final TicketGitRepoStorage store = tickets.forBoard(board);
    final List<TicketId> ids = new ArrayList<>();
    for (int i = 1; i <= 11; i++) {
      ids.add(backlog(store, "Prerequisite " + i).id());
    }
    final Pending run = planning();
    final String change = edit(ids.getFirst());
    assertThat(tool(run.request(), "edit_backlog_ticket", change)).contains("error");
    assertThat(tool(run.request(), "get_board_status", "{\"limit\":2}"))
        .contains("Prerequisite", "nextOffset", "LOW", "ready", "workerActive", "blockers");
    assertThat(tool(run.request(), "get_board_problems", "{}")).contains("UNAVAILABLE");
    final UUID turn = propose(run, priorityPlan(10));
    final String url = path + "/creation/" + turn;
    final UUID version = room.progress(turn).revision();
    mvc.perform(post(url).param("version", version.toString()).param("command", "APPROVE"))
        .andExpect(status().isForbidden());
    mvc.perform(get(path + "/snapshot"))
        .andExpect(jsonPath("$.history[0].backlogPlan.candidates.length()").value(11));
    final TicketId later = backlog(store, "Not reviewed").id();
    control(mvc, turn, "APPROVE");
    mvc.perform(post(url).session(session).param("ticketToken", token)
        .param("version", version.toString()).param("command", "APPROVE"))
        .andExpect(status().isConflict());
    final Pending execution = pending.poll(5, TimeUnit.SECONDS);
    final HarnessRequest writer = execution.request();
    final String bearer = "Bearer " + writer.mcp().orElseThrow().token();
    assertThat(writer.access()).isEqualTo(HarnessRequest.Access.READ_ONLY);
    assertThat(access.authorize("another", bearer)).isEmpty();
    assertThat(creationCall(mvc, access.issue(board.id()), """
        {"jsonrpc":"2.0","id":2,"method":"tools/call","params":
        {"name":"edit_backlog_ticket","arguments":%s}}
        """.formatted(change))).contains("error");
    assertThat(tool(writer, "inspect_creation", "{\"first\":1}")).contains("Prerequisite 11");
    assertThat(tool(writer, "edit_backlog_ticket", change)).contains("error");
    assertThat(store.metadata(ids.getFirst()).version()).isOne();
    assertThat(room.history(turn).edits()).isEmpty();
    assertThat(writer.prompt()).doesNotContain(later.value());
    final String[] changes = ids.stream().map(InvestigationControllerTest::edit)
        .toArray(String[]::new);
    assertThat(replySchema(execution).validate(new JsonMapper().readTree(edits(changes))))
        .isNotEmpty();
    execution.complete(edits(java.util.Arrays.copyOf(changes, 10)), UUID.randomUUID());
    awaitFinished(turn);
    awaitFinished(turn);
    assertThat(access.authorize(board.id(), bearer)).isEmpty();
    assertThat(room.history(turn).edits()).hasSize(10);
    assertThat(store.tickets().listActive().stream()
        .filter(ticket -> ticket.priority() == TicketPriority.HIGH)).hasSize(10);
  }

  @Test
  void checksLinksVersionsAndLifecycleAndStopsFurtherAdmission(@Autowired MockMvc mvc,
      @Autowired BoardMemoryManager memories, @Autowired BoardTicketManager tickets)
      throws Exception {
    memories.forBoard(board).createCategory("UI");
    final TicketGitRepoStorage store = tickets.forBoard(board);
    final TicketDbo first = backlog(store, "Search");
    final TicketDbo second = backlog(store, "Filters");
    final TicketDbo stale = backlog(store, "Labels");
    final TicketDbo changed = backlog(store, "Other");
    final TicketDbo last = backlog(store, "Outside selection");
    final String plan = """
        {"objective":"Group search work","consequences":"Filters must wait for search.",
         "maximum":6,"create":["IMPLEMENTATION"],"priorities":["HIGH"],"categories":["UI"],
         "targets":["%s","%s","%s","%s"],"dependencies":["%s","%s"],"assignments":[]}
        """.formatted(first.id(), second.id(), stale.id(), changed.id(), first.id(), second.id());
    final UUID turn = propose(planning(), plan);
    store.categories().add(stale.id(), "UI", "Reviewer");
    store.tickets().saveTicket(changed.toBuilder().status(TicketStatus.RUNNING)
        .ticketSubState(Optional.of(TicketStatus.RUNNING.substate().IMPLEMENTING)).build());
    control(mvc, turn, "APPROVE");
    final Pending execution = pending.poll(5, TimeUnit.SECONDS);
    assertThat(execution.request().prompt()).contains("mixed-backlog-v1");
    execution.complete(edits(edit(last.id())), UUID.randomUUID());
    awaitStatus(turn, "PAUSED");
    assertThat(room.history(turn).edits()).isEmpty();
    control(mvc, turn, "RESUME");
    final String update = edit(second.id()).replace("\"addCategories\":[]",
        "\"addCategories\":[\"UI\"]").replace("\"addDependencies\":[]",
        "\"addDependencies\":[\"" + first.id() + "\"]");
    final String cycle = edit(first.id()).replace("\"addDependencies\":[]",
        "\"addDependencies\":[\"" + second.id() + "\"]");
    final String reply = edits(edit(stale.id()), edit(changed.id()), update, cycle);
    final String batch = batchReply();
    pending.poll(5, TimeUnit.SECONDS).complete(reply.substring(0, reply.length() - 1)
        + "," + batch.substring(1), UUID.randomUUID());
    final HarnessRequest request = pending.poll(5, TimeUnit.SECONDS).request();
    assertThat(request.prompt()).contains("Remaining slots: 1", "priorEdits", "Terrain");
    assertThat(room.history(turn).edits()).extracting(item -> item.outcome().name())
        .containsExactlyInAnyOrder("SKIPPED", "SKIPPED", "COMPLETED", "FAILED");
    assertThat(store.dependencies().list(second.id())).containsExactly(first.id());
    assertThat(store.categories().list(second.id())).hasSize(1);
    final String boardStatus = tool(request, "get_board_status", "{}");
    assertThat(boardStatus).contains(first.id().value(), "WAITING", "HIGH", "dependsOn", "blockers");
    assertThat(store.metadata(first.id()).version()).isOne();
    assertThat(store.metadata(stale.id()).version()).isOne();
    mvc.perform(get(path + "/creation/" + turn))
        .andExpect(jsonPath("$.history.edits.length()").value(4));
    control(mvc, turn, "STOP");
    awaitFinished(turn);
    assertThat(room.progress(turn).status().name()).isEqualTo("STOPPED");
    assertThat(store.metadata(second.id()).version()).isEqualTo(2);
    assertThat(store.metadata(last.id()).version()).isOne();
  }

  @Test
  void changesRequireAnotherDecisionAndCannotMoveBetweenInvestigations(@Autowired MockMvc mvc,
      @Autowired InvestigationManager manager, @Autowired BoardTicketManager tickets)
      throws Exception {
    backlog(tickets.forBoard(board), "Search");
    final UUID turn = propose(planning(), priorityPlan(1));
    final UUID revision = room.progress(turn).revision();
    final UUID other = manager.create(board, "Unrelated").id();
    assertThatThrownBy(() -> manager.room(board, other).control(turn, revision,
        InvestigationRoom.Command.APPROVE, "Reviewer", "")).isInstanceOf(NoSuchElementException.class);
    mvc.perform(post(path + "/creation/" + turn).session(session).param("ticketToken", token)
        .param("command", "REQUEST_CHANGES").param("feedback", "Permit two instead.")
        .param("version", revision.toString())).andExpect(status().isNoContent());
    final Pending revisionRun = pending.poll(5, TimeUnit.SECONDS);
    assertThat(revisionRun.request().prompt()).contains("Permit two instead.");
    final UUID replacement = propose(revisionRun, priorityPlan(2));
    assertThat(room.progress(turn).status().name()).isEqualTo("CHANGES_REQUESTED");
    assertThat(room.progress(replacement).status().name()).isEqualTo("PLAN");
    mvc.perform(post(path + "/creation/" + replacement).session(session).param("ticketToken", token)
        .param("version", revision.toString()).param("command", "APPROVE"))
        .andExpect(status().isConflict());
    control(mvc, replacement, "REJECT");
    assertThat(room.progress(replacement).status().name()).isEqualTo("REJECTED");
    assertThat(pending).isEmpty();
  }

  private String tool(HarnessRequest request, String name, String args) throws Exception {
    return creationCall(tools, request.mcp().orElseThrow().token(), """
        {"jsonrpc":"2.0","id":2,"method":"tools/call","params":{"name":"%s","arguments":%s}}
        """.formatted(name, args));
  }

  private void submitDrafts(Pending run, String drafts) throws Exception {
    run.complete(drafts, UUID.randomUUID());
  }

  private void automaticReplies(String drafts) {
    doAnswer(call -> {
      final HarnessRequest request = call.getArgument(0);
      if (request.thread().filter(HarnessThread::fork).isPresent()) {
        return reply(drafts, UUID.randomUUID());
      }
      return reply(ANSWER, thread);
    }).when(harness).start(any());
  }

  private void awaitStatus(UUID turn, String status) {
    await().pollDelay(Duration.ZERO)
        .until(() -> room.progress(turn).status().name().equals(status));
  }

  private void awaitFinished(UUID turn) {
    await().pollDelay(Duration.ZERO).until(() -> room.progress(turn).finished());
  }

  private void control(MockMvc mvc, UUID turn, String command) throws Exception {
    mvc.perform(post(path + "/creation/" + turn).session(session).param("ticketToken", token)
        .param("version", room.progress(turn).revision().toString()).param("command", command))
        .andExpect(status().isNoContent());
  }

  private String batchCall(MockMvc mvc, String credential) throws Exception {
    return creationCall(mvc, credential, """
        {"jsonrpc":"2.0","id":1,"method":"tools/call","params":{"name":"submit_ticket_batch",
         "arguments":%s}}
        """.formatted(new JsonMapper().readTree(batchReply()).path("batch")));
  }

  private String batchReply(TicketId... ids) {
    return """
        {"batch":{"tickets":[{"number":1,"title":"Terrain","text":"Make terrain",
         "work":{"type":"IMPLEMENTATION","scope":"","resource":""},
         "goals":["Trees fit"],"categories":[],"attachmentIds":[],
         "dependsOn":[],"dependsOnTicketIds":%s,"templateValues":{}}],
         "remaining":"Add trees","complete":false}}
        """.formatted(ids.length == 0 ? "[]" : "[\"" + ids[0] + "\"]");
  }

  private String creationCall(MockMvc mvc, String credential, String requestBody) throws Exception {
    return body(mvc.perform(post("/mcp/boards/" + board.id()).header("Host", "127.0.0.1:8081")
        .header("Authorization", "Bearer " + credential).with(request -> {
          request.setLocalPort(8081);
          return request;
        }).accept("application/json", "text/event-stream").contentType("application/json")
        .content(requestBody)).andExpect(status().isOk()).andReturn());
  }

  private Conversation finished() throws IOException {
    awaitIdle(room);
    return room.read();
  }

  private static void awaitIdle(InvestigationRoom target) {
    // The room signals progress and completion on the same monitor. Check under the lock
    // to avoid missing the final notification. Awaitility retains its normal hang guard.
    if (!target.running()) {
      return;
    }
    await().pollDelay(Duration.ZERO).until(() -> {
      synchronized (target) {
        while (target.running()) {
          target.wait();
        }
        return true;
      }
    });
  }

  private static HarnessRun reply(String json, UUID id) {
    final HarnessRun run = mock(HarnessRun.class);
    when(run.completion()).thenReturn(CompletableFuture.completedFuture(new HarnessResult(json,
        Optional.of(new EngineChoice("fixture", null, null)), Optional.empty(), Optional.of(id))));
    return run;
  }

  private static String proposals(UUID file, boolean single) {
    return proposals(file, single ? 1 : 2);
  }

  private static String proposals(UUID file, int count) {
    final String engine = """
        {"harness":"fixture","model":null,"effort":null}
        """;
    final String draft = """
        {"title":"Draft","text":"Apply","designEngine":%s,"implementationEngine":%s,
         "categories":[],"attachmentIds":["%s"],"proposedTestableGoals":[],
         "dependsOn":%s,"dependsOnTicketIds":[]}
        """;
    final List<String> chain = new ArrayList<>();
    for (int i = 0; i < count; i++) {
      chain.add(draft.formatted(engine, engine, file, i == 0 ? "[]" : "[" + i + "]"));
    }
    return "{\"tickets\":[" + String.join(",", chain) + "]}";
  }
}
