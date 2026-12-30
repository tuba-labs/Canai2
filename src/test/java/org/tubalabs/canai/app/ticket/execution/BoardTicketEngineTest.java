package org.tubalabs.canai.app.ticket.execution;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.awaitility.Awaitility.await;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyBoolean;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.argThat;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.doCallRealMethod;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.spy;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;
import static org.tubalabs.canai.app.board.registration.BoardRegistrationFixture.register;
import static org.tubalabs.canai.app.board.registration.BoardRegistrationFixture.registrations;
import static org.tubalabs.canai.app.settings.BoardSettingsFixture.createHookSettings;
import static org.tubalabs.canai.app.settings.BoardSettingsFixture.createSettings;
import static org.tubalabs.canai.app.settings.BoardSettingsFixture.hookProblems;
import static org.tubalabs.canai.board.ticket.persistence.files.EventFixture.at;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.nio.file.FileSystem;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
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
import java.util.concurrent.CompletionStage;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicLong;
import java.util.concurrent.atomic.AtomicReference;
import javax.imageio.ImageIO;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestInfo;
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.EnumSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.mockito.InOrder;
import org.springframework.util.FileSystemUtils;
import org.tubalabs.canai.app.agent.AgentClient;
import org.tubalabs.canai.app.agent.AgentFixture;
import org.tubalabs.canai.app.agent.AgentJson;
import org.tubalabs.canai.app.agent.RunReceiptDbo;
import org.tubalabs.canai.app.ai.HarnessRunManager;
import org.tubalabs.canai.app.ai.ResourceLeaseManager;
import org.tubalabs.canai.app.board.data.BoardMcpAccess;
import org.tubalabs.canai.app.board.data.BoardMemoryManager;
import org.tubalabs.canai.app.board.data.BoardReadiness;
import org.tubalabs.canai.app.board.data.BoardTicketManager;
import org.tubalabs.canai.app.board.registration.BoardBaseDbo;
import org.tubalabs.canai.app.board.registration.BoardBaseService;
import org.tubalabs.canai.app.board.registration.InMemoryBoards;
import org.tubalabs.canai.app.context.RepositoryContexts;
import org.tubalabs.canai.app.deployment.TestDeployment;
import org.tubalabs.canai.app.dream.DreamAgent;
import org.tubalabs.canai.app.dream.DreamWorker;
import org.tubalabs.canai.app.health.HealthReviews;
import org.tubalabs.canai.app.maintenance.MaintenanceOperation;
import org.tubalabs.canai.app.maintenance.MaintenanceOperations;
import org.tubalabs.canai.app.notification.OperationalAlerts;
import org.tubalabs.canai.app.prompts.AppPromptService;
import org.tubalabs.canai.app.prompts.BoardPromptManager;
import org.tubalabs.canai.app.report.ReportCapture;
import org.tubalabs.canai.app.restart.RestartAdmission;
import org.tubalabs.canai.app.restart.RestartAdmission.Phase;
import org.tubalabs.canai.app.restart.WorkSettingsDbo;
import org.tubalabs.canai.app.restart.WorkSettingsService;
import org.tubalabs.canai.app.runtime.CanaiRuntimeDirectory;
import org.tubalabs.canai.app.settings.BoardProjectTrust;
import org.tubalabs.canai.app.settings.BoardSettingsManager;
import org.tubalabs.canai.app.settings.HealthSettingsDbo;
import org.tubalabs.canai.app.settings.ManualTestHookSuccesses;
import org.tubalabs.canai.app.settings.ModelPricingService;
import org.tubalabs.canai.app.settings.YamlSettingsStore;
import org.tubalabs.canai.app.startup.StartupChecks;
import org.tubalabs.canai.app.ticket.cleanup.TicketWorkspaceCleanup;
import org.tubalabs.canai.app.ticket.cleanup.WorkspacePools;
import org.tubalabs.canai.app.ticket.conversation.TicketConversationLookup;
import org.tubalabs.canai.app.ticket.conversation.TicketConversationLookup.Origin;
import org.tubalabs.canai.app.ticket.conversation.TicketSessionStore;
import org.tubalabs.canai.app.ticket.execution.TicketWorkCandidate.Tier;
import org.tubalabs.canai.app.usage.tests.TestRanking;
import org.tubalabs.canai.app.usage.tests.TestTimingSession;
import org.tubalabs.canai.board.BoardSettingsDbo;
import org.tubalabs.canai.board.hooks.BoardHookSettingsDbo.Hook;
import org.tubalabs.canai.board.hooks.TicketHook;
import org.tubalabs.canai.board.knowledge.KnowledgeChange;
import org.tubalabs.canai.board.knowledge.KnowledgeSnapshot;
import org.tubalabs.canai.board.knowledge.LessonDbo;
import org.tubalabs.canai.board.knowledge.usage.EntryVersionDbo;
import org.tubalabs.canai.board.knowledge.usage.KnowledgeStatistics;
import org.tubalabs.canai.board.knowledge.usage.VersionStatistics;
import org.tubalabs.canai.board.memories.EntryDecision;
import org.tubalabs.canai.board.memories.MemoryDbo;
import org.tubalabs.canai.board.memories.MemoryProposal;
import org.tubalabs.canai.board.memories.MemoryReview;
import org.tubalabs.canai.board.memories.MemoryReviewConflict;
import org.tubalabs.canai.board.memories.MemoryService;
import org.tubalabs.canai.board.memories.MemorySuggestionService;
import org.tubalabs.canai.board.ticket.Maintenance;
import org.tubalabs.canai.board.ticket.ReleaseCandidate;
import org.tubalabs.canai.board.ticket.TicketBlocker;
import org.tubalabs.canai.board.ticket.TicketBlocker.Kind;
import org.tubalabs.canai.board.ticket.TicketBranchName;
import org.tubalabs.canai.board.ticket.TicketDbo;
import org.tubalabs.canai.board.ticket.TicketDraft;
import org.tubalabs.canai.board.ticket.TicketId;
import org.tubalabs.canai.board.ticket.TicketMetadata;
import org.tubalabs.canai.board.ticket.TicketOptimisticLockingException;
import org.tubalabs.canai.board.ticket.TicketPriority;
import org.tubalabs.canai.board.ticket.TicketSubtype;
import org.tubalabs.canai.board.ticket.TicketType;
import org.tubalabs.canai.board.ticket.attachments.TicketAttachmentUpload;
import org.tubalabs.canai.board.ticket.boardstate.TicketStatus;
import org.tubalabs.canai.board.ticket.cancellation.TicketCancellationDbo.State;
import org.tubalabs.canai.board.ticket.comments.TicketCommentDbo;
import org.tubalabs.canai.board.ticket.comments.TicketCommentDbo.Steering;
import org.tubalabs.canai.board.ticket.diagnostic.TicketDiagnostics;
import org.tubalabs.canai.board.ticket.evidence.TicketLifecycle;
import org.tubalabs.canai.board.ticket.evidence.TicketQueries;
import org.tubalabs.canai.board.ticket.health.HealthCheck;
import org.tubalabs.canai.board.ticket.history.TicketTimeDbo;
import org.tubalabs.canai.board.ticket.input.TicketInputDbo;
import org.tubalabs.canai.board.ticket.input.TicketInputQuestionDbo;
import org.tubalabs.canai.board.ticket.input.TicketInputService.Answer;
import org.tubalabs.canai.board.ticket.memory.TicketMemoryCategoryDbo;
import org.tubalabs.canai.board.ticket.persistence.AiTestReview;
import org.tubalabs.canai.board.ticket.persistence.CandidateTests;
import org.tubalabs.canai.board.ticket.persistence.MergeRetries;
import org.tubalabs.canai.board.ticket.persistence.MergeRework;
import org.tubalabs.canai.board.ticket.persistence.ReleaseReview;
import org.tubalabs.canai.board.ticket.persistence.TestResolution;
import org.tubalabs.canai.board.ticket.persistence.TicketGitRepoStorage;
import org.tubalabs.canai.board.ticket.persistence.files.TicketFiles;
import org.tubalabs.canai.board.ticket.persistence.files.TicketYaml;
import org.tubalabs.canai.board.ticket.persistence.records.ChildRecords;
import org.tubalabs.canai.board.ticket.persistence.records.TicketDocuments;
import org.tubalabs.canai.board.ticket.prompts.TicketDiagnosticDbo;
import org.tubalabs.canai.board.ticket.prompts.TicketPromptExchange;
import org.tubalabs.canai.board.ticket.prompts.TicketPromptRequestDbo;
import org.tubalabs.canai.board.ticket.prompts.TicketPromptResponseDbo;
import org.tubalabs.canai.board.ticket.recovery.RecoveryFailure;
import org.tubalabs.canai.board.ticket.release.CandidateBoard;
import org.tubalabs.canai.board.ticket.release.CandidateBoard.Mode;
import org.tubalabs.canai.board.ticket.release.CandidateBoard.Scope;
import org.tubalabs.canai.board.ticket.release.CandidateEventDbo;
import org.tubalabs.canai.board.ticket.release.CandidateGoalDbo;
import org.tubalabs.canai.board.ticket.release.CandidateReport;
import org.tubalabs.canai.board.ticket.subtask.SubtaskImage;
import org.tubalabs.canai.board.ticket.subtask.SubtaskImageDbo;
import org.tubalabs.canai.board.ticket.subtask.SubtaskProgressDbo;
import org.tubalabs.canai.board.ticket.subtask.SubtaskWorkflow.Decision;
import org.tubalabs.canai.board.ticket.testablegoal.ManualTestReadiness;
import org.tubalabs.canai.board.ticket.testablegoal.TicketGoalEdit;
import org.tubalabs.canai.board.ticket.testablegoal.TicketTestableGoalTestDbo.TestResult;
import org.tubalabs.canai.board.ticket.work.DependencyReviewDbo;
import org.tubalabs.canai.board.ticket.work.DependencyReviewDbo.Choice;
import org.tubalabs.canai.board.ticket.work.ImplementationRevision;
import org.tubalabs.canai.board.ticket.work.MaintenanceEventDbo;
import org.tubalabs.canai.board.ticket.work.TicketLeaseDbo;
import org.tubalabs.canai.board.ticket.work.TicketMergeDbo;
import org.tubalabs.canai.board.ticket.work.TicketRefreshDbo;
import org.tubalabs.canai.board.ticket.work.TicketRefreshDbo.Outcome;
import org.tubalabs.canai.board.ticket.work.TicketRepairDbo;
import org.tubalabs.canai.integration.ai.AIEffort;
import org.tubalabs.canai.integration.ai.AIModel;
import org.tubalabs.canai.integration.ai.AgentException;
import org.tubalabs.canai.integration.ai.AgentExitException;
import org.tubalabs.canai.integration.ai.ControlledHarness;
import org.tubalabs.canai.integration.ai.EngineChoice;
import org.tubalabs.canai.integration.ai.Harness;
import org.tubalabs.canai.integration.ai.HarnessRegistry;
import org.tubalabs.canai.integration.ai.HarnessRequest;
import org.tubalabs.canai.integration.ai.HarnessRequest.Access;
import org.tubalabs.canai.integration.ai.HarnessResult;
import org.tubalabs.canai.integration.ai.HarnessRun;
import org.tubalabs.canai.integration.ai.HarnessSteering.Delivery;
import org.tubalabs.canai.integration.ai.McpConnection;
import org.tubalabs.canai.integration.ai.RunTiming;
import org.tubalabs.canai.integration.ai.TokenUsage;
import org.tubalabs.canai.integration.ai.activity.ActivityInterval;
import org.tubalabs.canai.integration.ai.activity.ActivityInterval.Source;
import org.tubalabs.canai.integration.ai.activity.AgentActivity;
import org.tubalabs.canai.integration.ai.activity.RunMeasurement;
import org.tubalabs.canai.integration.ai.codex.trust.CodexTrust;
import org.tubalabs.canai.integration.ai.export.ExportStorage;
import org.tubalabs.canai.integration.ai.preparation.Preparation;
import org.tubalabs.canai.integration.ai.preparation.PreparationTimer;
import org.tubalabs.canai.integration.ai.prompts.PromptCatalog;
import org.tubalabs.canai.integration.ai.prompts.PromptDefinition;
import org.tubalabs.canai.integration.ai.prompts.PromptInput;
import org.tubalabs.canai.integration.ai.prompts.PromptType;
import org.tubalabs.canai.integration.ai.prompts.PromptWork;
import org.tubalabs.canai.integration.ai.prompts.RenderedPrompt;
import org.tubalabs.canai.integration.ai.prompts.contract.InterviewReplyFixture;
import org.tubalabs.canai.integration.ai.prompts.contract.PromptContracts;
import org.tubalabs.canai.integration.ai.prompts.contract.PromptReply;
import org.tubalabs.canai.integration.ai.prompts.contract.ReplyKind;
import org.tubalabs.canai.integration.ai.prompts.contract.SavedImplementation;
import org.tubalabs.canai.integration.git.GitBranchSync;
import org.tubalabs.canai.integration.git.GitBranchSync.Heads;
import org.tubalabs.canai.integration.git.GitCheckoutException;
import org.tubalabs.canai.integration.git.GitFailure;
import org.tubalabs.canai.integration.git.GitInvestigation;
import org.tubalabs.canai.integration.git.GitMerges;
import org.tubalabs.canai.integration.git.GitMerges.Membership;
import org.tubalabs.canai.integration.git.GitTicketWorkspace;
import org.tubalabs.canai.integration.git.GitTicketWorkspace.Checkout;
import org.tubalabs.canai.integration.git.GitWorkspaceCleanup;
import org.tubalabs.canai.integration.git.MergeRefs;
import org.tubalabs.canai.integration.git.TestingSnapshot;
import org.tubalabs.canai.integration.github.GitHubRepositoryAccessException;
import org.tubalabs.canai.integration.path.BlenderRelease;
import org.tubalabs.canai.tools.CanaiDirectory;
import org.tubalabs.canai.tools.IdGenerator;
import org.tubalabs.canai.tools.RepositoryYaml;

@Tag("automated-integration")
class BoardTicketEngineTest {
  private static final EngineChoice ENGINE = new EngineChoice("codex", null, null);
  private static final String QUESTION = """
      {"outcome":"needs_input","questions":["Which region?"],"progress":"Found the settings."}
      """;
  private static final String DESIGN = """
      {"outcome":"designed","designDocument":"Use the selected region."}
      """;
  private static final String IMPLEMENT = """
      {"outcome":"implemented","summary":"Saved the region. Unit tests passed.",
       "report":{"excitement":"AVERAGE",
         "paragraphs":["Your region is saved.","Choose a region to use it."],"images":[]},
       "proposedProductKnowledge":[{"operation":"create","summary":"Tenant region",
         "category":"Regions",
         "content":"Infer the region from the tenant because operators work across borders."}],
       "lessons":[{"operation":"create","summary":"Multi-region fixtures",
         "category":"Regions","content":"Test with two tenants in different regions."}]}
      """;

  private static final String SUPPORTED = IMPLEMENT
      .replace("\"summary\":\"Tenant region\"", """
          "quote":"Use the tenant region.","source":"Ticket",
          "justification":"This specifies the region source.","summary":"Tenant region"
          """)
      .replace("\"summary\":\"Multi-region fixtures\"", """
          "evidence":"Single-region fixtures masked tenant mixups. Two regions exposed them.",
          "repositoryRelevance":"Tenants share a region cache.","summary":"Multi-region fixtures"
          """);

  private static final String MERGED = """
      {"outcome":"merged","summary":"Merged the changes.","commits":[]}
      """;
  private static final String BUILD_CONFLICT = """
      {"outcome":"build_conflict","reason":"Duplicate field.","progress":"Checked build."}
      """;
  private static final String EMPTY = """
      {"outcome":"implemented","summary":"Checked.","proposedProductKnowledge":[],"lessons":[],
       "report":{"excitement":"AVERAGE",
         "paragraphs":["Your region is saved.","Choose a region."],"images":[]}}
      """;
  private static final String UPDATE = """
      {"operation":"update","entryId":"%s","summary":"%s",
       "content":"%s","category":"Testing"}""";
  private static final String SOURCE = "a".repeat(40);
  private static final String BASE = "b".repeat(40);
  private static final String HEAD = "c".repeat(40);
  private static final String DEPLOYMENT = "f".repeat(40);

  private static PromptCatalog catalog;
  private static PromptContracts bundled;
  private static RenderedPrompt implementationV9;

  @TempDir
  Path home;
  private FileSystem boardFiles;
  private CanaiRuntimeDirectory runtime;
  private BoardProjectTrust trust;
  private BoardBaseService boards;
  private BoardBaseDbo board;
  private BoardTicketManager tickets;
  private BoardMemoryManager memories;
  private BoardSettingsManager settings;
  private BoardPromptManager prompts;
  private BoardTicketQueue queue;
  private BoardTicketWorkflow workflow;
  private final DreamAgent dreams = mock(DreamAgent.class);
  private final BoardMcpAccess access = mock(BoardMcpAccess.class);
  private MaintenanceApproval approvals;
  private YoloApproval yolo;
  private MaintenanceOperations operations;
  private DependencyGate dependencies;
  private final RestartAdmission admission = new RestartAdmission();
  private HarnessRunManager runs;
  private TicketHarnessRunner runner;
  private final TicketSteering steering = new TicketSteering();
  private final TicketPauses pauses = new TicketPauses();
  private final TicketProgress progress = new TicketProgress(mock(ResourceLeaseManager.class));
  private final TestingSnapshot snapshots = mock(TestingSnapshot.class);
  private GitTicketWorkspace git;
  private final GitWorkspaceCleanup cleanupWorkspaces = mock(GitWorkspaceCleanup.class);
  private Harness harness;
  private TicketStageHooks hooks;
  private final TestDeployment deployments = mock(TestDeployment.class);
  private final ManualTestHookSuccesses successes = mock(ManualTestHookSuccesses.class);
  private GitMerges merges;
  private GitBranchSync sync;
  private BoardReadiness readiness;
  private TestingOperations testing;
  private PromptContracts contracts;

  @BeforeAll
  static void loadBundledPrompts() throws IOException {
    catalog = new PromptCatalog(List.of(
        new PromptDefinition(PromptType.CODE_HEALTH, ReplyKind.CODE_HEALTH),
        new PromptDefinition(PromptType.DREAMING, ReplyKind.DREAMING),
        new PromptDefinition(PromptType.CANCEL, ReplyKind.CANCEL),
        new PromptDefinition(PromptType.REPAIR, ReplyKind.REPAIR),
        new PromptDefinition(PromptType.YOLO_PLAN, ReplyKind.YOLO_PLAN),
        new PromptDefinition(PromptType.YOLO_EXECUTE, ReplyKind.YOLO_EXECUTE),
        new PromptDefinition(PromptType.MAINTENANCE_PLAN, ReplyKind.MAINTENANCE_PLAN),
        new PromptDefinition(PromptType.MAINTENANCE_EXECUTE, ReplyKind.MAINTENANCE_EXECUTE),
        new PromptDefinition(PromptType.MAINTENANCE_VERIFY, ReplyKind.MAINTENANCE_VERIFY),
        new PromptDefinition(PromptType.TICKET_CLASSIFICATION, ReplyKind.CLASSIFICATION),
        new PromptDefinition(PromptType.DESIGN, ReplyKind.DESIGN),
        new PromptDefinition(PromptType.TEST_FEATURE, ReplyKind.TEST_FEATURE),
        new PromptDefinition(PromptType.MERGE, ReplyKind.MERGE),
        new PromptDefinition(PromptType.MERGE_RESUME, ReplyKind.MERGE),
        new PromptDefinition(PromptType.REVERT, ReplyKind.REVERT),
        new PromptDefinition(PromptType.REVERT_RESUME, ReplyKind.REVERT),
        new PromptDefinition(PromptType.RELEASE_CANDIDATE, ReplyKind.RELEASE_CANDIDATE),
        PromptDefinition.fragment(PromptType.COMMON_INSTRUCTIONS),
        new PromptDefinition(PromptType.IMPLEMENTATION, ReplyKind.IMPLEMENTATION),
        new PromptDefinition(PromptType.IMPLEMENTATION_RESUME, ReplyKind.IMPLEMENTATION)));
    bundled = new PromptContracts();
    implementationV9 = SavedImplementation.prompt("implementation-v9");
  }

  @BeforeEach
  void setUp(TestInfo test) throws IOException {
    // Keep native paths for host operations, cross-checkout copies and publication recovery.
    if (test.getTags().contains("native-filesystem")) {
      runtime = new CanaiRuntimeDirectory(home.toString(), "");
      boards = registrations(runtime);
    } else {
      boardFiles = InMemoryBoards.boardFiles();
      final CanaiRuntimeDirectory memory = InMemoryBoards.runtime(boardFiles);
      doReturn(memory.path().resolve("runs")).when(memory).runs();
      boards = registrations(memory);
      runtime = test.getTags().contains("native-runtime")
          ? new CanaiRuntimeDirectory(home.toString(), "") : memory;
      Files.createDirectories(runtime.path());
    }
    board = register(boards, "one", "checkout");
    if (test.getTags().contains("native-source")) {
      // Read-only permits restore the reviewed source with Path.of on the host filesystem.
      boards = spy(boards);
      doReturn(Files.createDirectory(home.resolve("source"))).when(boards)
          .sourceCheckoutDirectory(board);
    }
    harness = mock(Harness.class);
    when(harness.id()).thenReturn(ENGINE.harness());
    when(harness.enabled()).thenReturn(true);
    when(harness.runTimeout()).thenReturn(Duration.ofMinutes(1));
    final HarnessRegistry harnesses = new HarnessRegistry(List.of(harness));
    settings = createSettings(runtime, boards, harnesses);
    settings.saveBoardSettings(board, BoardSettingsDbo.builder()
        .testingBranch(Optional.of("test")).build());
    memories = new BoardMemoryManager(boards, Optional.of(settings));
    tickets = new BoardTicketManager(boards, memories, new IdGenerator(), settings,
        new TicketDocuments(), mock(ModelPricingService.class), mock(OperationalAlerts.class),
        ignored -> {});
    // Exercise upgrade recovery using replies created by the previous implementation contracts.
    contracts = spy(bundled);
    doReturn(implementationV9.contract()).when(contracts)
        .forRequest(eq(ReplyKind.IMPLEMENTATION), any(), any());
    prompts = new BoardPromptManager(new AppPromptService(runtime, catalog), tickets,
        memories, settings, catalog, contracts, harnesses);
    trust = test.getTags().contains("codex-trust")
        ? new BoardProjectTrust(runtime, boards, new CodexTrust(home.toString(), ""))
        : mock(BoardProjectTrust.class);
    merges = mock(GitMerges.class);
    if (test.getTags().contains("merge-evidence")) {
      return;
    }
    setUpWorkers(harnesses);
  }

  private void setUpWorkers(HarnessRegistry harnesses) throws IOException {
    runs = new HarnessRunManager(settings, Optional.of(access));
    final TicketRunFiles files = new TicketRunFiles(runtime);
    git = mock(GitTicketWorkspace.class);
    sync = mock(GitBranchSync.class);
    when(sync.refresh(any(), any(), anyString()))
        .thenReturn(new Heads(Optional.of(BASE)));
    readiness = new BoardReadiness(boards, settings, sync,
        new org.tubalabs.canai.app.jobs.JobHistory());
    doCallRealMethod().when(git).open(any(), any(), any(), any(), anyBoolean());
    when(git.open(any(), any(), anyString(), anyString(), anyBoolean(), any())).thenAnswer(call ->
        new Checkout(Files.createDirectories(call.getArgument(1)), call.getArgument(2),
            BASE, BASE));
    when(git.publish(any(), any(), anyString())).thenReturn(SOURCE);
    when(merges.includes(any(), eq(BASE), eq(HEAD))).thenReturn(true);
    when(merges.fetch(any(), any(), eq("test"))).thenReturn(BASE);
    when(merges.fetch(any(), any(), eq("main"))).thenReturn(SOURCE);
    when(merges.verify(any(), any(), any(), any())).thenReturn(HEAD);
    final TicketKnowledge knowledge = new TicketKnowledge(memories, prompts);
    dependencies = new DependencyGate(boards, readiness, merges, git, runtime, settings);
    final SubtaskMedia media = new SubtaskMedia(files,
        new ExportStorage(1048576, 2097152, 4194304));
    testing = new TestingOperations(boards, settings, runtime, dependencies, git, merges, media);
    runner = new TicketHarnessRunner(harnesses, files, boards, progress, pauses, runs,
        new TicketSessionStore(runtime, RepositoryYaml.builder().build()), testing,
        new TicketKnowledgeUsage(memories), mock(RepositoryContexts.class), steering, prompts);
    final TicketStepAttempts attempts = new TicketStepAttempts(prompts,
        new TicketClassification(memories, settings, prompts, runner), runner);
    final TicketStepHistory history = new TicketStepHistory(prompts);
    hooks = spy(new TicketStageHooks(createHookSettings(boards), settings,
        runtime, hookProblems(runtime), mock(OperationalAlerts.class)));
    final TicketCleanupPolicy cleanup = new TicketCleanupPolicy(settings, boards, merges);
    final BoardTicketCancellation cancellation =
        new BoardTicketCancellation(cleanup, prompts, hooks, runtime, cleanupWorkspaces);
    final TicketPublication publication =
        new TicketPublication(settings, hooks, successes, knowledge, dependencies, deployments);
    final TestingHandoff handoff = new TestingHandoff(boards, merges, git, hooks, publication);
    operations = spy(new MaintenanceOperations(runtime, null, null, null));
    approvals = new MaintenanceApproval(prompts, operations);
    yolo = new YoloApproval(settings, prompts);
    final TicketSource sources = new TicketSource(git, dependencies);
    final TicketWorkspace workspaces = new TicketWorkspace(runtime, git, attempts, hooks,
        new WorkspacePools(runtime, settings, trust), media, trust);
    workflow = new BoardTicketWorkflow(boards, new TicketMaintenance(attempts, operations, approvals),
        new TicketYolo(attempts, yolo, history), new TicketDreaming(attempts, dreams),
        new TicketHealth(attempts, prompts, boards, settings),
        new TicketDesign(attempts, history, hooks),
        new TicketFeatureTest(attempts, history, runtime, snapshots, trust),
        new TicketImplementation(workspaces, history, hooks, sources, handoff, knowledge, files),
        cancellation,
        new TicketIntegration(boards, settings, merges, attempts, history,
            new MergeVerification(prompts),
            publication,
            runtime, dependencies, progress, trust),
        new ReleasePreparation(boards, settings, merges, hooks, runtime, trust),
        workspaces, dependencies,
        new TicketRepairWorker(boards, prompts, runner, runtime, git, merges, dependencies,
            new BuildRepair(hooks, new ResourceLeaseManager(settings), progress), trust), attempts);
    queue = new BoardTicketQueue(boards, tickets, settings, harnesses, readiness,
        dependencies);
  }

  @AfterEach
  void closeBoardFiles() throws IOException {
    if (boardFiles != null) {
      boardFiles.close();
    }
  }

  @ParameterizedTest
  @Tag("native-runtime")
  @EnumSource(value = PromptType.class, names = {"DESIGN", "IMPLEMENTATION",
      "IMPLEMENTATION_RESUME", "TEST_FEATURE"})
  void steersOnlyTheOpenAttemptAndSavesTheAnswerBeforeCompletion(PromptType type)
      throws Exception {
    final TicketGitRepoStorage store = tickets.forBoard(board);
    final TicketId id = store.tickets().createTicket(new TicketDraft("Regions", "",
        TicketPriority.HIGH, true, ENGINE, ENGINE).toBuilder()
        .type(type == PromptType.TEST_FEATURE ? TicketType.TEST_FEATURE : TicketType.IMPLEMENTATION)
        .skipDesign(type != PromptType.DESIGN).build()).id();
    if (type == PromptType.IMPLEMENTATION) {
      final Path stream = store.checkout().resolve(CanaiDirectory.NAME).resolve("tickets")
          .resolve(id.value()).resolve("ticket.jsonl");
      final String retired = Files.readString(stream).replace("IMPLEMENTATION",
          "MICRO_IMPLEMENTATION");
      assertThat(retired).contains("MICRO_IMPLEMENTATION");
      Files.writeString(stream, retired);
      tickets.refresh(board);
      assertThat(store.metadata(id).type()).isEqualTo(TicketType.IMPLEMENTATION);
    }
    if (type == PromptType.IMPLEMENTATION_RESUME) {
      when(harness.start(any())).thenReturn(completed(QUESTION));
      run(next(""));
      final TicketInputDbo input = store.input().current(id).orElseThrow();
      store.input().answer(id, input.ticketVersion(), input.id(), "Europe");
    }
    final Optional<AgentClient> client = type == PromptType.IMPLEMENTATION
        ? Optional.of(new AgentFixture(home.resolve("service"), harness).connect(admission, settings))
        : Optional.empty();
    final TicketWorkCandidate candidate = next("");
    final TicketLeaseDbo lease = store.leases().claim(candidate.ticket(), UUID.randomUUID(),
        candidate.cutoff()).orElseThrow();
    final TicketExecution execution = new TicketExecution(board, store, lease, client,
        Optional.empty());
    final CompletableFuture<HarnessResult> result = new CompletableFuture<>();
    final HarnessRun process = mock(HarnessRun.class);
    when(process.completion()).thenReturn(result);
    final List<String> received = new ArrayList<>();
    final AtomicReference<HarnessRequest> active = new AtomicReference<>();
    when(harness.start(any())).thenAnswer(call -> {
      final HarnessRequest request = call.getArgument(0);
      active.set(request);
      request.responseText().orElseThrow().steering((message, receipt) -> {
        received.add(message);
        receipt.accept(Delivery.ACCEPTED);
      });
      return process;
    });
    try (final ExecutorService pool = Executors.newVirtualThreadPerTaskExecutor()) {
      final Future<?> worker = pool.submit(() -> {
        workflow.run(execution, candidate.ticket());
        return null;
      });
      try {
        await().until(() -> steering.listening(board.id(), id).isPresent() || worker.isDone());
        if (worker.isDone()) {
          worker.get();
        }
        final Steering target = steering.listening(board.id(), id).orElseThrow();
        assertThat(target.stage()).isEqualTo(type);
        assertThat(active.get().access()).isEqualTo(type.integratesTesting()
            ? Access.WORKSPACE_WRITE : Access.READ_ONLY);
        final String text = type == PromptType.DESIGN ? "Which region?" : "Use Europe";
        final TicketAttachmentUpload file = new TicketAttachmentUpload("map.txt", "text/plain",
            () -> new ByteArrayInputStream(new byte[]{42}));
        final UUID submission = UUID.randomUUID();
        assertThat(steering.send(board.id(), id, target.exchange(), submission, "Reviewer",
            text, List.of(file))).isEqualTo(Delivery.ACCEPTED);
        assertThat(received).singleElement().asString().contains(text, "map.txt", "reply");
        active.get().responseText().orElseThrow().append("progress", "Working");
        active.get().responseText().orElseThrow().reply("Europe.");
        await().until(() -> store.comments().list(id).size() == 2);
        assertThat(result).isNotDone();
        final List<TicketCommentDbo> saved = store.comments().list(id);
        assertThat(saved).extracting(TicketCommentDbo::content).containsExactly(text, "Europe.");
        assertThat(saved).extracting(TicketCommentDbo::userId).containsExactly("Reviewer", "AI");
        assertThat(saved).allMatch(comment -> comment.steering().orElseThrow().equals(target)
            && comment.status() == TicketStatus.RUNNING && comment.created() != null);
        assertThat(saved.getLast().assistant()).isTrue();
        assertThat(store.attachments().list(id)).hasSize(1);
        result.complete(new HarnessResult(QUESTION, Optional.empty(), Optional.empty()));
        worker.get(10, TimeUnit.SECONDS);
        assertThat(store.input().current(id)).isPresent();
        assertThat(steering.send(board.id(), id, target.exchange(), UUID.randomUUID(),
            "Reviewer", "Late", List.of())).isEqualTo(Delivery.REJECTED);
        assertThat(received).hasSize(1);
      } finally {
        result.cancel(false);
      }
    } finally {
      store.leases().release(lease);
    }
  }

  @Test
  void refusesStaleSteeringAcrossSequentialItems() throws Exception {
    final TicketGitRepoStorage store = tickets.forBoard(board);
    final TicketId id = sequential(store, 2);
    doCallRealMethod().when(contracts).sequential();
    doCallRealMethod().when(contracts).forRequest(any(), any(), any());
    checkpointHistory(1);
    final List<String> received = new ArrayList<>();
    UUID previous = UUID.randomUUID();
    for (int item = 1; item <= 2; item++) {
      final CompletableFuture<HarnessResult> result = new CompletableFuture<>();
      final HarnessRun process = mock(HarnessRun.class);
      when(process.completion()).thenReturn(result);
      doAnswer(call -> {
        final HarnessRequest request = call.getArgument(0);
        request.responseText().orElseThrow().steering((message, receipt) -> {
          received.add(message);
          receipt.accept(Delivery.ACCEPTED);
        });
        return process;
      }).when(harness).start(any());
      try (final ExecutorService pool = Executors.newVirtualThreadPerTaskExecutor()) {
        final Future<?> task = pool.submit(() -> {
          run(next(""));
          return null;
        });
        try {
          await().until(() -> steering.listening(board.id(), id).isPresent() || task.isDone());
          final Steering target = steering.listening(board.id(), id).orElseThrow();
          assertThat(target.subtask()).contains(item);
          final TicketProgress.Estimate live = progress.observe(board.id()).get(id.value());
          assertThat(live.percent()).isNull();
          assertThat(live.subtasks().processed()).isEqualTo(item - 1);
          assertThat(live.subtasks().total()).isEqualTo(2);
          when(process.progress()).thenReturn(OptionalInt.of(40));
          final TicketProgress.Estimate updated = progress.forBoard(board.id()).get(id.value());
          assertThat(updated.percent()).isEqualTo(40);
          assertThat(updated.subtasks()).isEqualTo(live.subtasks());
          assertThat(steering.send(board.id(), id, previous, UUID.randomUUID(), "User",
              "Stale", List.of())).isEqualTo(Delivery.REJECTED);
          assertThat(steering.send(board.id(), id, target.exchange(), UUID.randomUUID(), "User",
              "Item " + item, List.of())).isEqualTo(Delivery.ACCEPTED);
          assertThat(received).hasSize(item);
          previous = target.exchange();
          final String response = """
              {"outcome":"continue","sequence":%d,"item":%d,"action":"%s","evidence":"Checked"}
              """.formatted(item - 1, item, item == 1 ? "complete" : "no_change");
          result.complete(new HarnessResult(response, Optional.empty(), Optional.empty()));
          task.get(10, TimeUnit.SECONDS);
        } finally {
          result.cancel(false);
        }
      }
    }
    assertThat(store.subtasks().progress(id).finished()).isTrue();
    assertThat(store.comments().list(id)).extracting(TicketCommentDbo::content)
        .containsExactly("Item 1", "Item 2");
  }

  private TicketId sequential(TicketGitRepoStorage store, int count) throws IOException {
    legacyPublishingContracts();
    final TicketDraft draft = new TicketDraft("Units", "Check each\n## Ordered subtasks\n"
        + "Unit\n".repeat(count), TicketPriority.HIGH, true, ENGINE, ENGINE)
        .toBuilder().type(TicketType.SEQUENTIAL).skipDesign(true).build();
    return store.register(draft, List.of(), List.of(), List.of(), "User").id();
  }

  private TicketId legacySequential(TicketGitRepoStorage store, int count) throws IOException {
    final TicketId id = sequential(store, count);
    doReturn(SavedImplementation.prior("implementation-v12"))
        .when(contracts).sequential();
    return id;
  }

  private AtomicInteger checkpointHistory(int commits) {
    final AtomicInteger number = new AtomicInteger();
    final AtomicReference<String> revision = new AtomicReference<>(BASE);
    doAnswer(call -> new Checkout(Files.createDirectories(call.getArgument(1)),
        call.getArgument(2), revision.get(), BASE)).when(git)
        .open(any(), any(), any(), any(), anyBoolean(), any());
    when(git.checkpoint(any(), any(), anyString())).thenAnswer(call -> {
      final Checkout actual = call.getArgument(1);
      assertThat(actual.head()).isEqualTo(revision.get());
      final int index = number.incrementAndGet();
      revision.set(index == commits ? SOURCE : "%040x".formatted(index));
      return revision.get();
    });
    return number;
  }

  private String item(UUID exchange, String action, long sequence, int item) {
    return testing.subtask(board, exchange, new SubtaskCommand(action, sequence, item,
        action.equals("fail") ? "Label missing" : "Checked " + item)).orElseThrow();
  }

  private SubtaskImage screenshot(HarnessRequest request, long sequence, int item, int width)
      throws IOException {
    final UUID exchange = UUID.fromString(request.runDirectory().getFileName().toString());
    final Path file = Files.createDirectories(request.reportDirectory().orElseThrow()
        .resolve(sequence + "-" + item)).resolve("board.png");
    final SubtaskCommand register = new SubtaskCommand("images", sequence, item, "",
        List.of("board.png"), List.of());
    Files.writeString(file, "invalid");
    assertThat(testing.subtask(board, exchange, register).orElseThrow()).startsWith("BLOCKED");
    Files.write(file, new byte[1048577]);
    assertThat(testing.subtask(board, exchange, register).orElseThrow()).startsWith("BLOCKED");
    ImageIO.write(new BufferedImage(width, 10, BufferedImage.TYPE_INT_RGB), "png", file.toFile());
    final String result = testing.subtask(board, exchange, register).orElseThrow();
    assertThat(result).startsWith("[").doesNotContain("board.png", "base64", "report");
    final JsonNode ref = new ObjectMapper().readTree(result).get(0);
    Files.writeString(file, "replaced");
    return new SubtaskImage(ref.get("name").asText(), UUID.fromString(ref.get("fileId").asText()),
        "Board " + width);
  }

  private void checkImage(TicketId id, int item, int attempt, int width) throws IOException {
    final TicketGitRepoStorage store = reopened();
    final UUID key = store.subtasks().history(id, item).get(attempt).id();
    final List<SubtaskImageDbo> images = store.subtasks().images().list(id, key);
    assertThat(images).singleElement().extracting(SubtaskImageDbo::alt).isEqualTo("Board " + width);
    final byte[] png = store.subtasks().images().png(id, images.getFirst().id(), false);
    assertThat(ImageIO.read(new ByteArrayInputStream(png)).getWidth()).isEqualTo(width);
  }

  @Test
  @Tag("native-runtime")
  void sequentialRejectsAnotherTicketsImageEvenAtTheSamePosition() throws IOException {
    final TicketGitRepoStorage store = tickets.forBoard(board);
    final TicketId first = sequential(store, 2);
    final TicketId second = sequential(store, 2);
    checkpointHistory(0);
    final AtomicReference<SubtaskImage> previous = new AtomicReference<>();
    when(harness.start(any())).thenAnswer(call -> {
      final HarnessRequest request = call.getArgument(0);
      final UUID exchange = UUID.fromString(request.runDirectory().getFileName().toString());
      final SubtaskImage local = screenshot(request, 0, 1, 59);
      if (previous.get() != null) {
        assertThat(testing.subtask(board, exchange, new SubtaskCommand("no_change", 0, 1,
            "Foreign", List.of(), List.of(previous.get()))).orElseThrow()).startsWith("BLOCKED");
      }
      previous.set(local);
      assertThat(testing.subtask(board, exchange, new SubtaskCommand("no_change", 0, 1,
          "Local", List.of(), List.of(local))).orElseThrow()).startsWith("CONTINUE");
      return completed("""
          {"outcome":"needs_input","questions":["Which label?"],"progress":"Checked first"}
          """);
    });
    run(next(""));
    run(next(""));
    checkImage(first, 1, 0, 59);
    checkImage(second, 1, 0, 59);
    final UUID key = new UUID(1, 0);
    final UUID other = store.subtasks().images().list(first, key).getFirst().id();
    assertThatThrownBy(() -> store.subtasks().images().png(second, other, false))
        .isInstanceOf(NoSuchElementException.class);
  }

  @Test
  @Tag("native-runtime")
  void sequentialPendingImagesSurviveReconciliationAndClearOnNoChanges() throws IOException {
    final TicketGitRepoStorage store = tickets.forBoard(board);
    final TicketId id = sequential(store, 2);
    checkpointHistory(0);
    doThrow(GitFailure.NO_TICKET_COMMIT.failure()).doThrow(GitFailure.SOURCE_CHANGED.failure())
        .doReturn(SOURCE).when(git).checkpoint(any(), any(), anyString());
    when(harness.start(any())).thenAnswer(call -> {
      final HarnessRequest request = call.getArgument(0);
      final UUID exchange = UUID.fromString(request.runDirectory().getFileName().toString());
      final SubtaskImage image = screenshot(request, 0, 1, 31);
      final SubtaskCommand complete = new SubtaskCommand("complete", 0, 1, "Checked",
          List.of(), List.of(image));
      assertThat(testing.subtask(board, exchange, complete).orElseThrow()).startsWith("NO_CHANGES");
      assertThat(store.subtasks().images().list(id, new UUID(1, 0))).isEmpty();
      assertThat(testing.subtask(board, exchange, complete).orElseThrow()).startsWith("BLOCKED");
      final SubtaskProgressDbo pending = reopened().subtasks().progress(id);
      assertThat(pending.pending()).isPresent();
      final UUID reserved = store.subtasks().pendingImages(pending).getFirst().id();
      assertThatThrownBy(() -> store.subtasks().images().png(id, reserved, false))
          .isInstanceOf(NoSuchElementException.class);
      assertThat(item(exchange, "status", 0, 0)).startsWith("CONTINUE");
      assertThat(item(exchange, "status", 0, 0)).startsWith("CONTINUE");
      return completed("""
          {"outcome":"needs_input","questions":["Which label?"],"progress":"Saved first"}
          """);
    });
    run(next(""));
    assertThat(store.subtasks().history(id, 1)).hasSize(1);
    checkImage(id, 1, 0, 31);
  }

  @Test
  @Tag("native-runtime")
  void sequentialVerificationStaysWithEachAttempt() throws IOException {
    final TicketGitRepoStorage store = tickets.forBoard(board);
    final TicketId id = sequential(store, 3);
    final AtomicInteger commits = checkpointHistory(2);
    final AtomicReference<SubtaskImage> prior = new AtomicReference<>();
    when(harness.start(any())).thenAnswer(call -> {
      final HarnessRequest request = call.getArgument(0);
      final UUID exchange = UUID.fromString(request.runDirectory().getFileName().toString());
      final long sequence = store.subtasks().progress(id).sequence();
      final ObjectMapper json = new ObjectMapper();
      if (sequence == 0) {
        final SubtaskImage first = screenshot(request, 0, 1, 13);
        prior.set(first);
        assertThat(testing.subtask(board, exchange, new SubtaskCommand("no_change", 0, 1,
            " ", List.of(), List.of(first))).orElseThrow()).startsWith("BLOCKED");
        assertThat(testing.subtask(board, exchange, new SubtaskCommand("no_change", 0, 1,
            "Matches", List.of(), List.of(first))).orElseThrow()).startsWith("CONTINUE");
        checkImage(id, 1, 0, 13);
        assertThat(commits.get()).isZero();
        return completed("""
            {"outcome":"needs_input","questions":["Which label?"],"progress":"Checked first"}
            """);
      }
      assertThat(testing.subtask(board, exchange, new SubtaskCommand("complete", sequence, 2,
          "Reviewed", List.of(), List.of(prior.get()))).orElseThrow()).startsWith("BLOCKED");
      if (sequence == 1) {
        final SubtaskImage failed = screenshot(request, 1, 2, 17);
        prior.set(failed);
        return completed("""
            {"outcome":"continue","sequence":1,"item":2,"action":"fail","images":[%s],
             "evidence":"Label missing","checkpoints":[{"item":1,"action":"no_change"}]}
            """.formatted(json.writeValueAsString(failed)));
      }
      final SubtaskImage retry = screenshot(request, sequence, 2, 19);
      assertThat(testing.subtask(board, exchange, new SubtaskCommand("complete", sequence, 2,
          "Fixed", List.of(), List.of(retry))).orElseThrow()).startsWith("CONTINUE");
      assertThat(testing.subtask(board, exchange, new SubtaskCommand("correct", sequence + 1, 1,
          "Fixed", List.of(), List.of(retry))).orElseThrow()).startsWith("BLOCKED");
      final SubtaskImage correction = screenshot(request, sequence + 1, 1, 23);
      return completed("""
          {"outcome":"continue","sequence":%d,"item":1,"action":"correct","images":[%s],
           "evidence":"Aligned","checkpoints":[{"item":2,"action":"complete"}]}
          """.formatted(sequence + 1, json.writeValueAsString(correction)));
    });
    run(next(""));
    final TicketInputDbo input = store.input().current(id).orElseThrow();
    checkImage(id, 1, 0, 13);
    store.input().answer(id, input.ticketVersion(), input.id(), "North");
    run(next(""));
    final UUID failure = reopened().subtasks().progress(id).failure().orElseThrow();
    checkImage(id, 2, 0, 17);
    store.decideSubtask(id, store.metadata(id).version(), failure, Decision.RETRY, 0);
    run(next(""));
    assertThat(commits.get()).isEqualTo(2);
    assertThat(store.subtasks().history(id, 1)).hasSize(2);
    checkImage(id, 1, 0, 13);
    checkImage(id, 1, 1, 23);
    checkImage(id, 2, 0, 17);
    checkImage(id, 2, 1, 19);
  }

  @Test
  void sequentialUnchangedItemsResumeAndRemainCorrectable() throws IOException {
    final TicketGitRepoStorage store = tickets.forBoard(board);
    final TicketId id = sequential(store, 3);
    final AtomicInteger commits = checkpointHistory(2);
    final AtomicInteger turns = new AtomicInteger();
    when(harness.start(any())).thenAnswer(call -> {
      final HarnessRequest request = call.getArgument(0);
      final UUID exchange = UUID.fromString(request.runDirectory().getFileName().toString());
      if (turns.incrementAndGet() == 3) {
        assertThat(refresh(exchange)).isEqualTo("READY source=" + SOURCE + " target=" + BASE);
        assertThat(publish(exchange, SOURCE, BASE, List.of())).isEqualTo("PUBLISHED " + HEAD);
        return completed(published(SUPPORTED, HEAD));
      }
      assertThat(request.prompt()).contains("no_change", "already satisfied");
      if (store.subtasks().progress(id).sequence() == 0) {
        assertThat(item(exchange, "no_change", 0, 2)).startsWith("BLOCKED");
        assertThat(testing.subtask(board, exchange, new SubtaskCommand("no_change", 0, 1, " ")))
            .hasValueSatisfying(reply -> assertThat(reply).startsWith("BLOCKED"));
        return completed("""
            {"outcome":"continue","sequence":0,"item":1,"action":"no_change",
             "evidence":"Checked 1","checkpoints":[]}
            """);
      }
      assertThat(item(exchange, "inspect", 0, 1)).contains("No change required", "Checked 1");
      assertThat(item(exchange, "complete", 1, 2)).contains("3/3");
      assertThat(item(exchange, "correct", 2, 1)).contains("3/3");
      assertThat(item(exchange, "no_change", 3, 3)).startsWith("BLOCKED");
      return completed("""
          {"outcome":"continue","sequence":3,"item":3,"action":"no_change",
           "evidence":"Checked 3","checkpoints":[{"item":2,"action":"complete"},
           {"item":1,"action":"correct"}]}
          """);
    });
    run(next(""));
    assertThat(commits.get()).isZero();
    assertThat(reopened().subtasks().history(id, 1)).singleElement().satisfies(event -> {
      assertThat(event.commit()).isEmpty();
      assertThat(event.evidence()).isEqualTo("Checked 1");
    });
    run(next(""));
    assertThat(reopened().subtasks().progress(id).completed()).isEqualTo(3);
    run(next(""));
    assertThat(commits.get()).isEqualTo(2);
    assertThat(store.subtasks().history(id, 1)).hasSize(2);
    assertThat(store.metadata(id).status()).isEqualTo(TicketStatus.TEST);
    final String branch = TicketBranchName.forTicket(store.metadata(id));
    verify(git, times(2)).checkpoint(any(), argThat(item -> item.branch().equals(branch)),
        anyString());
    verify(merges).publish(any(), any(), any(), eq(HEAD));
  }

  @Test
  void sequentialInterruptedBatchConfirmsEarlierCheckpointWithoutRepeatingIt() throws IOException {
    final TicketGitRepoStorage store = tickets.forBoard(board);
    final TicketId id = sequential(store, 2);
    final AtomicInteger commits = checkpointHistory(1);
    when(harness.start(any())).thenAnswer(call -> {
      final HarnessRequest request = call.getArgument(0);
      final UUID exchange = UUID.fromString(request.runDirectory().getFileName().toString());
      if (commits.get() == 0) {
        assertThat(item(exchange, "complete", 0, 1)).startsWith("CONTINUE");
        return completed("""
            {"outcome":"needs_input","questions":["Which label?"],"progress":"Saved first"}
            """);
      }
      assertThat(request.prompt()).contains("Current item 2", "Current sequence 1");
      assertThat(item(exchange, "fail", 1, 2)).startsWith("BLOCKED");
      return completed("""
          {"outcome":"continue","sequence":1,"item":2,"action":"fail",
           "evidence":"Label missing","checkpoints":[{"item":1,"action":"complete"}]}
          """);
    });
    run(next(""));
    final TicketInputDbo input = store.input().current(id).orElseThrow();
    store.input().answer(id, input.ticketVersion(), input.id(), "North");
    run(next(""));
    assertThat(commits.get()).isOne();
    assertThat(reopened().subtasks().progress(id).failure()).isPresent();
    assertThat(store.subtasks().history(id, 1)).hasSize(1);
    assertThat(store.subtasks().history(id, 2)).hasSize(1);
    verify(git).isolateFailedItem(any(), any());
  }

  @Test
  void sequentialNoChangeRequiresCleanEvidenceAndDoesNotPublishTheBase() throws IOException {
    final TicketGitRepoStorage store = tickets.forBoard(board);
    final TicketId id = legacySequential(store, 1);
    checkpointHistory(0);
    doThrow(GitFailure.DIRTY_RESULT.failure()).doNothing().when(git).requireReviewed(any());
    doThrow(GitFailure.NO_TICKET_COMMIT.failure()).when(git).checkpoint(any(), any(), any());
    when(harness.start(any())).thenAnswer(call -> {
      final HarnessRequest request = call.getArgument(0);
      final UUID exchange = UUID.fromString(request.runDirectory().getFileName().toString());
      assertThat(item(exchange, "no_change", 0, 1)).startsWith("BLOCKED");
      assertThat(item(exchange, "complete", 0, 1)).startsWith("NO_CHANGES").contains("no_change");
      assertThat(store.subtasks().history(id, 1)).isEmpty();
      assertThat(item(exchange, "no_change", 0, 1)).startsWith("VERIFY").contains("1 completed");
      assertThat(refresh(exchange)).startsWith("BLOCKED No completed changes");
      return completed("""
          {"outcome":"failed","reason":"Nothing to merge","progress":"Already satisfied"}
          """);
    });
    run(next(""));
    assertThat(reopened().subtasks().history(id, 1)).hasSize(1);
    verify(git, never()).publish(any(), any(), any());
    verify(merges, never()).publish(any(), any(), any(), any());
  }

  @Test
  void sequentialBatchResumesAndCorrectsOnlyAffectedWork() throws IOException {
    final TicketGitRepoStorage store = tickets.forBoard(board);
    final TicketId id = sequential(store, 102);
    final AtomicInteger commits = checkpointHistory(103);
    when(harness.start(any())).thenAnswer(call -> {
      final HarnessRequest request = call.getArgument(0);
      final UUID exchange = UUID.fromString(request.runDirectory().getFileName().toString());
      if (commits.get() == 103) {
        assertThat(refresh(exchange)).startsWith("READY");
        assertThat(publish(exchange, SOURCE, BASE, List.of())).isEqualTo("PUBLISHED " + HEAD);
        return completed(published(SUPPORTED, HEAD));
      }
      assertThat(request.prompt()).contains("Work on the current item", "no_change")
          .doesNotContain("## Knowledge suggestions", "Inspect git log and diff");
      assertThat(store.leases().current(id)).isPresent();
      if (commits.get() == 0) {
        assertThat(refresh(exchange)).startsWith("BLOCKED");
        final List<String> actions = new ArrayList<>();
        for (int i = 1; i <= 100; i++) {
          actions.add("{\"item\":" + i + ",\"action\":\"complete\"}");
          assertThat(item(exchange, "complete", i - 1, i)).startsWith("CONTINUE");
        }
        assertThat(item(exchange, "complete", 99, 100)).contains("101/102");
        return completed("""
            {"outcome":"continue","sequence":100,"item":101,"action":"complete",
             "evidence":"Checked 101","checkpoints":[%s]}
            """.formatted(String.join(",", actions)));
      }
      assertThat(request.prompt()).contains("Checked 101");
      assertThat(item(exchange, "status", 0, 0)).contains("102/102");
      assertThat(item(exchange, "correct", 101, 2)).contains("102/102");
      return completed("""
          {"outcome":"continue","sequence":102,"item":102,"action":"complete",
           "evidence":"Checked 102","checkpoints":[{"item":2,"action":"correct"}]}
          """);
    });
    run(next(""));
    assertThat(reopened().subtasks().progress(id).completed()).isEqualTo(101);
    run(next(""));
    assertThat(commits.get()).isEqualTo(103);
    run(next(""));
    assertThat(store.subtasks().history(id, 2)).hasSize(2);
    assertThat(store.subtasks().history(id, 3)).hasSize(1);
    assertThat(store.metadata(id).status()).isEqualTo(TicketStatus.TEST);
    verify(merges).publish(any(), any(), any(), eq(HEAD));
  }

  @Test
  void sequentialRetrySkipAndPersistentPolicy() throws IOException {
    final TicketGitRepoStorage store = tickets.forBoard(board);
    final TicketId id = legacySequential(store, 4);
    final AtomicInteger commits = checkpointHistory(1);
    when(harness.start(any())).thenAnswer(call -> {
      final HarnessRequest request = call.getArgument(0);
      final UUID exchange = UUID.fromString(request.runDirectory().getFileName().toString());
      if (commits.get() == 0) {
        assertThat(item(exchange, "complete", 0, 1)).startsWith("CONTINUE");
      }
      final SubtaskProgressDbo state = store.subtasks().progress(id);
      final String reply = item(exchange, "fail", state.sequence(), state.item());
      if (reply.startsWith("VERIFY")) {
        assertThat(refresh(exchange)).startsWith("READY");
        assertThat(publish(exchange, SOURCE, BASE, List.of())).isEqualTo("PUBLISHED " + HEAD);
        return completed(published(SUPPORTED, HEAD));
      }
      final String reason = reply.startsWith("PAUSED") ? "Label missing" : "SUBTASK_BATCH";
      return completed("""
          {"outcome":"failed","reason":"%s","progress":"Checked label"}
          """.formatted(reason));
    });
    for (final Decision decision : List.of(Decision.RETRY, Decision.SKIP, Decision.AUTOMATIC)) {
      run(next(""));
      assertThat(queue.scan(settings.loadScheduling(), Instant.now(), key -> false)).isEmpty();
      assertThat(store.leases().current(id)).isEmpty();
      final UUID failed = reopened().subtasks().progress(id).failure().orElseThrow();
      assertThat(store.blocker(id).orElseThrow().reference()).isEqualTo(failed);
      store.decideSubtask(id, store.metadata(id).version(), failed, decision, 2);
    }
    for (int i = 0; i < 5; i++) {
      assertThat(reopened().subtasks().progress(id).limit()).contains(2);
      run(next(""));
    }
    assertThat(store.subtasks().history(id, 2)).hasSize(2);
    assertThat(store.subtasks().history(id, 3)).hasSize(3);
    assertThat(store.subtasks().history(id, 4)).hasSize(3);
    assertThat(store.subtasks().progress(id).skipped()).isEqualTo(3);
    assertThat(store.metadata(id).status()).isEqualTo(TicketStatus.TEST);
    verify(git, times(8)).isolateFailedItem(any(), any());
    verify(merges).publish(any(), any(), any(), eq(HEAD));
  }

  @ParameterizedTest
  @ValueSource(booleans = {true, false})
  void sequentialStopOrCancel(boolean cancel) throws IOException {
    final TicketGitRepoStorage store = tickets.forBoard(board);
    when(harness.supportsRepositoryCleanup()).thenReturn(true);
    settings.saveBoardSettings(board, settings.loadActualSettings(board).orElseThrow()
        .toBuilder().suggestedWithdrawTicketEngine(Optional.of(ENGINE)).build());
    final TicketId id = legacySequential(store, 4);
    final AtomicInteger commits = checkpointHistory(1);
    when(harness.start(any())).thenAnswer(call -> {
      final HarnessRequest request = call.getArgument(0);
      final UUID exchange = UUID.fromString(request.runDirectory().getFileName().toString());
      if (commits.get() == 0) {
        assertThat(item(exchange, "complete", 0, 1)).startsWith("CONTINUE");
        assertThat(item(exchange, "fail", 1, 2)).startsWith("PAUSED");
        return completed("""
            {"outcome":"failed","reason":"Label missing","progress":"One saved"}
            """);
      }
      if (cancel) {
        return completed("""
            {"outcome":"canceled","summary":"Clean","revertedCommits":[],
             "localBranch":"deleted","remoteBranch":"absent"}
            """);
      }
      assertThat(item(exchange, "status", 0, 0)).startsWith("VERIFY")
          .contains("1 completed", "0 skipped", "2 unattempted", "1 failed");
      assertThat(refresh(exchange)).isEqualTo("READY source=" + SOURCE + " target=" + BASE);
      return completed("""
          {"outcome":"failed","reason":"Combined checks failed","progress":"Not published"}
          """);
    });
    run(next(""));
    final UUID failure = store.subtasks().progress(id).failure().orElseThrow();
    final long version = store.metadata(id).version();
    if (cancel) {
      store.cancellations().request(id, version, failure, "Reviewer");
    } else {
      store.decideSubtask(id, version, failure, Decision.STOP, 0);
    }
    run(next(""));
    assertThat(commits.get()).isOne();
    assertThat(store.metadata(id).status()).isEqualTo(cancel ? TicketStatus.DONE
        : TicketStatus.RUNNING);
    if (!cancel) {
      assertThat(store.blocker(id)).isPresent();
    }
    verify(merges, never()).publish(any(), any(), any(), any());
  }

  @Test
  @Tag("native-runtime")
  void correctsPublishedGoalOnceWithOriginalEvidenceAndImages() throws IOException {
    doCallRealMethod().when(contracts).forRequest(any(), any(), any());
    final TicketGitRepoStorage store = tickets.forBoard(board);
    final TicketId id = aiTicket(store);
    final UUID goal = store.goals().add(id, 0, "Tester", "Verify region").id();
    final UUID wrong = UUID.randomUUID();
    final String result = """
        {"goalId":"%s","verdict":"PASSED","comment":"Opened settings","observed":"Oslo"}
        """.formatted(goal);
    final String corrected = reviewed(published(withGoals(result), HEAD), SOURCE, BASE)
        .replace("\"images\":[]", "\"images\":[{\"file\":\"region.png\",\"alt\":\"Region\"}]");
    final String invalid = corrected.replace(goal.toString(), wrong.toString());
    when(harness.supportsTextOnly()).thenReturn(true);
    when(harness.start(any())).thenAnswer(call -> {
      final HarnessRequest request = call.getArgument(0);
      if (request.operation() == HarnessRequest.Operation.IMPLEMENTATION) {
        ImageIO.write(new BufferedImage(5, 5, BufferedImage.TYPE_INT_RGB), "png",
            request.reportDirectory().orElseThrow().resolve("region.png").toFile());
        return completed(invalid);
      }
      assertThat(request.operation()).isEqualTo(HarnessRequest.Operation.TEXT_ONLY);
      assertThat(request.access()).isEqualTo(Access.READ_ONLY);
      assertThat(request.workspace()).isEmptyDirectory();
      assertThat(request.mcp()).isEmpty();
      assertThat(request.thread()).isEmpty();
      assertThat(request.reportDirectory()).isEmpty();
      assertThat(request.prompt()).contains(invalid, "Verify region", "Missing goalId " + goal,
          "goalResults[0].goalId unexpected ID " + wrong);
      return completed(corrected);
    });
    run(next(""));
    final TicketGitRepoStorage saved = reopened();
    final TicketMergeDbo receipt = saved.tested(id, 1).orElseThrow();
    assertThat(receipt.verified()).contains(HEAD);
    assertThat(saved.metadata(id).responseVersion()).isOne();
    assertThat(saved.metadata(id).status()).isEqualTo(TicketStatus.TEST);
    assertThat(saved.aiTests().history(id)).singleElement().satisfies(test -> {
      assertThat(test.testedGoalText()).isEqualTo("Verify region");
      assertThat(test.comment()).contains("Oslo");
    });
    final UUID exchange = receipt.reportExchange().orElseThrow();
    assertThat(saved.reportImages().png(id, exchange, "region.png")).isNotEmpty();
    assertThat(saved.prompts().history(id)).hasSize(2);
    verify(harness, times(2)).start(any());
    verify(git, never()).publish(any(), any(), anyString());
    verify(merges, never()).publish(any(), any(), any(), any());
    verify(hooks).run(any(), eq(TicketHook.BEGIN_MANUAL_TEST), anyLong(), any(), any());
  }

  @ParameterizedTest
  @ValueSource(booleans = {true, false})
  void recoversCorrectionReservationWithoutResubmission(boolean answered) throws IOException {
    final TicketGitRepoStorage store = tickets.forBoard(board);
    final TicketId id = create(store, TicketPriority.HIGH).id();
    when(harness.start(any())).thenReturn(completed("{}"));
    run(next(""));
    final UUID first = diagnostic(store, id).id();
    store.retryInvalidReply(id, store.metadata(id).version(), first, "", Optional.of("Use plan"));
    final TicketPromptRequestDbo correction = store.startCorrection(
        store.prompts().currentInvalidReply(id).orElseThrow(), Optional.empty(),
        store.prompts().find(id, first).orElseThrow().message());
    if (answered) {
      store.promptResponses().record(new TicketPromptResponseDbo(id, correction.id(), true,
          DESIGN, correction.timestamp(), Optional.empty(), Optional.empty(), Optional.empty()));
    }
    final TicketGitRepoStorage restarted = reopened();
    run(new TicketWorkCandidate(board, restarted, restarted.metadata(id), Tier.RECOVERY,
        Instant.now(), Instant.MIN));
    verify(harness).start(any());
    assertThat(restarted.prompts().history(id)).hasSize(2);
    if (answered) {
      assertThat(restarted.metadata(id).ticketSubState())
          .contains(TicketStatus.RUNNING.substate().IMPLEMENTING);
    } else {
      assertThat(restarted.prompts().currentInvalidReply(id).orElseThrow().id())
          .isEqualTo(correction.id());
    }
  }

  @Test
  void guidedCorrectionsStayBoundToTheFailureAcrossReopens() throws IOException {
    final TicketGitRepoStorage store = tickets.forBoard(board);
    final TicketId id = create(store, TicketPriority.HIGH).id();
    when(harness.supportsTextOnly()).thenReturn(true);
    when(harness.start(any())).thenReturn(completed("{bad json"),
        completed("{\"outcome\":\"designed\"}"), completed("{\"outcome\":\"wrong\"}"),
        completed(DESIGN));
    run(next(""));
    assertThat(store.prompts().history(id)).hasSize(2);
    final UUID first = diagnostic(store, id).id();
    assertThat(diagnostic(store, id).observed()).contains("Missing designDocument");
    final long version = store.metadata(id).version();
    for (int i = 0; i < 2; i++) {
      store.retryInvalidReply(id, version, first, "", Optional.of("Use the selected region."));
    }
    assertThat(reopened().currentRetry(id).orElseThrow().guidance())
        .contains("Use the selected region.");
    run(next(""));
    assertThat(diagnostic(store, id).observed()).contains("Unrecognized outcome");
    assertThat(store.prompts().history(id)).hasSize(3);
    assertThatThrownBy(() -> store.retryInvalidReply(id, version, first, "",
        Optional.of("Repeat"))).isInstanceOf(TicketOptimisticLockingException.class);
    store.retryInvalidReply(id, store.metadata(id).version(), diagnostic(store, id).id(), "",
        Optional.of("Use designed."));
    run(next(""));
    final TicketGitRepoStorage saved = reopened();
    assertThat(saved.metadata(id).ticketSubState())
        .contains(TicketStatus.RUNNING.substate().IMPLEMENTING);
    final List<TicketPromptExchange> history = saved.prompts().history(id);
    assertThat(history).hasSize(4);
    assertThat(saved.prompts().find(id, history.get(2).request().id()).orElseThrow().message())
        .contains("{bad json", "Use the selected region.", "Missing designDocument");
    assertThat(saved.prompts().find(id, history.getLast().request().id()).orElseThrow().message())
        .contains("{bad json", "Use designed.", "Unrecognized outcome");
    verify(harness, times(4)).start(any());
  }

  @Test
  void recordsAgentPushWithoutPublicationToolsOrAnotherGitWrite() throws IOException {
    doCallRealMethod().when(contracts).forRequest(any(), any(), any());
    final TicketGitRepoStorage store = tickets.forBoard(board);
    final TicketId id = implementationTicket(store);
    when(harness.start(any())).thenAnswer(call -> {
      final HarnessRequest request = call.getArgument(0);
      assertThat(request.prompt()).contains("Push the merge commit to testing", "testingCommit")
          .doesNotContain("refresh_testing", "publish_testing");
      final UUID exchange = UUID.fromString(request.runDirectory().getFileName().toString());
      assertThat(testing.invoke(board, exchange, Optional.empty(), Optional.empty(),
          List.of(), List.of())).isEmpty();
      return completed(reviewed(published(SUPPORTED, HEAD), SOURCE, BASE));
    });
    run(next(""));
    final TicketMergeDbo receipt = reopened().tested(id, 1).orElseThrow();
    assertThat(receipt.verified()).contains(HEAD);
    assertThat(receipt.source()).isEqualTo(SOURCE);
    assertThat(receipt.inputs().orElseThrow().target()).isEqualTo(BASE);
    assertThat(store.metadata(id).status()).isEqualTo(TicketStatus.TEST);
    verify(git).configureOrigin(any(), eq(board.gitPath()), any(), eq("test"));
    verify(git, never()).publish(any(), any(), anyString());
    verify(merges, never()).publish(any(), any(), any(), any());
    verify(merges, never()).confirm(any(), any(), any(), any());
    verify(hooks).run(any(), eq(TicketHook.BEGIN_MANUAL_TEST), anyLong(), any(), any());
  }

  @Test
  void keepsPendingRemovalAndPublishesUnrelatedSuggestionsWithTheTestedChange()
      throws IOException {
    doCallRealMethod().when(contracts).forRequest(any(), any(), any());
    final TicketGitRepoStorage store = tickets.forBoard(board);
    final TicketId id = implementationTicket(store);
    final MemorySuggestionService reviews = memories.suggestionsForBoard(board);
    final MemoryDbo product = memories.forBoard(board).createProduct("Region selector",
        List.of("Regions"), "Use the local region.");
    final UUID chat = UUID.randomUUID();
    final ObjectNode reply = (ObjectNode) new ObjectMapper().readTree(SUPPORTED);
    reply.put("source", SOURCE).put("target", BASE).put("testingCommit", HEAD);
    reply.withArray("proposedProductKnowledge").addObject()
        .put("operation", "update").put("entryId", product.entryId().toString())
        .put("category", "Regions").put("summary", "Updated selector")
        .put("content", "Hide the local selector.").put("quote", "Retire local selection.")
        .put("source", "Ticket").put("justification", "Tenant settings take precedence.");
    when(harness.start(any())).thenAnswer(call -> {
      reviews.propose(chat, reviews.snapshot().revisions(), List.of(new KnowledgeChange.Remove(
          product.entryId(), "Retire selection", "No local selector", "User request")), List.of());
      return completed(reply.toString());
    });
    run(next(""));
    final TicketGitRepoStorage saved = reopened();
    assertThat(saved.metadata(id).status()).isEqualTo(TicketStatus.TEST);
    final TicketMergeDbo tested = saved.tested(id, 1).orElseThrow();
    assertThat(tested.verified()).contains(HEAD);
    assertThat(tested.knowledgeNotice()).hasValueSatisfying(text ->
        assertThat(text).contains("Region selector", "pending review"));
    final MemorySuggestionService after = new BoardMemoryManager(boards).suggestionsForBoard(board);
    assertThat(after.pendingChat(chat)).singleElement().satisfies(item ->
        assertThat(item.removal()).isTrue());
    assertThat(after.pending(id)).singleElement().satisfies(review ->
        assertThat(review.suggestion().summary()).contains("Tenant region"));
    assertThat(after.snapshot().lessons()).hasSize(1);
    assertThat(after.snapshot().products()).containsEntry(product.entryId(), product);
    verify(harness).start(any());
    verify(git, never()).publish(any(), any(), anyString());
  }

  @ParameterizedTest
  @ValueSource(strings = {"{}", "{\"outcome\":\"failed\",\"reason\":\"Build failed\","
        + "\"progress\":\"Checked dependencies\"}"})
  void implementationRetryDeliversInstructionsOnceWithNormalWorkspaceAccess(String failure)
      throws IOException {
    doCallRealMethod().when(contracts).forRequest(any(), any(), any());
    final TicketGitRepoStorage store = tickets.forBoard(board);
    final TicketId id = implementationTicket(store);
    final String instructions = "Use the tenant region and preserve ${ticket.title}.";
    when(harness.start(any())).thenReturn(completed(failure)).thenAnswer(call -> {
      final HarnessRequest request = call.getArgument(0);
      assertThat(request.access()).isEqualTo(Access.WORKSPACE_WRITE);
      assertThat(request.prompt()).containsOnlyOnce(instructions);
      return completed(reviewed(published(EMPTY, HEAD), SOURCE, BASE));
    });
    run(next(""));
    final UUID exchange = store.blocker(id).orElseThrow().reference();
    store.retryImplementation(id, store.metadata(id).version(), exchange, "", instructions);
    assertThat(reopened().currentRetry(id).orElseThrow().implementationInstructions())
        .contains(instructions);
    run(next(""));
    assertThat(store.metadata(id).status()).isEqualTo(TicketStatus.TEST);
    assertThat(store.currentRetry(id)).isEmpty();
    assertThat(store.prompts().history(id)).extracting(item -> item.request().type())
        .containsExactly(PromptType.IMPLEMENTATION, PromptType.IMPLEMENTATION_RESUME);
    verify(harness, times(2)).start(any());
  }

  @Test
  void mixedKnowledgeReplyPublishesOnlyLessonWritesAndRetainsHistory() throws IOException {
    doCallRealMethod().when(contracts).forRequest(any(), any(), any());
    final TicketGitRepoStorage store = tickets.forBoard(board);
    final TicketId id = implementationTicket(store);
    final MemorySuggestionService reviews = memories.suggestionsForBoard(board);
    final MemoryDbo product = memories.forBoard(board).createProduct("Legacy region",
        List.of("Regions"), "Select the local region.");
    final LessonDbo lesson = memories.lessonsForBoard(board).create("Legacy cache",
        "Force a local cache miss.", List.of("Regions"), Optional.empty());
    final LessonDbo updated = memories.lessonsForBoard(board).create("Regions",
        "Old check", List.of("Regions"), Optional.empty());
    final ObjectNode reply = (ObjectNode) new ObjectMapper().readTree(SUPPORTED);
    reply.put("outcome", "no_changes");
    reply.remove("report");
    reply.withArray("proposedProductKnowledge").addObject().put("operation", "remove")
        .put("entryId", product.entryId().toString()).put("change", "Tenant selects region.")
        .put("reason", "Local selection was retired.").put("evidence", "Updated brief, rule 2");
    reply.withArray("lessons").addObject().put("operation", "remove")
        .put("entryId", lesson.entryId().toString()).put("change", "The cache was removed.")
        .put("reason", "Misses cannot occur.").put("evidence", "No client cache in region API.");
    reply.withArray("lessons").addObject().put("operation", "update")
        .put("entryId", updated.entryId().toString()).put("category", "Regions")
        .put("summary", "Verify lookup").put("content", "Check the tenant response.")
        .put("evidence", "Tenant API now returns the region.")
        .put("repositoryRelevance", "The registry is shared.");
    when(harness.start(any())).thenReturn(completed(reply.toString()));
    run(next(""));
    assertThat(store.metadata(id).status()).isEqualTo(TicketStatus.TEST);
    final MemorySuggestionService reopened = new BoardMemoryManager(boards)
        .suggestionsForBoard(board);
    assertThat(reopened.snapshot().products()).containsOnlyKeys(product.entryId());
    assertThat(reopened.snapshot().lessons()).hasSize(3).containsEntry(lesson.entryId(), lesson);
    assertThat(reopened.snapshot().lessons().get(updated.entryId()).content())
        .isEqualTo("Check the tenant response.");
    assertThat(reopened.pending(id)).hasSize(3);
    final List<MemoryReview> removals = reopened.pending(id).stream()
        .filter(review -> review.suggestion().removal()).toList();
    assertThat(removals).hasSize(2);
    final UUID exchange = removals.getFirst().suggestion().origin().orElseThrow().exchange();
    final String revision = store.prompts().find(id, exchange).orElseThrow()
        .contextRevision().orElseThrow();
    reopened.decide(new EntryDecision(removals.getLast().suggestion().id(),
        EntryDecision.Action.REMOVE, lesson.revision().toString(), Optional.of(id),
        Optional.empty()), store);
    assertThat(reopened.snapshot().lessons()).doesNotContainKey(lesson.entryId());
    assertThat(reopened.snapshot().products()).containsOnlyKeys(product.entryId());
    reopened.reject(removals.getFirst().suggestion().id(), Optional.of(id));
    assertThat(reopened.pending(id)).hasSize(1);
    assertThat(reopened.history()).hasSize(2);
    assertThat(memories.revision(board, revision).snapshot().lessons())
        .containsEntry(lesson.entryId(), lesson);
    assertThat(store.promptResponses().find(id, exchange).orElseThrow().message())
        .contains("Misses cannot occur.");
  }

  @Test
  void knowledgeOnlyWorkReachesReviewWithoutADeploymentOrWithdrawal() throws IOException {
    doCallRealMethod().when(contracts).forRequest(any(), any(), any());
    final TicketGitRepoStorage store = tickets.forBoard(board);
    final TicketId id = implementationTicket(store);
    final ObjectNode reply = (ObjectNode) new ObjectMapper().readTree(SUPPORTED);
    reply.put("outcome", "no_changes");
    reply.remove("report");
    when(harness.start(any())).thenReturn(completed(reply.toString()));
    run(next(""));
    assertThat(store.metadata(id).status()).isEqualTo(TicketStatus.TEST);
    assertThat(reopened().reviewOnly(id, 1)).isTrue();
    assertThat(store.tested(id, 1)).isEmpty();
    assertThat(memories.suggestionsForBoard(board).pending(id)).hasSize(1);
    verify(git, never()).publish(any(), any(), anyString());
    verify(merges, never()).publish(any(), any(), any(), any());
    verify(hooks, never()).run(any(), eq(TicketHook.BEGIN_MANUAL_TEST), anyLong(), any(), any());
    TestResolution.ACCEPT.queue(store, id, store.metadata(id).version(), 1);
    assertThat(store.metadata(id).status()).isEqualTo(TicketStatus.DONE);
  }

  @Test
  void sequentialProgressAndCombinedPublicationUseOnlyReplies() throws IOException {
    final TicketGitRepoStorage store = tickets.forBoard(board);
    final TicketId id = sequential(store, 2);
    doCallRealMethod().when(contracts).sequential();
    doCallRealMethod().when(contracts).forRequest(any(), any(), any());
    final AtomicInteger commits = checkpointHistory(1);
    final AtomicInteger turns = new AtomicInteger();
    when(harness.start(any())).thenAnswer(call -> {
      final HarnessRequest request = call.getArgument(0);
      final int item = turns.incrementAndGet();
      assertThat(request.prompt()).doesNotContain("refresh_testing", "publish_testing");
      if (item == 3) {
        assertThat(request.prompt()).contains("Push the merge commit to testing");
        return completed(reviewed(published(SUPPORTED, HEAD), SOURCE, BASE));
      }
      assertThat(request.prompt()).contains("sequential-v3", "Current item " + item);
      return completed("""
          {"outcome":"continue","sequence":%d,"item":%d,"action":"%s","evidence":"Checked"}
          """.formatted(item - 1, item, item == 1 ? "complete" : "no_change"));
    });
    run(next(""));
    run(next(""));
    assertThat(commits.get()).isOne();
    assertThat(store.subtasks().progress(id).finished()).isTrue();
    run(next(""));
    assertThat(store.tested(id, 1).orElseThrow().verified()).contains(HEAD);
    verify(merges, never()).publish(any(), any(), any(), any());
  }

  private void legacyPublishingContracts() throws IOException {
    doReturn(SavedImplementation.prior("implementation-v12")).when(contracts)
        .forRequest(eq(ReplyKind.IMPLEMENTATION), any(), any());
    doReturn(SavedImplementation.prior("sequential-v2")).when(contracts).sequential();
    doAnswer(call -> SavedImplementation.review(call.getArgument(1))).when(contracts)
        .forGoals(eq(ReplyKind.IMPLEMENTATION), any());
    when(merges.includes(any(), eq(SOURCE), eq(BASE))).thenReturn(true);
    when(merges.integrated(any(), any())).thenReturn(HEAD);
    doAnswer(call -> new Checkout(Files.createDirectories(call.getArgument(1)),
        call.getArgument(2), SOURCE, BASE)).when(git)
        .open(any(), any(), any(), any(), anyBoolean(), any());
  }

  private String refresh(UUID exchange) {
    return testing.invoke(board, exchange, Optional.empty(), Optional.empty(), List.of(), List.of())
        .orElseThrow();
  }

  private String publish(UUID exchange, String source, String target, List<String> files) {
    return testing.invoke(board, exchange, Optional.of(source), Optional.of(target), files,
        List.of()).orElseThrow();
  }

  private HarnessRun publishGoals(HarnessRequest request, String result) {
    final UUID exchange = UUID.fromString(request.runDirectory().getFileName().toString());
    assertThat(request.prompt()).contains("implementation-v14", "goalResults")
        .doesNotContain("publish_testing");
    assertThat(refresh(exchange)).isEqualTo("READY source=" + SOURCE + " target=" + BASE);
    assertThat(publish(exchange, SOURCE, BASE, List.of())).startsWith("REVIEW_REQUIRED");
    final List<?> goals = List.of(AgentJson.decode(result, JsonNode.class));
    assertThat(testing.invoke(board, exchange, Optional.of(SOURCE), Optional.of(BASE),
        List.of(), goals)).hasValueSatisfying(reply -> assertThat(reply)
            .startsWith("REVIEW_REQUIRED"));
    return completed(reviewed(withGoals(result), SOURCE, BASE));
  }

  private static String reviewed(String reply, String source, String target) {
    return reply.replace("\"outcome\"", "\"source\":\"" + source + "\",\"target\":\""
        + target + "\",\"outcome\"");
  }

  private HarnessRun failedReview(HarnessRequest request, UUID goal, String source) {
    final UUID exchange = UUID.fromString(request.runDirectory().getFileName().toString());
    when(merges.includes(any(), eq(source), eq(BASE))).thenReturn(true);
    if (request.prompt().contains("implementation-v14")) {
      assertThat(refresh(exchange)).isEqualTo("READY source=" + source + " target=" + BASE);
    } else {
      assertThat(testing.legacyRun(board)).isFalse();
    }
    return completed(reviewed(failedGoal(goal), source, BASE));
  }

  private static String published(String reply, String head) {
    return reply.replace("{\"outcome\"", "{\"testingCommit\":\"" + head + "\",\"outcome\"");
  }

  @ParameterizedTest
  @EnumSource(value = PromptType.class, names = {"IMPLEMENTATION", "IMPLEMENTATION_RESUME"})
  void checksThePreparedCheckoutAfterSetupOnlyForNewLaunches(PromptType type) throws IOException {
    final TicketGitRepoStorage store = tickets.forBoard(board);
    final TicketId id = implementationTicket(store);
    when(harness.start(any())).thenReturn(completed(QUESTION));
    final InOrder launch = inOrder(git, hooks, harness);
    if (type == PromptType.IMPLEMENTATION_RESUME) {
      run(next(""));
      launch.verify(harness).start(any());
      final TicketInputDbo input = store.input().current(id).orElseThrow();
      store.input().answer(id, input.ticketVersion(), input.id(), "North");
      when(git.pending(any())).thenReturn(Optional.of(HEAD));
    }
    final Optional<String> pending = type == PromptType.IMPLEMENTATION_RESUME
        ? Optional.of(HEAD) : Optional.empty();
    final GitFailure problem = pending.isPresent() ? GitFailure.REWORK_PENDING
        : GitFailure.IMPLEMENTATION_HEAD_CHANGED;
    doThrow(problem.mismatch(pending.orElse(BASE), SOURCE)).doNothing().when(git)
        .verifyImplementation(any(), any());
    run(next(""));
    launch.verify(hooks).run(any(), eq(TicketHook.BEGIN_IMPLEMENTATION), anyLong(), any(), any());
    launch.verify(git).verifyImplementation(eq(boards.sourceCheckoutDirectory(board)),
        argThat(checkout -> checkout.head().equals(BASE) && checkout.base().equals(BASE)
            && checkout.branch().equals(TicketBranchName.forTicket(store.metadata(id)))
            && checkout.reworkTarget().equals(pending)));
    launch.verify(harness, never()).start(any());
    final TicketDiagnosticDbo failure = diagnostic(store, id);
    assertThat(failure.origin()).isEqualTo(TicketDiagnosticDbo.Origin.CHECKOUT);
    assertThat(failure.code()).isEqualTo(problem.name());
    assertThat(failure.sourceRevision()).contains(BASE);
    assertThat(failure.expectedRevision()).contains(pending.orElse(BASE));
    assertThat(failure.observedRevision()).contains(SOURCE);
    assertThat(store.prompts().find(id, failure.id()).orElseThrow().type()).isEqualTo(type);
    assertThat(store.preparations().find(id, failure.id()).orElseThrow().timing().milliseconds())
        .containsKeys(Preparation.Phase.CHECKOUT, Preparation.Phase.PROMPT)
        .doesNotContainKey(Preparation.Phase.INVOCATION);
    store.retryExecution(id, store.metadata(id).version(), failure.id());
    run(next(""));
    launch.verify(hooks).run(any(), eq(TicketHook.BEGIN_IMPLEMENTATION), anyLong(), any(), any());
    launch.verify(git).verifyImplementation(any(), any());
    launch.verify(harness).start(any());
    assertThat(store.input().current(id)).isPresent();
  }

  @Test
  @Tag("native-filesystem")
  @Tag("codex-trust")
  void inheritsProjectTrustOnOpenAndStopsOnRevocation() throws IOException {
    final TicketGitRepoStorage store = tickets.forBoard(board);
    final TicketId id = implementationTicket(store);
    final Path config = home.resolve("config.toml");
    assertThat(trust.change(board, true)).isTrue();
    when(harness.start(any())).thenAnswer(call -> completed(QUESTION));
    run(next(""));
    assertThat(Files.readString(config)).contains(id.value(), "workspace");
    final TicketInputDbo input = store.input().current(id).orElseThrow();
    assertThat(trust.change(board, false)).isTrue();
    store.input().answer(id, input.ticketVersion(), input.id(), "North");
    run(next(""));
    verify(harness, times(2)).start(any());
    assertThat(Files.readString(config)).doesNotContain("trust_level");
  }

  @Test
  void prematureRefreshAllowsImplementationInTheSameTurn() throws IOException {
    legacyPublishingContracts();
    final TicketGitRepoStorage store = tickets.forBoard(board);
    final TicketId id = implementationTicket(store);
    final AtomicReference<String> revision = new AtomicReference<>(BASE);
    doAnswer(call -> new Checkout(Files.createDirectories(call.getArgument(1)),
        call.getArgument(2), revision.get(), BASE)).when(git)
        .open(any(), any(), any(), any(), anyBoolean(), any());
    when(git.publish(any(), any(), anyString())).thenAnswer(call -> {
      final Checkout checkout = call.getArgument(1);
      if (!Files.exists(checkout.directory().resolve("button.css"))) {
        throw GitFailure.NO_TICKET_COMMIT.failure();
      }
      revision.set(SOURCE);
      return SOURCE;
    });
    when(harness.start(any())).thenAnswer(call -> {
      final HarnessRequest request = call.getArgument(0);
      final UUID exchange = UUID.fromString(request.runDirectory().getFileName().toString());
      assertThat(refresh(exchange)).startsWith("NO_CHANGES").contains("review your edits");
      assertThat(store.merges().find(id, TicketMergeDbo.key(id))).isEmpty();
      verify(merges, never()).publish(any(), any(), any(), any());
      Files.writeString(request.workspace().resolve("button.css"), "button { color: blue; }");
      assertThat(refresh(exchange)).isEqualTo("READY source=" + SOURCE + " target=" + BASE);
      assertThat(publish(exchange, SOURCE, BASE, List.of())).isEqualTo("PUBLISHED " + HEAD);
      return completed(published(SUPPORTED, HEAD));
    });
    run(next(""));
    assertThat(store.metadata(id).status()).isEqualTo(TicketStatus.TEST);
    verify(harness).start(any());
    verify(merges).publish(any(), any(), any(), eq(HEAD));
  }

  @Test
  void suiteOnlyTimingsDoNotGateVerificationOrPublication() throws IOException {
    legacyPublishingContracts();
    final TicketGitRepoStorage store = tickets.forBoard(board);
    final TicketId id = implementationTicket(store);
    when(harness.start(any())).thenAnswer(call -> {
      final HarnessRequest request = call.getArgument(0);
      assertThat(request.prompt()).contains("report_test_timings").doesNotContain("goalResults");
      final UUID exchange = UUID.fromString(request.runDirectory().getFileName().toString());
      final TestTimingSession times = new TestTimingSession(exchange, request.workspace());
      assertThat(refresh(exchange)).startsWith("READY");
      assertThat(times.report(home, 1, "surefire", null)).isEqualTo("UNKNOWN_RUN");
      times.report(home, 1, "begin", null);
      final Path reports = Files.createDirectories(
          request.workspace().resolve("target/surefire-reports"));
      Files.writeString(reports.resolve("TEST-suite.xml"), """
          <testsuite name="Demo" time="20"><testcase name="caseOne"/></testsuite>
          """);
      assertThat(times.report(home, 1, "surefire", null)).isEqualTo("MEASURED 0 PARTIAL");
      final TestRanking ranking = new TestRanking();
      ranking.read(home, exchange);
      assertThat(ranking.rows()).isEmpty();
      assertThat(publish(exchange, SOURCE, BASE, List.of())).isEqualTo("PUBLISHED " + HEAD);
      return completed(published(SUPPORTED, HEAD));
    });
    run(next(""));
    assertThat(store.metadata(id).status()).isEqualTo(TicketStatus.TEST);
    assertThat(reopened().tested(id, 1).orElseThrow().verified()).contains(HEAD);
    verify(merges).publish(any(), any(), any(), eq(HEAD));
  }

  @Test
  void refreshStillBlocksProtectedDataChanges() throws IOException {
    legacyPublishingContracts();
    final TicketGitRepoStorage store = tickets.forBoard(board);
    final TicketId id = implementationTicket(store);
    when(git.publish(any(), any(), anyString()))
        .thenThrow(GitFailure.PROTECTED_DATA_CHANGED.failure());
    when(harness.start(any())).thenAnswer(call -> {
      final HarnessRequest request = call.getArgument(0);
      final UUID exchange = UUID.fromString(request.runDirectory().getFileName().toString());
      assertThat(refresh(exchange)).startsWith("BLOCKED").contains("board data");
      return completed(QUESTION);
    });
    run(next(""));
    assertThat(store.merges().find(id, TicketMergeDbo.key(id))).isEmpty();
    verify(merges, never()).publish(any(), any(), any(), any());
  }

  @Test
  void ignoresKnowledgeFromAnImplementationWhenDisabled() throws IOException {
    legacyPublishingContracts();
    settings.knowledgeEnabled(board, false);
    final TicketGitRepoStorage store = tickets.forBoard(board);
    final TicketId id = implementationTicket(store);
    when(harness.start(any())).thenAnswer(call -> {
      final HarnessRequest request = call.getArgument(0);
      assertThat(request.prompt()).doesNotContain("get_product_knowledge", "get_lesson");
      final UUID exchange = UUID.fromString(request.runDirectory().getFileName().toString());
      assertThat(refresh(exchange)).startsWith("READY");
      assertThat(publish(exchange, SOURCE, BASE, List.of())).isEqualTo("PUBLISHED " + HEAD);
      return completed(published(SUPPORTED, HEAD));
    });
    run(next(""));
    assertThat(reopened().tested(id, 1).orElseThrow().knowledgeExchange()).isEmpty();
    assertThat(memories.current(board).snapshot().lessons()).isEmpty();
    assertThat(store.metadata(id).status()).isEqualTo(TicketStatus.TEST);
  }

  @Test
  void implementationPublishesInTheOriginalTurn() throws IOException {
    legacyPublishingContracts();
    final TicketGitRepoStorage store = tickets.forBoard(board);
    final TicketId id = implementationTicket(store);
    when(harness.start(any())).thenAnswer(call -> {
      final HarnessRequest request = call.getArgument(0);
      assertThat(request.prompt()).contains("testingCommit")
          .doesNotContain("No integration", "No merge, push");
      final UUID exchange = UUID.fromString(request.runDirectory().getFileName().toString());
      assertThat(refresh(exchange)).startsWith("READY");
      assertThat(publish(exchange, SOURCE, DEPLOYMENT, List.of())).startsWith("BLOCKED");
      assertThat(publish(exchange, SOURCE, BASE, List.of())).isEqualTo("PUBLISHED " + HEAD);
      return completed(published(SUPPORTED, HEAD));
    });
    run(next(""));
    final TicketMergeDbo tested = reopened().tested(id, 1).orElseThrow();
    assertThat(tested.verified()).contains(HEAD);
    assertThat(tested.reportExchange()).isPresent();
    assertThat(tested.knowledgeExchange()).isPresent();
    assertThat(store.metadata(id).status()).isEqualTo(TicketStatus.TEST);
    assertThat(store.history().transitions(id)).hasSize(3);
    assertThat(store.prompts().history(id)).hasSize(1);
    assertThat(testing.invoke(board, tested.implementation().orElseThrow().exchange(),
        Optional.empty(), Optional.empty(), List.of(), List.of())).isEmpty();
    verify(harness).start(any());
    verify(merges).publish(any(), any(), any(), eq(HEAD));
    verify(merges).confirm(any(), any(), any(), eq(HEAD));
    verify(hooks).run(any(), eq(TicketHook.BEGIN_MANUAL_TEST), anyLong(), any(), any());
  }

  @Test
  void combinesAConflictAndFixtureCorrectionInTheOriginalCheckout() throws IOException {
    legacyPublishingContracts();
    final TicketGitRepoStorage store = tickets.forBoard(board);
    final TicketId id = implementationTicket(store);
    final String advanced = "d".repeat(40);
    final String resolved = "e".repeat(40);
    final AtomicReference<String> revision = new AtomicReference<>(SOURCE);
    when(merges.fetch(any(), any(), eq("test"))).thenReturn(advanced);
    when(merges.includes(any(), eq(resolved), eq(advanced))).thenReturn(true);
    doAnswer(call -> new Checkout(Files.createDirectories(call.getArgument(1)),
        call.getArgument(2), revision.get(), BASE)).when(git)
        .open(any(), any(), any(), any(), anyBoolean(), any());
    when(git.rework(any(), any(), any(), eq(advanced))).thenAnswer(call -> {
      final Checkout ticket = call.getArgument(1);
      Files.writeString(ticket.directory().resolve("feature"), "conflict");
      Files.writeString(ticket.directory().resolve("other"), "keep");
      return new Checkout(ticket.directory(), ticket.branch(), SOURCE, BASE, Optional.of(advanced));
    });
    when(git.pending(any())).thenReturn(Optional.empty(), Optional.of(advanced));
    when(git.publish(any(), any(), anyString())).thenAnswer(call -> {
      final Checkout ticket = call.getArgument(1);
      if (ticket.reworkTarget().isPresent()) {
        assertThat(ticket.directory().resolve("other")).hasContent("keep");
        assertThat(ticket.directory().resolve("feature")).hasContent("combined");
        assertThat(ticket.directory().resolve("fixture")).hasContent("combined");
        revision.set(resolved);
      }
      return revision.get();
    });
    when(harness.start(any())).thenAnswer(call -> {
      final HarnessRequest request = call.getArgument(0);
      final UUID exchange = UUID.fromString(request.runDirectory().getFileName().toString());
      assertThat(refresh(exchange)).startsWith("INTEGRATING");
      assertThat(request.workspace().resolve("feature")).hasContent("conflict");
      Files.writeString(request.workspace().resolve("feature"), "combined");
      Files.writeString(request.workspace().resolve("fixture"), "combined");
      assertThat(refresh(exchange)).isEqualTo("READY source=" + resolved + " target=" + advanced);
      assertThat(publish(exchange, resolved, advanced, List.of())).isEqualTo("PUBLISHED " + HEAD);
      return completed(published(EMPTY, HEAD));
    });
    run(next(""));
    assertThat(store.tested(id, 1).orElseThrow().source()).isEqualTo(resolved);
    verify(harness).start(any());
  }

  @Test
  void retriesAnUnavailableTestingToolAndReconcilesALostPublication() throws IOException {
    legacyPublishingContracts();
    final TicketGitRepoStorage store = tickets.forBoard(board);
    final TicketId id = implementationTicket(store);
    when(merges.fetch(any(), any(), eq("test"))).thenReturn(BASE, HEAD);
    when(harness.testingUnavailable(any())).thenReturn(true);
    when(harness.start(any())).thenAnswer(call -> {
      final HarnessRequest request = call.getArgument(0);
      final UUID exchange = UUID.fromString(request.runDirectory().getFileName().toString());
      assertThat(refresh(exchange)).startsWith("READY");
      assertThat(publish(exchange, SOURCE, BASE, List.of())).isEqualTo("PUBLISHED " + HEAD);
      return completed("""
          {"outcome":"failed","reason":"Lost reply","progress":"Audio checks passed."}
          """);
    }).thenAnswer(call -> {
      final HarnessRequest request = call.getArgument(0);
      final UUID exchange = UUID.fromString(request.runDirectory().getFileName().toString());
      assertThat(request.prompt()).contains("Check the remote history", HEAD,
          "Audio checks passed.");
      assertThat(refresh(exchange)).isEqualTo("PUBLISHED " + HEAD);
      return completed(published(EMPTY, HEAD));
    });
    run(next(""));
    final TicketGitRepoStorage queued = reopened();
    assertThat(queued.metadata(id).ready()).isTrue();
    assertThat(queued.blocker(id)).isEmpty();
    assertThat(queued.timeLog().history(id)).noneMatch(time ->
        time.phase() == TicketTimeDbo.Phase.PAUSED);
    final UUID first = queued.currentRetry(id).orElseThrow().id();
    assertThat(queued.executionExplanation(id, first).orElseThrow())
        .contains("Lost reply", "Audio checks passed.", "automatic retry queued");
    run(next(""));
    final TicketGitRepoStorage finished = reopened();
    assertThat(finished.tested(id, 1).orElseThrow().verified()).contains(HEAD);
    assertThat(finished.prompts().history(id)).hasSize(2);
    final TicketPromptExchange.Request second = finished.prompts().history(id).getLast().request();
    assertThat(second.type()).isEqualTo(PromptType.IMPLEMENTATION_RESUME);
    assertThat(second.id()).isNotEqualTo(first);
    verify(harness, times(2)).start(any());
    verify(merges).publish(any(), any(), any(), eq(HEAD));
  }

  @Test
  void retriesAnOutageOncePerImplementationStepBeforeRequestingInput()
      throws IOException {
    legacyPublishingContracts();
    final TicketGitRepoStorage store = tickets.forBoard(board);
    final TicketId id = implementationTicket(store);
    when(harness.testingUnavailable(any())).thenReturn(true);
    when(harness.start(any())).thenReturn(completed("""
        {"outcome":"failed","reason":"Testing service down","progress":"Saved changes."}
        """));
    run(next(""));
    final TicketGitRepoStorage queued = reopened();
    assertThat(queued.currentRetry(id).orElseThrow().automaticTestingRetry()).contains(1);
    assertThat(queued.currentRetry(id).orElseThrow().automaticMergeRetry()).isEmpty();
    assertThat(queued.blocker(id)).isEmpty();
    final TicketWorkCandidate retry = next("");
    run(new TicketWorkCandidate(board, queued, queued.metadata(id), retry.tier(),
        retry.cutoff(), retry.heartbeat()));
    final TicketGitRepoStorage stopped = reopened();
    assertThat(stopped.currentRetry(id)).isEmpty();
    assertThat(stopped.metadata(id).ready()).isFalse();
    final TicketBlocker blocker = stopped.blocker(id).orElseThrow();
    assertThat(blocker.kind()).isEqualTo(Kind.EXECUTION_ERROR);
    assertThat(stopped.executionExplanation(id, blocker.reference()).orElseThrow())
        .contains("automatic testing tool retry was already used");
    assertThat(stopped.prompts().history(id)).hasSize(2);
    assertThat(stopped.prompts().history(id).getLast().request().type())
        .isEqualTo(PromptType.IMPLEMENTATION_RESUME);
    verify(harness, times(2)).start(any());
  }

  @Test
  void failureTextAloneCannotQueueAnAutomaticRetry() throws IOException {
    legacyPublishingContracts();
    final TicketGitRepoStorage store = tickets.forBoard(board);
    final TicketId id = implementationTicket(store);
    when(harness.start(any())).thenReturn(completed("""
        {"outcome":"failed","reason":"refresh_testing returned UNAVAILABLE","progress":""}
        """));
    run(next(""));
    assertThat(store.currentRetry(id)).isEmpty();
    assertThat(store.blocker(id).orElseThrow().kind()).isEqualTo(Kind.EXECUTION_ERROR);
    assertThat(queue.scan(settings.loadScheduling(), Instant.now(), key -> false)).isEmpty();
  }

  @Test
  void confirmsAnInterruptedSourceCheckpointWithoutReexecutingWork() throws IOException {
    final TicketGitRepoStorage store = tickets.forBoard(board);
    final TicketId id = implementationTicket(store);
    final TicketDbo running = store.tickets().saveTicket(store.tickets().find(id).orElseThrow()
        .toBuilder().status(TicketStatus.RUNNING).ready(false)
        .ticketSubState(Optional.of(TicketStatus.RUNNING.substate().IMPLEMENTING)).build());
    final TicketPromptRequestDbo request = store.prompts().create(id, PromptType.IMPLEMENTATION,
        ENGINE, implementationV9.text(), Optional.empty());
    store.promptResponses().record(new TicketPromptResponseDbo(id, request.id(), true, EMPTY,
        request.timestamp(), Optional.empty(), Optional.empty(), Optional.empty()));
    final MergeRefs refs = new MergeRefs(TicketBranchName.forTicket(running.metadata()),
        SOURCE, "test", BASE, Optional.empty());
    final TicketMergeDbo checkpoint = new TicketMergeDbo(id, TicketMergeDbo.key(id), SOURCE,
        Optional.of(refs), Optional.of(HEAD)).toBuilder()
        .implementation(Optional.of(new ImplementationRevision(request.id(), SOURCE))).build();
    store.beginIntegration(running.toBuilder().ready(true).build(), checkpoint);
    when(merges.fetch(any(), any(), eq("test"))).thenReturn(HEAD);
    run(next(""));
    verify(harness, never()).start(any());
    verify(git, never()).publish(any(), any(), any());
    verify(merges, never()).publish(any(), any(), any(), any());
    verify(merges).confirm(any(), any(), any(), eq(HEAD));
    assertThat(reopened().tested(id, 1).orElseThrow().verified()).contains(HEAD);
  }

  @Test
  void resumesTheReceiptAfterPublicationWithoutAnotherCommit() throws IOException {
    legacyPublishingContracts();
    final TicketGitRepoStorage store = tickets.forBoard(board);
    final TicketId id = implementationTicket(store);
    when(merges.fetch(any(), any(), eq("test"))).thenReturn(BASE, HEAD);
    when(harness.start(any())).thenAnswer(call -> {
      final HarnessRequest request = call.getArgument(0);
      final UUID exchange = UUID.fromString(request.runDirectory().getFileName().toString());
      assertThat(refresh(exchange)).startsWith("READY");
      assertThat(publish(exchange, SOURCE, BASE, List.of())).isEqualTo("PUBLISHED " + HEAD);
      return completed(QUESTION);
    }).thenAnswer(call -> {
      final HarnessRequest request = call.getArgument(0);
      final UUID exchange = UUID.fromString(request.runDirectory().getFileName().toString());
      assertThat(request.prompt()).contains("Check the remote history", HEAD);
      assertThat(refresh(exchange)).isEqualTo("PUBLISHED " + HEAD);
      return completed(published(EMPTY, HEAD));
    });
    run(next(""));
    final TicketGitRepoStorage opened = reopened();
    final TicketInputDbo round = opened.input().current(id).orElseThrow();
    opened.input().answer(id, round.ticketVersion(), round.id(), "North");
    run(next(""));
    assertThat(reopened().tested(id, 1).orElseThrow().verified()).contains(HEAD);
    verify(git).publish(any(), any(), any());
    verify(merges).integrated(any(), any());
    verify(merges).publish(any(), any(), any(), eq(HEAD));
    verify(hooks).run(any(), eq(TicketHook.BEGIN_MANUAL_TEST), anyLong(), any(), any());
  }

  @Test
  @Timeout(60)
  void eightImplementationsVerifyTogetherAndRetryEveryCompetingUpdate() throws Exception {
    legacyPublishingContracts();
    final TicketGitRepoStorage store = tickets.forBoard(board);
    for (int i = 0; i < 8; i++) {
      implementationTicket(store);
    }
    final AtomicReference<String> tip = new AtomicReference<>(BASE);
    final AtomicInteger sequence = new AtomicInteger();
    final Map<String, MergeRefs> published = new ConcurrentHashMap<>();
    final ThreadLocal<String> integrated = new ThreadLocal<>();
    final CountDownLatch verifying = new CountDownLatch(8);
    when(merges.fetch(any(), any(), eq("test"))).thenAnswer(call -> tip.get());
    when(merges.includes(any(), any(), any())).thenAnswer(call ->
        SOURCE.equals(call.getArgument(1)) && (BASE.equals(call.getArgument(2))
            || call.getArgument(2, String.class).equals(integrated.get())));
    when(merges.integrated(any(), any())).thenAnswer(call ->
        "%040x".formatted(sequence.incrementAndGet()));
    when(git.rework(any(), any(), any(), any())).thenAnswer(call -> {
      final Checkout ticket = call.getArgument(1);
      final String target = call.getArgument(3);
      integrated.set(target);
      return new Checkout(ticket.directory(), ticket.branch(), SOURCE, BASE, Optional.of(target));
    });
    doAnswer(call -> {
      final MergeRefs refs = call.getArgument(2);
      final String head = call.getArgument(3);
      if (!refs.target().equals(tip.get())) {
        throw GitFailure.TARGET_CHANGED.mismatch(refs.target(), tip.get());
      }
      published.put(head, refs);
      tip.set(head);
      return null;
    }).when(merges).publish(any(), any(), any(), any());
    when(harness.start(any())).thenAnswer(call -> {
      final HarnessRequest request = call.getArgument(0);
      final UUID exchange = UUID.fromString(request.runDirectory().getFileName().toString());
      assertThat(refresh(exchange)).isEqualTo("READY source=" + SOURCE + " target=" + BASE);
      verifying.countDown();
      assertThat(verifying.await(20, TimeUnit.SECONDS)).isTrue();
      String target = BASE;
      for (int i = 0; i < 8; i++) {
        final String result = publish(exchange, SOURCE, target, List.of());
        if (result.startsWith("PUBLISHED ")) {
          return completed(published(EMPTY, result.substring("PUBLISHED ".length())));
        }
        assertThat(result).startsWith("ADVANCED");
        String ready = refresh(exchange);
        while (ready.startsWith("INTEGRATING")) {
          ready = refresh(exchange);
        }
        assertThat(ready).startsWith("READY ");
        target = ready.substring(ready.indexOf("target=") + 7);
      }
      throw new AssertionError("No publication after all other tickets completed");
    });
    try (final ExecutorService pool = Executors.newVirtualThreadPerTaskExecutor()) {
      final List<Future<?>> workers = new ArrayList<>();
      for (final TicketWorkCandidate candidate :
          queue.scan(settings.loadScheduling(), Instant.now(), key -> false)) {
        workers.add(pool.submit(() -> {
          run(candidate);
          return null;
        }));
      }
      for (final Future<?> worker : workers) {
        worker.get();
      }
    }
    assertThat(published).hasSize(8);
    assertThat(published.values()).extracting(MergeRefs::sourceBranch).doesNotHaveDuplicates();
    assertThat(sequence.get()).isGreaterThan(8);
    String revision = tip.get();
    for (int i = 0; i < 8; i++) {
      revision = published.get(revision).target();
    }
    assertThat(revision).isEqualTo(BASE);
    assertThat(reopened().tickets().listActive()).hasSize(8).allSatisfy(ticket -> {
      assertThat(ticket.status()).isEqualTo(TicketStatus.TEST);
      assertThat(ticket.responseVersion()).isOne();
    });
    verify(harness, times(8)).start(any());
  }

  @ParameterizedTest
  @ValueSource(booleans = {false, true})
  void readOnlyFeatureReportsReachHumanReview(boolean passed) throws IOException {
    final TicketGitRepoStorage store = tickets.forBoard(board);
    final TicketId id = store.tickets().createTicket(new TicketDraft("Check settings", "",
        TicketPriority.HIGH, true, ENGINE, ENGINE).toBuilder().type(TicketType.TEST_FEATURE)
        .aiTests(true).skipDesign(passed).build()).id();
    final String report = """
        {"outcome":"tested","checks":[{"request":"Open settings","verdict":"%s",
        "observed":"%s"}]}
        """.formatted(passed ? "PASSED" : "FAILED", passed ? "Settings opened" : "HTTP 404");
    final List<HarnessRequest> sent = new ArrayList<>();
    when(harness.start(any())).thenAnswer(call -> {
      final HarnessRequest request = call.getArgument(0);
      assertThat(request.access()).isEqualTo(Access.READ_ONLY);
      assertThat(request.workspace().getFileName().toString()).isEqualTo("feature");
      if (!passed && request.prompt().contains("## Final reply (design-v1)")) {
        return completed(DESIGN);
      }
      assertThat(request.prompt()).contains("test-feature-v1", "testingBranch: `test`", BASE)
          .doesNotContain("publish_testing", "refresh_testing");
      sent.add(request);
      return completed(sent.size() == 1 ? QUESTION : report);
    });
    if (!passed) {
      run(next(""));
    }
    run(next(""));
    final TicketInputDbo input = store.input().current(id).orElseThrow();
    store.input().answer(id, input.ticketVersion(), input.id(), "Use the settings page");
    run(next(""));
    assertThat(sent).hasSize(2);
    assertThat(sent.getLast().prompt()).contains("Use the settings page", "Found the settings.");
    assertThat(store.metadata(id).status()).isEqualTo(TicketStatus.TEST);
    assertThat(store.metadata(id).aiTests()).isFalse();
    assertThat(store.metadata(id).responseVersion()).isOne();
    assertThat(store.tested(id, 1)).isEmpty();
    assertThat(store.merges().list(id)).isEmpty();
    verify(snapshots, times(passed ? 2 : 3)).export(eq(boards.sourceCheckoutDirectory(board)),
        eq(BASE), eq(sent.getFirst().workspace()));
    verifyNoInteractions(git, merges);
    TestResolution.ACCEPT.queue(store, id, store.metadata(id).version(), 1);
    assertThat(store.metadata(id).status()).isEqualTo(TicketStatus.DONE);
  }

  @Test
  void cancelsParkedFeatureWithoutRepositoryCleanup() throws IOException {
    final TicketGitRepoStorage store = tickets.forBoard(board);
    final TicketId id = store.tickets().createTicket(new TicketDraft("Check settings", "",
        TicketPriority.HIGH, true, ENGINE, ENGINE).toBuilder().type(TicketType.TEST_FEATURE)
        .skipDesign(true).build()).id();
    when(harness.start(any())).thenReturn(completed(QUESTION));
    run(next(""));
    store.cancellations().request(id, store.metadata(id).version(),
        store.blocker(id).orElseThrow().reference(), "Reviewer", "");
    assertThat(store.metadata(id).status()).isEqualTo(TicketStatus.DONE);
    assertThat(store.cancellations().current(id).orElseThrow().exchange()).isEmpty();
    assertThat(store.prompts().history(id)).hasSize(1);
    verifyNoInteractions(git, merges);
  }

  private static final String YOLO_PLAN = """
      {"outcome":"planned","operations":"Check npm, read the table and launch the viewer",
       "resources":"Documents and fixture website","effects":"Save a spreadsheet",
       "verification":"Read back rows and check launch argument"}
      """;
  private static final String YOLO_DONE = """
      {"outcome":"completed","summary":"Saved and opened the spreadsheet.",
       "verification":"Checked both rows and the viewer argument."}
      """;

  private static final String DISCOVER_HEALTH = """
      {"components":["server (Java)","web (TypeScript)"],"coverage":{},"findings":[]}
      """;
  private static final String CLEAR_HEALTH = """
      {"components":[],"coverage":{"SQL":"INAPPLICABLE","PRODUCT":"INSUFFICIENT",
      "AUTH":"CLEAR"},"findings":[]}
      """;
  private static final String HEALTH_FINDINGS = """
      {"components":[],"coverage":{"SQL":"CLEAR","PRODUCT":"FINDINGS","AUTH":"FINDINGS"},
       "findings":[{"key":"lost-filter","check":"PRODUCT","references":"Server.java:12",
       "severity":"HIGH","confidence":"HIGH","evidence":"Filters disappear on refresh",
       "impact":"Wrong cards","correction":"Retain the filter","tradeoffs":"Extra state"},
       {"key":"private-warning","check":"AUTH","references":"Rules.java:4",
       "severity":"HIGH","confidence":"MEDIUM","evidence":"Inconsistent policy",
       "impact":"Access drift","correction":"Share policy","tradeoffs":"Migration"}]}
      """;

  private HealthReviews healthReviews(int budget, boolean enabled) throws IOException {
    settings.saveBoardSettings(board, settings.boardOverrides(board).toBuilder()
        .suggestedInvestigationEngine(Optional.of(ENGINE))
        .suggestedImplementationEngine(Optional.of(ENGINE)).aiTestsByDefault(true).build());
    settings.saveHealth(board, new HealthSettingsDbo(board.gitPath(), enabled, "02:00", "04:00",
        budget, Set.of(HealthCheck.SQL, HealthCheck.PRODUCT, HealthCheck.AUTH)));
    when(harness.supportsBoardMcp()).thenReturn(true);
    when(access.connect(eq(board), any())).thenReturn(Optional.of(mock(McpConnection.class)));
    when(access.connectWorkspace(eq(board), any(), any(), any()))
        .thenReturn(Optional.of(mock(McpConnection.class)));
    final GitInvestigation reviewGit = mock(GitInvestigation.class);
    when(reviewGit.refresh(any(), any(), eq("test"))).thenReturn(BASE, HEAD);
    return new HealthReviews(boards, tickets, memories, settings,
        new HarnessRegistry(List.of(harness)), reviewGit);
  }

  @Test
  void healthStartAndScheduleFindTheLiveReviewMissingFromDisplay() throws IOException {
    tickets = spy(tickets);
    final HealthReviews health = healthReviews(2, true);
    final TicketGitRepoStorage store = tickets.forBoard(board);
    doReturn(store.display()).when(tickets).display(board);
    final TicketId id = health.start(board, Optional.empty());
    assertThat(health.displayed(board)).isEmpty();

    assertThat(health.start(board, Optional.empty())).isEqualTo(id);
    health.maintain(board, Clock.fixed(Instant.parse("2099-01-01T03:00:00Z"), ZoneOffset.UTC));
    assertThat(store.tickets().listActive()).extracting(TicketMetadata::id).containsExactly(id);
  }

  @Test
  void healthResumesPinnedBatchesAndPublishesOnlySelectedFixes() throws IOException {
    legacyPublishingContracts();
    final HealthReviews health = healthReviews(2, false);
    final BoardSettingsManager fresh = createSettings(runtime, boards,
        new HarnessRegistry(List.of(harness)));
    assertThat(fresh.health(board).checks()).containsExactlyInAnyOrder(
        HealthCheck.SQL, HealthCheck.PRODUCT, HealthCheck.AUTH);
    assertThat(fresh.health(secondBoard()).checks()).hasSize(61);
    final TicketGitRepoStorage store = tickets.forBoard(board);
    final TicketId id = health.start(board, Optional.empty());
    assertThat(health.start(board, Optional.empty())).isEqualTo(id);
    final List<String> replies = new ArrayList<>(List.of(DISCOVER_HEALTH, HEALTH_FINDINGS,
        CLEAR_HEALTH, HEALTH_FINDINGS));
    when(harness.start(any())).thenAnswer(call -> {
      final HarnessRequest request = call.getArgument(0);
      assertThat(request.access()).isEqualTo(Access.READ_ONLY);
      assertThat(request.prompt()).contains(BASE, "Lessons", "per component");
      return completed(replies.removeFirst());
    });
    run(next(""));
    run(next(""));
    assertThat(queue.scan(settings.loadScheduling(), Instant.now(), key -> false)).isEmpty();
    final TicketGitRepoStorage reopened = new TicketGitRepoStorage(store.checkout(),
        new IdGenerator(), Clock.systemUTC(), () -> settings.loadTicketDefaults(board));
    assertThat(reopened.metadata(id).health().orElseThrow().paused()).isTrue();
    assertThat(reopened.description(id)).contains("Continue review", "next enabled",
        "2 of 2 runs used", "2 remaining", "Server.java:12", "Pending");
    assertThat(reopened.display().healthBatches().list(id)).hasSize(2);
    tickets.refresh(board);
    assertThat(health.start(board, Optional.of(store.metadata(id).version()))).isEqualTo(id);
    settings.saveDreaming(board, true, "01:00", "05:00", true);
    run(next(""));
    run(next(""));
    assertThat(replies).isEmpty();
    assertThat(store.description(id)).contains("Possible regression", "Reviewed without findings",
        "Inapplicable", "Insufficient evidence", "Confidence HIGH", "Severity HIGH",
        "Wrong cards", "Retain the filter", "Extra state").doesNotContain("### F3");
    assertThat(store.description(id).split("Server.java:12")).hasSize(2);
    assertThat(new ReportCapture(board, settings, store).record(id)).isFalse();
    assertThat(queue.scan(settings.loadScheduling(), Instant.now(), key -> false)).isEmpty();
    verifyNoInteractions(git);
    final TicketInputDbo round = store.input().current(id).orElseThrow();
    final List<TicketInputQuestionDbo> choices = store.inputQuestions().list(id, round.id());
    assertThat(choices).hasSize(2);
    store.input().answer(id, round.ticketVersion(), round.id(), Map.of(
        choices.getFirst().id(), "Yes", choices.getLast().id(), "No"));
    run(next(""));
    assertThat(store.description(id)).contains("private-warning").endsWith("F1");
    final UUID goal = store.goals().list(id, false).getFirst().id();
    doAnswer(call -> {
      final HarnessRequest request = call.getArgument(0);
      assertThat(request.prompt()).contains("Recheck evidence", "lost-filter",
          "Full regression test").doesNotContain("private-warning");
      return publishGoals(request, """
          {"goalId":"%s","verdict":"PASSED","comment":"Refreshed","observed":"Kept"}
          """.formatted(goal));
    }).when(harness).start(any());
    run(next(""));
    assertThat(store.metadata(id).status()).isEqualTo(TicketStatus.TEST);
    verify(git).open(any(), any(), any(), eq(BASE), eq(true), any());
    assertThat(store.tested(id, 1).orElseThrow().verified()).contains(HEAD);
    assertThat(store.goals().list(id, false)).singleElement()
        .satisfies(item -> assertThat(item.text()).isEqualTo("Full regression test"));
    assertThat(store.tickets().listActive()).hasSize(1);
    assertThat(new ReportCapture(board, settings, store).record(id)).isFalse();
    store.testResponses().record(id, goal, 1, "Tester", TestResult.FAILED, "Still wrong");
    TestResolution.FIX.queue(store, id, store.metadata(id).version(), 1);
    doAnswer(call -> failedReview(call.getArgument(0), goal, SOURCE)).when(harness).start(any());
    run(next(""));
    assertThat(store.metadata(id).status()).isEqualTo(TicketStatus.RUNNING);
    assertThat(store.blocker(id)).isPresent();
  }

  @Test
  void healthWithholdsSensitiveEvidenceBeforePersistence() throws IOException {
    final TicketId id = healthReviews(3, false).start(board, Optional.empty());
    final TicketGitRepoStorage store = tickets.forBoard(board);
    when(harness.start(any())).thenReturn(completed(DISCOVER_HEALTH),
        completed(HEALTH_FINDINGS.replace("Inconsistent policy", "token=example-fixture")));
    run(next(""));
    run(next(""));
    final UUID exchange = store.prompts().history(id).getLast().request().id();
    assertThat(store.promptResponses().find(id, exchange).orElseThrow().message())
        .isEqualTo("Sensitive response withheld.");
    assertThat(store.description(id)).doesNotContain("example-fixture");
    assertThat(store.blocker(id)).isPresent();
    verifyNoInteractions(git);
  }

  @ParameterizedTest
  @CsvSource({"true,false", "false,false", "true,true", "false,true"})
  void healthScheduleContinuesOnceAndNoFixesGoToManualTest(boolean withFindings, boolean aiOnly)
      throws IOException {
    aiOnlyTesting(aiOnly);
    final HealthReviews health = healthReviews(2, true);
    final TicketGitRepoStorage store = tickets.forBoard(board);
    final Clock first = Clock.fixed(Instant.parse("2099-01-01T03:00:00Z"), ZoneOffset.UTC);
    final Clock second = Clock.offset(first, Duration.ofDays(1));
    health.maintain(board, first);
    final TicketId id = health.active(board).orElseThrow().id();
    when(harness.start(any())).thenReturn(completed(DISCOVER_HEALTH),
        completed(withFindings ? HEALTH_FINDINGS : CLEAR_HEALTH),
        completed(CLEAR_HEALTH), completed(CLEAR_HEALTH));
    run(next(""));
    run(next(""));
    health.maintain(board, first);
    assertThat(store.metadata(id).health().orElseThrow().paused()).isTrue();
    settings.knowledgeEnabled(board, false);
    health.maintain(board, second);
    assertThat(store.metadata(id).health().orElseThrow().paused()).isTrue();
    settings.knowledgeEnabled(board, true);
    health.maintain(board, second);
    health.maintain(board, second);
    run(next(""));
    run(next(""));
    if (withFindings) {
      final TicketInputDbo round = store.input().current(id).orElseThrow();
      final List<TicketInputQuestionDbo> choices = store.inputQuestions().list(id, round.id());
      store.input().answer(id, round.ticketVersion(), round.id(), Map.of(
          choices.getFirst().id(), "No", choices.getLast().id(), "No"));
      run(next(""));
    } else {
      assertThat(store.description(id)).contains("No findings.");
    }
    assertThat(store.metadata(id).status()).isEqualTo(TicketStatus.TEST);
    assertThat(store.prompts().history(id)).hasSize(4);
    assertThat(store.tested(id, 1)).isEmpty();
    assertThat(new ReleaseReview(store).pending().blockers()).isEmpty();
    verifyNoInteractions(git);
    final UUID goal = store.goals().list(id, false).getFirst().id();
    if (aiOnly) {
      assertThat(store.testing().aiOnly(store.metadata(id))).isTrue();
      assertThat(store.testResponses().find(id, goal, 1)).isEmpty();
    } else {
      final long version = store.metadata(id).version();
      assertThatThrownBy(() -> TestResolution.ACCEPT.queue(store, id, version, 1))
          .isInstanceOf(TicketOptimisticLockingException.class);
      store.testResponses().record(id, goal, 1, "Tester", TestResult.PASSED, "Reviewed");
    }
    TestResolution.ACCEPT.queue(store, id, store.metadata(id).version(), 1);
    assertThat(store.metadata(id).status()).isEqualTo(TicketStatus.DONE);
  }

  @Test
  void runsDreamingThroughTheReadOnlyTicketWorkerAndArchivesTheExchange() throws IOException {
    final TicketGitRepoStorage store = tickets.forBoard(board);
    final TicketId id = store.registerDream(new TicketDraft("Review", "", TicketPriority.LOW,
        true, ENGINE, ENGINE).toBuilder().type(TicketType.DREAMING).build(), key -> {}).id();
    final DreamAgent.Review review = mock(DreamAgent.Review.class);
    when(dreams.open(board, id)).thenReturn(Optional.of(review));
    when(review.source()).thenReturn(boards.sourceCheckoutDirectory(board));
    final RenderedPrompt rendered = prompts.forBoard(board).render(PromptType.DREAMING,
        new PromptInput.Dream("Pinned evidence"));
    when(review.render()).thenReturn(rendered);
    when(harness.supportsBoardMcp()).thenReturn(true);
    when(access.connect(eq(board), any())).thenReturn(Optional.of(mock(McpConnection.class)));
    when(harness.start(any())).thenAnswer(call -> {
      final HarnessRequest request = call.getArgument(0);
      assertThat(request.access()).isEqualTo(Access.READ_ONLY);
      assertThat(request.prompt()).contains("Pinned evidence");
      return completed("""
          {"examined":"Testing","generality":{},"checked":[],"tickets":[],"findings":[]}
          """);
    });
    run(next(""));
    assertThat(store.metadata(id).status()).isEqualTo(TicketStatus.DONE);
    assertThat(store.metadata(id).branchName()).isEmpty();
    assertThat(store.prompts().history(id)).singleElement().satisfies(exchange -> {
      assertThat(exchange.request().type()).isEqualTo(PromptType.DREAMING);
      assertThat(exchange.response().orElseThrow().successfullyCalled()).isTrue();
    });
    verify(review).record(any());
    verifyNoInteractions(git);
  }

  @Test
  void continuesDiscoveryWithinOneTicketWithoutReplayingCompletedPages() throws IOException {
    final TicketGitRepoStorage store = tickets.forBoard(board);
    final TicketId id = store.registerDream(new TicketDraft("Deep Dream", "", TicketPriority.LOW,
        true, ENGINE, ENGINE).toBuilder().type(TicketType.DREAMING).build(), key -> {}).id();
    final DreamAgent.Review review = mock(DreamAgent.Review.class);
    when(dreams.open(board, id)).thenReturn(Optional.of(review));
    when(review.source()).thenReturn(boards.sourceCheckoutDirectory(board));
    final List<UUID> done = new ArrayList<>();
    when(review.recorded(any())).thenAnswer(call -> done.contains(call.getArgument(0)));
    when(review.stage(any(), any())).thenAnswer(call -> {
      assertThat(done).doesNotContain((UUID) call.getArgument(0));
      done.add(call.getArgument(0));
      return done.size() < 2;
    });
    when(review.render()).thenAnswer(call -> prompts.forBoard(board).render(PromptType.DREAMING,
        new PromptInput.Dream("Batch " + done.size(), true)));
    when(harness.supportsBoardMcp()).thenReturn(true);
    when(access.connect(eq(board), any())).thenReturn(Optional.of(mock(McpConnection.class)));
    when(harness.start(any())).thenAnswer(call -> {
      final HarnessRequest request = call.getArgument(0);
      assertThat(request.operation()).isEqualTo(HarnessRequest.Operation.DREAM);
      assertThat(request.prompt()).contains("Batch " + done.size());
      return completed("""
          {"examined":"Testing","checked":[],"tickets":[],"files":[],"findings":[]}
          """);
    });
    run(next(""));
    assertThat(store.metadata(id).status()).isEqualTo(TicketStatus.DONE);
    assertThat(store.prompts().history(id)).hasSize(2);
    verify(review).record(any());
    verify(harness, times(2)).start(any());
  }

  @Test
  void yoloPlansExecutesAndArchivesOnLocalAcceptance(@TempDir Path local) throws IOException {
    assertThat(settings.yolo(board).enabled()).isFalse();
    assertThat(settings.yolo(board).planningRequired()).isTrue();
    settings.saveYolo(board, true, true);
    assertThat(settings.yolo(secondBoard()).enabled()).isFalse();
    final TicketGitRepoStorage store = tickets.forBoard(board);
    final TicketId id = computerTask(store);
    final Path attachment = store.checkout().resolve(
        store.attachments().repositoryPaths(id).getFirst()).normalize();
    assertThat(attachment).hasContent("one");
    assertThat(attachment.startsWith(store.checkout())).isFalse();
    assertThatThrownBy(() -> new TicketQueries(store).ticket(id))
        .isInstanceOf(java.util.NoSuchElementException.class);
    final TicketId waiting = dependent(store, "Next", false, id);
    assertThat(eligible()).isEmpty();
    assertThat(store.metadata(id).branchName()).isEmpty();
    assertThat(store.metadata(id).skipDesign()).isFalse();
    assertThat(store.display().description(id)).contains("npm");
    assertThat(store.checkout().resolve(".canai/tickets").resolve(id.value())).doesNotExist();
    final List<HarnessRequest> sent = new ArrayList<>();
    when(harness.start(any())).thenAnswer(call -> {
      final HarnessRequest request = call.getArgument(0);
      sent.add(request);
      return completed(YOLO_PLAN);
    });
    yolo.ready(board, store, id, 1, true, true);
    run(next(""));
    assertThat(eligible()).isEmpty();
    final TicketInputDbo first = store.input().current(id).orElseThrow();
    assertThatThrownBy(() -> store.input().answer(id, first.ticketVersion(), first.id(), "yes"))
        .isInstanceOf(TicketOptimisticLockingException.class);
    decideYolo(store, id, MaintenanceApproval.Decision.REQUEST_CHANGES, "Use both rows");
    run(next(""));
    assertThat(sent.getLast().prompt()).contains("Use both rows", "attachments/")
        .doesNotContain("sensitive-example");
    assertThat(sent).extracting(HarnessRequest::access).containsOnly(Access.READ_ONLY);
    assertThat(sent).noneMatch(HarnessRequest::leaveWorkOpen);
    decideYolo(store, id, MaintenanceApproval.Decision.APPROVE, "");
    final Path sheet = local.resolve("Documents/table.csv");
    final List<String> launches = new ArrayList<>();
    when(harness.start(any())).thenAnswer(call -> {
      final HarnessRequest request = call.getArgument(0);
      sent.add(request);
      assertThat(request.access()).isEqualTo(Access.YOLO);
      assertThat(request.leaveWorkOpen()).isTrue();
      assertThat(request.reportDirectory()).isEmpty();
      assertThat(request.prompt()).contains("Check npm", "fixture website");
      final Map<String, String> programs = Map.of("npm", "10", "viewer", "viewer.exe");
      assertThat(programs).containsKey("npm");
      final Map<String, String> website = Map.of("https://example.test", "Name,Value\nA,1\nB,2");
      Files.createDirectories(sheet.getParent());
      Files.writeString(sheet, website.get("https://example.test"));
      launches.add(programs.get("viewer") + " " + sheet);
      final HarnessRun result = mock(HarnessRun.class);
      final TokenUsage usage = new TokenUsage(500, OptionalLong.of(10), 100);
      when(result.completion()).thenReturn(CompletableFuture.completedFuture(
          new HarnessResult(YOLO_DONE, Optional.of(ENGINE), Optional.of(usage))));
      return result;
    });
    run(next(""));
    assertThat(sheet).hasContent("Name,Value\nA,1\nB,2");
    assertThat(launches).containsExactly("viewer.exe " + sheet);
    assertThat(store.metadata(id).status()).isEqualTo(TicketStatus.TEST);
    assertThat(store.prompts().history(id)).hasSize(3);
    assertThat(store.prompts().history(id).getLast().response().orElseThrow().tokenUse())
        .contains(new TokenUsage(500, OptionalLong.of(10), 100));
    assertThat(store.timeLog().history(id)).isNotEmpty();
    assertThat(store.tested(id, 1)).isEmpty();
    assertThat(eligible()).isEmpty();
    final UUID goal = store.goals().list(id, false).getFirst().id();
    store.testResponses().record(id, goal, 1, "Tester", TestResult.PASSED, "Opened");
    TestResolution.ACCEPT.queue(store, id, store.metadata(id).version(), 1);
    assertThat(store.tickets().find(id)).isEmpty();
    assertThat(reopened().tickets().find(id)).isEmpty();
    assertThat(sent.getLast().workspace()).isDirectory();
    assertThat(attachment).doesNotExist();
    final TicketFiles files = new TicketFiles(store.checkout());
    final Path archive = files.yoloArchive(id);
    final Path relative = files.privateTickets().resolve(id.value()).relativize(attachment);
    assertThat(archive.resolve(relative)).hasContent("one");
    assertThat(files.text(archive.resolve("description.md"))).contains("Check npm");
    assertThat(files.entries(archive.resolve("prompts"))).hasSize(3);
    assertThat(TicketYaml.read(files, archive.resolve("ticket.yml"), TicketMetadata.class)
        .status()).isEqualTo(TicketStatus.DONE);
    assertThat(archive.startsWith(store.checkout())).isFalse();
    assertThat(store.display().tickets().find(id)).isEmpty();
    assertThat(sheet).exists();
    assertThat(eligible()).containsExactly(waiting);
    verify(git, never()).open(any(), any(), any(), any(), anyBoolean(), any());
    verify(git, never()).publish(any(), any(), any());
    verify(merges, never()).verify(any(), any(), any(), any());
  }

  @Test
  void yoloDisableLeavesStartedRunAndHistoryIntact() throws IOException {
    settings.saveYolo(board, true, false);
    final TicketGitRepoStorage store = tickets.forBoard(board);
    final TicketId id = computerTask(store);
    yolo.ready(board, store, id, 1, false, false);
    final HarnessRun active = mock(HarnessRun.class);
    when(active.completion()).thenAnswer(call -> {
      settings.saveYolo(board, false, false);
      return completed(YOLO_DONE).completion();
    });
    when(harness.start(any())).thenReturn(active);
    run(next(""));
    verify(active, never()).cancel();
    assertThat(settings.yolo(board).enabled()).isFalse();
    assertThat(store.metadata(id).status()).isEqualTo(TicketStatus.TEST);
    assertThat(store.prompts().history(id)).singleElement().satisfies(exchange ->
        assertThat(store.promptResponses().find(id, exchange.request().id()).orElseThrow()
            .message()).isEqualTo(YOLO_DONE));
  }

  @Test
  void yoloDirectAuthorizationIsLocalSingleUseAndReworkRespectsPolicy() throws IOException {
    settings.saveYolo(board, true, false);
    final TicketGitRepoStorage store = tickets.forBoard(board);
    final TicketId id = computerTask(store);
    yolo.ready(board, store, id, 1, false, false);
    final TicketWorkCandidate queued = next("");
    settings.saveYolo(board, false, true);
    assertThat(eligible()).isEmpty();
    assertThat(settings.yolo(board).planningRequired()).isFalse();
    settings.saveYolo(board, true, false);
    when(harness.start(any())).thenReturn(completed(YOLO_DONE), completed(YOLO_PLAN));
    run(queued);
    verify(harness).start(argThat(request -> request.access() == Access.YOLO));
    assertThat(store.metadata(id).status()).isEqualTo(TicketStatus.TEST);
    final UUID goal = store.goals().list(id, false).getFirst().id();
    store.testResponses().record(id, goal, 1, "Tester", TestResult.FAILED, "Missing row");
    TestResolution.FIX.queue(store, id, store.metadata(id).version(), 1);
    assertThat(eligible()).isEmpty();
    settings.saveYolo(board, true, true);
    final long version = store.metadata(id).version();
    assertThatThrownBy(() -> yolo.ready(board, store, id, version, false, false))
        .isInstanceOf(TicketOptimisticLockingException.class);
    yolo.ready(board, store, id, version, true, false);
    run(next(""));
    verify(harness).start(argThat(request -> request.access() == Access.READ_ONLY
        && request.prompt().contains("Checked both rows and the viewer argument.")));
    decideYolo(store, id, MaintenanceApproval.Decision.REJECT, "Stop");
    assertThat(eligible()).isEmpty();
    verify(harness, times(1)).start(argThat(request -> request.access() == Access.YOLO));
  }

  @Test
  void yoloRetryAfterProviderFailureRequiresNewConsent() throws IOException {
    settings.saveYolo(board, true, false);
    final TicketGitRepoStorage store = tickets.forBoard(board);
    final TicketId id = computerTask(store);
    final HarnessRun failed = mock(HarnessRun.class);
    when(failed.completion()).thenReturn(CompletableFuture.failedFuture(
        new AgentExitException(17, "YOLO_RAW_OUTPUT password=sensitive-example")));
    when(harness.start(any())).thenReturn(failed, completed(YOLO_DONE));
    yolo.ready(board, store, id, 1, false, true);
    run(next(""));
    final UUID failure = store.blocker(id).orElseThrow().reference();
    assertThat(store.promptResponses().find(id, failure).orElseThrow().message())
        .contains("17").doesNotContain("YOLO_RAW_OUTPUT", "sensitive-example");
    store.retryExecution(id, store.metadata(id).version(), failure);
    run(next(""));
    assertThat(store.metadata(id).status()).isEqualTo(TicketStatus.TODO);
    verify(harness).start(any());
    yolo.ready(board, store, id, store.metadata(id).version(), false, false);
    run(next(""));
    verify(harness).start(argThat(HarnessRequest::leaveWorkOpen));
    verify(harness).start(argThat(request -> !request.leaveWorkOpen()
        && request.prompt().contains("Check for partial effects")));
    assertThat(store.metadata(id).status()).isEqualTo(TicketStatus.TEST);
  }

  @Test
  void yoloQueuedPermissionExpiresOnRuntimeHandover() throws IOException {
    settings.saveYolo(board, true, false);
    final TicketGitRepoStorage store = tickets.forBoard(board);
    final TicketId id = computerTask(store);
    yolo.ready(board, store, id, 1, false, false);
    yolo.clear();
    run(next(""));
    assertThat(store.metadata(id).status()).isEqualTo(TicketStatus.TODO);
    assertThat(store.metadata(id).ready()).isFalse();
    verify(harness, never()).start(any());
  }

  @Test
  void yoloRecoveredAttemptCannotRepeatAfterAnInterruption() throws IOException {
    settings.saveYolo(board, true, false);
    final TicketGitRepoStorage store = tickets.forBoard(board);
    final TicketId id = computerTask(store);
    yolo.ready(board, store, id, 1, false, false);
    final TicketWorkCandidate queued = next("");
    final RenderedPrompt prompt = prompts.forBoard(board).render(PromptType.YOLO_EXECUTE,
        new PromptInput.Saved(id));
    final TicketPromptRequestDbo started = store.startWork(id, queued.ticket().version(),
        ENGINE, prompt);
    final TicketGitRepoStorage recovered = reopened();
    run(new TicketWorkCandidate(board, recovered, recovered.metadata(id), Tier.RECOVERY,
        queued.cutoff(), Instant.MAX));
    assertThat(recovered.metadata(id).status()).isEqualTo(TicketStatus.TODO);
    assertThat(recovered.metadata(id).ready()).isFalse();
    assertThat(recovered.prompts().find(id, started.id())).isPresent();
    assertThat(recovered.promptResponses().find(id, started.id())).isEmpty();
    assertThat(eligible()).isEmpty();
    verify(harness, never()).start(any());
  }

  @Test
  void yoloCopiedReadyStateIsIneligibleEvenOnAnEnabledBoard() throws IOException {
    final TicketGitRepoStorage store = tickets.forBoard(board);
    assertThatThrownBy(() -> computerTask(store)).isInstanceOf(IllegalArgumentException.class);
    settings.saveYolo(board, true, false);
    final TicketId id = computerTask(store);
    yolo.ready(board, store, id, 1, false, false);
    final BoardBaseDbo other = secondBoard();
    final TicketGitRepoStorage copy = tickets.forBoard(other);
    final Path source = store.checkout().resolveSibling(".board-yolo/tickets").resolve(id.value());
    final Path imported = Files.createDirectories(copy.checkout().resolve(".canai/tickets")
        .resolve(id.value()));
    for (final String name : List.of("ticket.jsonl", ".gitattributes")) {
      Files.copy(source.resolve(name), imported.resolve(name));
    }
    copy.refresh();
    assertThat(settings.yolo(other).enabled()).isFalse();
    settings.saveYolo(other, true, false);
    assertThat(copy.tickets().listActive()).isEmpty();
    assertThat(copy.display().tickets().listActive()).isEmpty();
    assertThat(queue.scan(settings.loadScheduling(), Instant.now(), key -> false))
        .extracting(TicketWorkCandidate::board).containsExactly(board);
  }

  private static TicketId computerTask(TicketGitRepoStorage store) {
    final TicketDraft draft = new TicketDraft("Computer task",
        "Check npm, read https://example.test, create a spreadsheet and open it in viewer"
            + "\npassword: sensitive-example",
        TicketPriority.HIGH, true, ENGINE, ENGINE).toBuilder().skipDesign(true)
        .type(TicketType.YOLO).build();
    final TicketAttachmentUpload upload = new TicketAttachmentUpload("rows.txt", "text/plain",
        () -> new ByteArrayInputStream("one".getBytes(java.nio.charset.StandardCharsets.UTF_8)));
    return store.register(draft, List.of(), List.of("Check spreadsheet"), List.of(upload),
        "Tester").id();
  }

  private void decideYolo(TicketGitRepoStorage store, TicketId id,
      MaintenanceApproval.Decision decision, String feedback) {
    final TicketInputDbo review = store.input().current(id).orElseThrow();
    assertThat(review.yoloReview()).isTrue();
    final String plan = store.inputQuestions().list(id, review.id()).getFirst().question();
    yolo.decide(board, store, id, review.ticketVersion(), review.id(),
        MaintenanceApproval.digest(plan), decision, feedback, true);
  }

  private static final String PLAN = """
      {"outcome":"planned","operation":"INSPECT","inspection":"Checked requested scope",
       "effects":"Read only","verification":"Check the resources again"}
      """;

  @Test
  @Tag("native-source")
  void maintenanceRequiresReviewedPlanAndHumanAcceptanceBeforeUnblocking() throws IOException {
    final TicketGitRepoStorage store = tickets.forBoard(board);
    final TicketId id = maintenance(store, new Maintenance(Maintenance.Scope.READ_ONLY, ""));
    final TicketId waiting = dependent(store, "Next", false, id);
    final List<HarnessRequest> sent = new ArrayList<>();
    when(harness.start(any())).thenAnswer(call -> {
      sent.add(call.getArgument(0));
      return completed(PLAN);
    });
    run(next(""));
    assertThat(store.input().current(id)).isPresent();
    assertThat(eligible()).isEmpty();
    review(store, id, MaintenanceApproval.Decision.REQUEST_CHANGES, "Inspect the backup");
    run(next(""));
    assertThat(sent.getLast().prompt()).contains("Inspect the backup");
    final UUID plan = review(store, id, MaintenanceApproval.Decision.APPROVE, "");
    when(harness.start(any())).thenReturn(confirm(plan), completed("""
        {"outcome":"verified","evidence":"Backup present."}
        """));
    run(next(""));
    run(next(""));
    assertThat(store.metadata(id).status()).isEqualTo(TicketStatus.TEST);
    assertThat(store.tested(id, 1)).isEmpty();
    assertThat(eligible()).isEmpty();
    final UUID goal = store.goals().list(id, false).getFirst().id();
    store.testResponses().record(id, goal, 1, "Reviewer", TestResult.FAILED, "Wrong location");
    TestResolution.FIX.queue(store, id, store.metadata(id).version(), 1);
    when(harness.start(any())).thenReturn(completed(PLAN));
    run(next(""));
    final UUID revised = review(store, id, MaintenanceApproval.Decision.APPROVE, "");
    when(harness.start(any())).thenReturn(confirm(revised), completed("""
        {"outcome":"verified","evidence":"Backup in correct location."}
        """));
    run(next(""));
    run(next(""));
    assertThatThrownBy(() -> TestResolution.ACCEPT.queue(store, id, store.metadata(id).version(), 2))
        .isInstanceOf(TicketOptimisticLockingException.class);
    store.testResponses().record(id, goal, 2, "Reviewer", TestResult.PASSED, "Confirmed");
    TestResolution.ACCEPT.queue(store, id, store.metadata(id).version(), 2);
    assertThat(reopened().metadata(id).status()).isEqualTo(TicketStatus.DONE);
    assertThat(store.maintenanceEvents().list(id)).extracting(event -> event.detail())
        .contains("Backup present.", "Backup in correct location.");
    assertThat(eligible()).containsExactly(waiting);
    verify(git, never()).open(any(), any(), any(), any(), anyBoolean(), any());
    verify(git, never()).publish(any(), any(), any());
    verify(merges, never()).verify(any(), any(), any(), any());
    verify(harness, times(7)).start(argThat(request -> request.access() == Access.READ_ONLY));
  }

  @Test
  void maintenanceCleanupOnlyDeletesTheReviewedFile(@TempDir Path local) throws IOException {
    final TicketGitRepoStorage store = tickets.forBoard(board);
    final Path selected = Files.writeString(local.resolve("selected.txt"), "old");
    final Path keep = Files.writeString(local.resolve("other.txt"), "keep");
    final TicketId id = maintenance(store,
        new Maintenance(Maintenance.Scope.LOCAL_FILESYSTEM, selected.toString()));
    when(harness.start(any())).thenReturn(completed(PLAN.replace("INSPECT", "DELETE_FILE")));
    run(next(""));
    assertThat(selected).exists();
    final UUID first = review(store, id, MaintenanceApproval.Decision.APPROVE, "");
    Files.writeString(selected, "new");
    when(harness.start(any())).thenReturn(confirm(first),
        completed(PLAN.replace("INSPECT", "DELETE_FILE")));
    run(next(""));
    assertThat(selected).hasContent("new");
    run(next(""));
    final UUID second = review(store, id, MaintenanceApproval.Decision.APPROVE, "");
    when(harness.start(any())).thenReturn(confirm(second));
    run(next(""));
    assertThat(selected).doesNotExist();
    assertThat(keep).hasContent("keep");
    assertThat(store.metadata(id).ticketSubState())
        .contains(TicketStatus.RUNNING.substate().MAINTENANCE_VERIFY);
    when(harness.start(any())).thenReturn(completed("""
        {"outcome":"verified","evidence":"Confirmed removal."}
        """), completed(PLAN));
    run(next(""));
    final UUID goal = store.goals().list(id, false).getFirst().id();
    store.testResponses().record(id, goal, 1, "Reviewer", TestResult.FAILED, "Check other file");
    TestResolution.FIX.queue(store, id, store.metadata(id).version(), 1);
    run(next(""));
    assertThat(store.input().current(id).orElseThrow().maintenanceScope())
        .contains(Maintenance.Scope.READ_ONLY);
    final UUID recheck = review(store, id, MaintenanceApproval.Decision.APPROVE, "");
    Files.writeString(selected, "replacement");
    when(harness.start(any())).thenReturn(confirm(recheck));
    run(next(""));
    assertThat(selected).hasContent("replacement");
    assertThat(store.metadata(id).ticketSubState())
        .contains(TicketStatus.RUNNING.substate().MAINTENANCE_PLAN);
  }

  @Test
  void maintenancePreservesUncertainResultsAcrossRestart(@TempDir Path local) throws IOException {
    final TicketGitRepoStorage store = tickets.forBoard(board);
    final Path file = Files.writeString(local.resolve("cleanup.txt"), "old");
    final TicketId id = maintenance(store,
        new Maintenance(Maintenance.Scope.LOCAL_FILESYSTEM, file.toString()));
    when(harness.start(any())).thenReturn(completed(PLAN.replace("INSPECT", "DELETE_FILE")));
    run(next(""));
    final UUID plan = review(store, id, MaintenanceApproval.Decision.APPROVE, "");
    doAnswer(call -> {
      call.callRealMethod();
      throw new IOException("Uncertain result");
    }).when(operations).execute(any(), any(), any());
    when(harness.start(any())).thenReturn(confirm(plan));
    run(next(""));
    assertThat(file).doesNotExist();
    final TicketGitRepoStorage recovered = reopened();
    assertThat(recovered.maintenanceEvents().list(id))
        .anyMatch(event -> event.detail().contains("Attempt started"))
        .anyMatch(event -> event.detail().contains("Target absent"));
    assertThat(recovered.metadata(id).ticketSubState())
        .contains(TicketStatus.RUNNING.substate().MAINTENANCE_PLAN);
    Files.writeString(file, "new");
    when(harness.start(any())).thenReturn(completed(PLAN.replace("INSPECT", "DELETE_FILE")));
    run(next(""));
    assertThat(store.input().current(id)).isPresent();
    assertThat(file).hasContent("new");
    verify(operations).execute(any(), any(), any());
  }

  @Test
  void blenderInstallationWaitsForApprovalAndSurvivesAConfirmationRetry() throws IOException {
    final TicketGitRepoStorage store = tickets.forBoard(board);
    final Maintenance request = new Maintenance(Maintenance.Scope.BLENDER, "");
    final TicketId id = maintenance(store, request);
    final Path source = boards.sourceCheckoutDirectory(board);
    final BlenderRelease release = BlenderRelease.WINDOWS_X64;
    final MaintenanceOperation operation = new MaintenanceOperation(request.scope(),
        home.resolve(release.directory()), release.url() + "\nSHA-256 " + release.sha256());
    doReturn(operation).when(operations).inspect(source, request, false);
    doReturn("Verified Blender launcher.").when(operations).execute(source, request, operation);
    when(harness.start(any())).thenReturn(completed(PLAN.replace("INSPECT", "INSTALL_BLENDER")));
    run(next(""));
    final TicketInputDbo round = store.input().current(id).orElseThrow();
    assertThat(store.inputQuestions().list(id, round.id()).getFirst().question())
        .contains(operation.describe(), release.sha256(), "Current user. No elevation.");
    verify(operations, never()).execute(any(), any(), any());
    final UUID plan = review(store, id, MaintenanceApproval.Decision.APPROVE, "");
    when(harness.start(any())).thenReturn(completed("""
        {"outcome":"failed","reason":"Interrupted during confirmation.","progress":"Read only."}
        """), confirm(plan), completed("""
        {"outcome":"verified","evidence":"Confirmed Blender launcher digest."}
        """));
    run(next(""));
    verify(operations, never()).execute(any(), any(), any());
    final UUID failed = store.blocker(id).orElseThrow().reference();
    store.retryExecution(id, store.metadata(id).version(), failed);
    run(next(""));
    run(next(""));
    verify(operations).execute(source, request, operation);
    assertThat(store.input().history(id)).hasSize(1);
    assertThat(store.metadata(id).status()).isEqualTo(TicketStatus.TEST);
  }

  private static final Maintenance CODEBASE =
      new Maintenance(Maintenance.Scope.CODEBASE_MEMORY, "");

  private TicketId planInstallation(TicketGitRepoStorage store) throws IOException {
    final TicketId id = maintenance(store, CODEBASE);
    final Path source = boards.sourceCheckoutDirectory(board);
    final MaintenanceOperation install = new MaintenanceOperation(CODEBASE.scope(),
        home.resolve("codebase-memory-mcp"), home.resolve("release.zip").toString());
    doReturn(install).when(operations).inspect(source, CODEBASE, false);
    doReturn("Verified installation").when(operations).execute(source, CODEBASE, install);
    doReturn("Archive local-release.zip\nMatching SHA-256 abc123")
        .when(operations).verifyCodebaseInstallation();
    when(harness.start(any())).thenReturn(completed(PLAN.replace("INSPECT", install.name())));
    run(next(""));
    final TicketInputDbo round = store.input().current(id).orElseThrow();
    assertThat(store.inputQuestions().list(id, round.id())).singleElement()
        .satisfies(question -> assertThat(question.question()).contains(install.describe(),
            "CBM Lens", "release.zip", "Current user. No elevation.", "SHA-256"));
    verify(operations, never()).execute(any(), any(), any());
    return id;
  }

  @Test
  void codebaseRejectionArchivesWithoutInstalling() throws IOException {
    final TicketGitRepoStorage store = tickets.forBoard(board);
    final TicketId id = planInstallation(store);
    review(store, id, MaintenanceApproval.Decision.REJECT, "Stop");
    assertThat(store.metadata(id).status()).isEqualTo(TicketStatus.DONE);
    assertThat(eligible()).isEmpty();
    verify(operations, never()).execute(any(), any(), any());
  }

  @Test
  void codebaseInstallationWaitsForApprovalAndVerification() throws IOException {
    final TicketGitRepoStorage store = tickets.forBoard(board);
    final TicketId id = planInstallation(store);
    final Path source = boards.sourceCheckoutDirectory(board);
    final MaintenanceOperation install = operations.inspect(source, CODEBASE, false);
    final UUID plan = review(store, id, MaintenanceApproval.Decision.APPROVE, "");
    when(harness.start(any())).thenReturn(confirm(plan), completed("""
        {"outcome":"verified","evidence":"Verified installed binary."}
        """));
    run(next(""));
    run(next(""));
    verify(operations).execute(source, CODEBASE, install);
    verify(harness).start(argThat(call -> call.access() == Access.READ_ONLY
        && call.prompt().contains("Archive local-release.zip")
        && call.prompt().contains("Matching SHA-256 abc123")));
    assertThat(store.metadata(id).status()).isEqualTo(TicketStatus.TEST);
    assertThat(store.maintenanceEvents().list(id)).extracting(MaintenanceEventDbo::phase)
        .containsExactlyInAnyOrder(MaintenanceEventDbo.Phase.APPROVED,
            MaintenanceEventDbo.Phase.STARTED, MaintenanceEventDbo.Phase.APPLIED,
            MaintenanceEventDbo.Phase.VERIFIED);
  }

  @Test
  void codebaseApprovalWaitsForAnExclusiveWorker() throws Exception {
    final TicketGitRepoStorage store = tickets.forBoard(board);
    final TicketId id = planInstallation(store);
    final TicketId other = implementationTicket(store);
    final StartupChecks startup = mock(StartupChecks.class);
    when(startup.ready()).thenReturn(true);
    final CountDownLatch finish = new CountDownLatch(1);
    final BoardTicketWorkflow hold = spy(workflow);
    doAnswer(call -> {
      final TicketExecution execution = call.getArgument(0);
      finish.await(10, TimeUnit.SECONDS);
      store.tickets().saveTicket(execution.ticket().toBuilder().ready(false).build());
      return null;
    }).when(hold).run(any(), argThat(ticket -> ticket.id().equals(other)));
    final BoardTicketEngine engine =
        new BoardTicketEngine(startup, settings, queue, hold, admission);
    try {
      engine.poll();
      assertThat(engine.activeTickets(board.id())).containsExactly(other);
      final UUID plan = review(store, id, MaintenanceApproval.Decision.APPROVE, "");
      when(harness.start(any())).thenReturn(confirm(plan));
      engine.poll();
      assertThat(store.metadata(id).ready()).isTrue();
      verify(operations, never()).execute(any(), any(), any());
      finish.countDown();
      await().pollDelay(Duration.ZERO).until(() -> engine.activeTickets(board.id()).isEmpty());
      engine.poll();
      await().until(() -> store.metadata(id).ticketSubState()
          .filter(TicketStatus.RUNNING.substate().MAINTENANCE_VERIFY::equals).isPresent());
      verify(operations).execute(any(), eq(CODEBASE), any());
      assertThat(store.input().history(id)).hasSize(1);
    } finally {
      finish.countDown();
      engine.beginDrain();
      engine.awaitIdle();
    }
  }

  @Test
  void codebaseInterruptedConfirmationRecoversOnTheSameServer() throws IOException {
    final TicketGitRepoStorage store = tickets.forBoard(board);
    final TicketId id = planInstallation(store);
    final UUID plan = review(store, id, MaintenanceApproval.Decision.APPROVE, "");
    final RenderedPrompt prompt = prompts.forBoard(board).render(PromptType.MAINTENANCE_EXECUTE,
        new PromptInput.Saved(id));
    store.startWork(id, store.metadata(id).version(), ENGINE, prompt);
    final TicketGitRepoStorage fresh = reopened();
    final TicketWorkCandidate recovery = queue.scan(settings.loadScheduling(),
        Instant.now().plus(Duration.ofDays(1)), key -> false).getFirst();
    when(harness.start(any())).thenReturn(confirm(plan));
    run(new TicketWorkCandidate(board, fresh, fresh.metadata(id), recovery.tier(),
        recovery.cutoff(), Instant.MAX));
    assertThat(fresh.input().history(id)).hasSize(1);
    assertThat(fresh.maintenanceEvents().list(id))
        .anyMatch(event -> event.detail().contains("original approval"));
    verify(operations).execute(any(), eq(CODEBASE), any());
  }

  @Test
  void codebaseFailedConfirmationRetryRetainsApproval() throws IOException {
    final TicketGitRepoStorage store = tickets.forBoard(board);
    final TicketId id = planInstallation(store);
    final UUID plan = review(store, id, MaintenanceApproval.Decision.APPROVE, "");
    when(harness.start(any())).thenReturn(completed("""
        {"outcome":"failed","reason":"Interrupted during confirmation.","progress":"Read only."}
        """), confirm(plan));
    run(next(""));
    verify(operations, never()).execute(any(), any(), any());
    final UUID failed = store.blocker(id).orElseThrow().reference();
    store.retryExecution(id, store.metadata(id).version(), failed);
    run(next(""));
    assertThat(store.input().history(id)).hasSize(1);
    verify(operations).execute(any(), eq(CODEBASE), any());
  }

  @Test
  void codebaseExpiredApprovalRecordsQueueDelay() throws IOException {
    final TicketGitRepoStorage store = tickets.forBoard(board);
    final TicketId id = planInstallation(store);
    approvals = new MaintenanceApproval(prompts, operations,
        Clock.offset(Clock.systemUTC(), Duration.ofHours(-1)));
    review(store, id, MaintenanceApproval.Decision.APPROVE, "");
    run(next(""));
    assertThat(store.maintenanceEvents().list(id)).anySatisfy(event ->
        assertThat(event.detail()).contains("expired", "queued", "Installation did not start"));
    verify(operations, never()).execute(any(), any(), any());
  }

  @ParameterizedTest
  @ValueSource(strings = {"package", "version", "destination", "privileges"})
  void codebaseDriftDuringConfirmationStopsBeforeStart(String change) throws IOException {
    final TicketGitRepoStorage store = tickets.forBoard(board);
    final TicketId id = planInstallation(store);
    final UUID plan = review(store, id, MaintenanceApproval.Decision.APPROVE, "");
    final Path source = boards.sourceCheckoutDirectory(board);
    final MaintenanceOperation approved = operations.inspect(source, CODEBASE, false);
    final MaintenanceOperation changed = new MaintenanceOperation(
        change.equals("privileges") ? Maintenance.Scope.ADMINISTRATOR : approved.scope(),
        switch (change) {
          case "destination" -> home.resolve("other");
          case "version" -> home.resolve("canai-cbm-0.14.0/codebase-memory-mcp");
          default -> approved.target();
        }, change.equals("package") ? "different-release.zip" : approved.fingerprint());
    when(harness.start(any())).thenAnswer(call -> {
      doReturn(changed).when(operations).inspect(source, CODEBASE, false);
      return confirm(plan);
    });
    run(next(""));
    assertThat(store.metadata(id).ticketSubState())
        .contains(TicketStatus.RUNNING.substate().MAINTENANCE_PLAN);
    final String reason = change.equals("version") ? "destination" : change;
    assertThat(store.maintenanceEvents().list(id))
        .noneMatch(event -> event.phase() == MaintenanceEventDbo.Phase.STARTED)
        .anySatisfy(event -> assertThat(event.detail())
            .contains(reason, "Installation did not start"));
    verify(operations, never()).execute(any(), any(), any());
  }

  @Test
  @Tag("native-filesystem")
  void codebaseCopiedHistoryHasNoLocalPermission() throws IOException {
    final TicketGitRepoStorage store = tickets.forBoard(board);
    final TicketId id = planInstallation(store);
    review(store, id, MaintenanceApproval.Decision.APPROVE, "");
    final BoardBaseDbo other = secondBoard();
    final TicketGitRepoStorage copy = tickets.forBoard(other);
    final Path relative = Path.of(".canai/tickets").resolve(id.value());
    FileSystemUtils.copyRecursively(store.checkout().resolve(relative),
        copy.checkout().resolve(relative));
    copy.refresh();
    run(new TicketWorkCandidate(other, copy, copy.metadata(id), Tier.NEEDS_INPUT,
        Instant.MIN, Instant.MAX));
    assertThat(copy.maintenanceEvents().list(id)).anySatisfy(event ->
        assertThat(event.detail()).contains("No local approval", "Installation did not start"));
    verify(operations, never()).execute(any(), any(), any());
  }

  @Test
  void codebaseCrashAfterStartPreservesEvidenceAndCannotReplay() throws IOException {
    final TicketGitRepoStorage store = tickets.forBoard(board);
    final TicketId id = planInstallation(store);
    final UUID plan = review(store, id, MaintenanceApproval.Decision.APPROVE, "");
    final TicketDbo queued = store.tickets().find(id).orElseThrow();
    when(harness.start(any())).thenReturn(confirm(plan));
    doThrow(new IllegalStateException("Simulated crash")).when(operations)
        .execute(any(), eq(CODEBASE), any());
    assertThatThrownBy(() -> run(next(""))).hasMessageContaining("Simulated crash");
    final TicketGitRepoStorage fresh = reopened();
    assertThat(approvals.consume(fresh, queued, boards.sourceCheckoutDirectory(board))).isEmpty();
    run(new TicketWorkCandidate(board, fresh, fresh.metadata(id), Tier.RECOVERY,
        Instant.now().plus(Duration.ofDays(1)), Instant.MAX));
    assertThat(fresh.maintenanceEvents().list(id))
        .allMatch(event -> event.planId().equals(plan))
        .anyMatch(event -> event.detail().contains("Attempt started"))
        .anyMatch(event -> event.detail().contains("Installation already started"));
    assertThat(fresh.metadata(id).ticketSubState())
        .contains(TicketStatus.RUNNING.substate().MAINTENANCE_PLAN);
    verify(operations).execute(any(), eq(CODEBASE), any());
  }

  @Test
  void codebaseInstallationRetryOnlyVerifiesLegacyAppliedResult() throws IOException {
    final TicketGitRepoStorage store = tickets.forBoard(board);
    final TicketId id = maintenance(store, new Maintenance(Maintenance.Scope.CODEBASE_MEMORY, ""));
    final TicketDbo ticket = store.tickets().find(id).orElseThrow();
    final UUID plan = UUID.randomUUID();
    store.advanceMaintenance(ticket.toBuilder().status(TicketStatus.RUNNING)
        .ticketSubState(Optional.of(TicketStatus.RUNNING.substate().MAINTENANCE_VERIFY))
        .ready(true).build(), plan, MaintenanceEventDbo.Phase.APPLIED,
        "Installed and verified Codebase Memory 0.13.0. PATH and agent configuration unchanged.");
    doThrow(new IOException("release unavailable")).doReturn("Archive pinned.zip")
        .when(operations).verifyCodebaseInstallation();
    run(next(""));
    verify(harness, never()).start(any());
    assertThat(store.metadata(id).ticketSubState())
        .contains(TicketStatus.RUNNING.substate().MAINTENANCE_VERIFY);
    final UUID failed = store.blocker(id).orElseThrow().reference();
    assertThat(store.executionExplanation(id, failed).orElseThrow())
        .contains("without reinstalling");
    store.retryExecution(id, store.metadata(id).version(), failed);
    when(harness.start(any())).thenReturn(completed("""
        {"outcome":"failed","reason":"Independent checksum verification incomplete.",
         "progress":"Confirmed the executable version."}
        """), completed("""
        {"outcome":"verified","evidence":"Digests and version match."}
        """));
    run(next(""));
    final UUID incomplete = store.blocker(id).orElseThrow().reference();
    assertThat(store.executionExplanation(id, incomplete).orElseThrow())
        .contains("Independent checksum verification incomplete.");
    store.retryExecution(id, store.metadata(id).version(), incomplete);
    run(next(""));
    verify(harness, times(2)).start(argThat(call -> call.access() == Access.READ_ONLY
        && call.prompt().contains("Archive pinned.zip")
        && call.prompt().contains(plan.toString())));
    verify(operations, times(3)).verifyCodebaseInstallation();
    verify(operations, never()).execute(any(), any(), any());
    assertThat(store.metadata(id).status()).isEqualTo(TicketStatus.TEST);
    assertThat(store.maintenanceEvents().list(id)).extracting(MaintenanceEventDbo::phase)
        .containsExactlyInAnyOrder(MaintenanceEventDbo.Phase.APPLIED,
            MaintenanceEventDbo.Phase.VERIFIED);
  }

  @Test
  void maintenanceAdministratorInstallationNeedsSeparateLocalConsent() throws IOException {
    final TicketGitRepoStorage store = tickets.forBoard(board);
    final Maintenance request = new Maintenance(Maintenance.Scope.ADMINISTRATOR, "");
    final TicketId id = maintenance(store, request);
    final Path source = boards.sourceCheckoutDirectory(board);
    final MaintenanceOperation install =
        new MaintenanceOperation(request.scope(), home.resolve("apache-maven-3.9.11"), "");
    doReturn(install).when(operations).inspect(source, request, false);
    doReturn("Verified installed files").when(operations).execute(source, request, install);
    when(harness.start(any())).thenReturn(completed(PLAN.replace("INSPECT", "INSTALL_MAVEN")));
    run(next(""));
    final TicketInputDbo round = store.input().current(id).orElseThrow();
    final String text = store.inputQuestions().list(id, round.id()).getFirst().question();
    assertThat(text).contains("3.9.11", "https://repo.maven.apache.org/", "Administrator",
        "all users");
    assertThatThrownBy(() -> review(store, id, MaintenanceApproval.Decision.APPROVE, ""))
        .isInstanceOf(IllegalArgumentException.class);
    verify(operations, never()).execute(any(), any(), any());
    final MaintenanceApproval.Review authorized = new MaintenanceApproval.Review(
        round.ticketVersion(), round.id(), MaintenanceApproval.digest(text),
        MaintenanceApproval.Decision.APPROVE, "", false, true);
    approvals.decide(store, id, source, authorized);
    assertThatThrownBy(() -> approvals.decide(store, id, source, authorized))
        .isInstanceOf(TicketOptimisticLockingException.class);
    when(harness.start(any())).thenReturn(confirm(round.originatingExchange().orElseThrow()),
        completed("""
            {"outcome":"verified","evidence":"Confirmed installation."}
            """));
    run(next(""));
    run(next(""));
    verify(operations).execute(source, request, install);
    assertThat(store.metadata(id).status()).isEqualTo(TicketStatus.TEST);
  }

  @Test
  void maintenanceBlocksConflictingWorkersAcrossBoards() throws Exception {
    final TicketGitRepoStorage store = tickets.forBoard(board);
    final TicketId id = maintenance(store, new Maintenance(Maintenance.Scope.READ_ONLY, ""));
    final TicketId other = implementationTicket(tickets.forBoard(secondBoard()));
    final CountDownLatch finish = new CountDownLatch(1);
    when(harness.start(any())).thenAnswer(call -> {
      finish.await(10, TimeUnit.SECONDS);
      return completed(PLAN);
    });
    final TicketWorkers workers = new TicketWorkers(workflow, admission);
    final List<TicketWorkCandidate> candidates = queue.scan(settings.loadScheduling(),
        Instant.now(), key -> false);
    try {
      assertThat(workers.start(candidates.stream().filter(c -> c.ticket().id().equals(id))
          .findFirst().orElseThrow())).isTrue();
      assertThat(workers.start(candidates.stream().filter(c -> c.ticket().id().equals(other))
          .findFirst().orElseThrow())).isFalse();
    } finally {
      finish.countDown();
      workers.beginDrain();
      workers.awaitIdle();
    }
    assertThat(store.input().current(id)).isPresent();
  }

  @Test
  @Tag("native-source")
  void maintenanceRejectsStalePrivilegesAndGenericInterviewAnswers() throws IOException {
    final TicketGitRepoStorage store = tickets.forBoard(board);
    final TicketId id = maintenance(store, new Maintenance(Maintenance.Scope.READ_ONLY, ""));
    when(harness.start(any())).thenReturn(completed(PLAN));
    run(next(""));
    final TicketInputDbo round = store.input().current(id).orElseThrow();
    final String text = store.inputQuestions().list(id, round.id()).getFirst().question();
    final Path source = boards.sourceCheckoutDirectory(board);
    assertThatThrownBy(() -> store.input().answer(id, round.ticketVersion(), round.id(), "APPROVE"))
        .isInstanceOf(TicketOptimisticLockingException.class);
    assertThatThrownBy(() -> approvals.decide(store, id, source, new MaintenanceApproval.Review(
        round.ticketVersion(), round.id(), MaintenanceApproval.digest(text),
        MaintenanceApproval.Decision.APPROVE, "", false, true)))
        .isInstanceOf(IllegalArgumentException.class);
    assertThatThrownBy(() -> approvals.decide(store, id, source, new MaintenanceApproval.Review(
        round.ticketVersion(), round.id(), "stale", MaintenanceApproval.Decision.APPROVE, "",
        false, false))).isInstanceOf(TicketOptimisticLockingException.class);
    assertThat(eligible()).isEmpty();
    review(store, id, MaintenanceApproval.Decision.APPROVE, "");
    when(harness.start(any())).thenReturn(confirm(UUID.randomUUID()));
    run(next(""));
    assertThat(store.metadata(id).ticketSubState())
        .contains(TicketStatus.RUNNING.substate().MAINTENANCE_PLAN);
  }

  @Test
  @Tag("native-filesystem")
  void maintenancePermitSurvivesRestartWithOriginalExpiryAndCannotBeReplayed() throws IOException {
    final TicketGitRepoStorage store = tickets.forBoard(board);
    final TicketId id = maintenance(store, new Maintenance(Maintenance.Scope.READ_ONLY, ""));
    when(harness.start(any())).thenReturn(completed(PLAN));
    run(next(""));
    final Instant before = Instant.now();
    review(store, id, MaintenanceApproval.Decision.APPROVE, "");
    final TicketDbo queued = store.tickets().find(id).orElseThrow();
    final Path source = boards.sourceCheckoutDirectory(board);
    final Instant approved = Instant.now();
    final MaintenanceApproval restarted = new MaintenanceApproval(prompts, operations);
    final TicketGitRepoStorage fresh = reopened();
    final MaintenanceApproval.Permit permit =
        restarted.consume(fresh, fresh.tickets().find(id).orElseThrow(), source).orElseThrow();
    assertThat(permit.expires())
        .isBetween(before.plusSeconds(3600), approved.plusSeconds(3600));
    assertThat(approvals.consume(store, queued, source)).isEmpty();
    final MaintenanceApproval.Permit expired = new MaintenanceApproval.Permit(queued,
        permit.plan(), permit.question(), permit.operation(), before);
    assertThat(approvals.valid(store, expired)).isFalse();
  }

  @Test
  @Tag("native-source")
  void maintenanceCannotUseAnApprovalForChangedTicketText() throws IOException {
    final TicketGitRepoStorage store = tickets.forBoard(board);
    final TicketId id = maintenance(store, new Maintenance(Maintenance.Scope.READ_ONLY, ""));
    when(harness.start(any())).thenReturn(completed(PLAN));
    run(next(""));
    review(store, id, MaintenanceApproval.Decision.APPROVE, "");
    final TicketDbo queued = store.tickets().find(id).orElseThrow();
    final Path source = boards.sourceCheckoutDirectory(board);
    assertThat(approvals.consume(store, queued.toBuilder().text("Changed").build(), source))
        .isEmpty();
    assertThat(approvals.consume(store, queued, source)).isEmpty();
  }

  @Test
  @Tag("native-filesystem")
  void maintenanceRequiresFreshReviewAfterLocalApprovalDamage() throws IOException {
    final TicketGitRepoStorage store = tickets.forBoard(board);
    final TicketId id = maintenance(store, new Maintenance(Maintenance.Scope.READ_ONLY, ""));
    when(harness.start(any())).thenReturn(completed(PLAN));
    run(next(""));
    review(store, id, MaintenanceApproval.Decision.APPROVE, "");
    final Path file = store.checkout().resolveSibling(".maintenance-approvals")
        .resolve(id.value() + ".yml");
    assertThat(file).isRegularFile();
    Files.writeString(file, "ticketId: incomplete");
    run(next(""));
    assertThat(file).doesNotExist();
    assertThat(store.metadata(id).ticketSubState())
        .contains(TicketStatus.RUNNING.substate().MAINTENANCE_PLAN);
    verify(operations, never()).execute(any(), any(), any());
  }

  @Test
  @Tag("native-filesystem")
  void importedApprovalCannotExecuteAndRejectionArchives() throws IOException {
    final TicketGitRepoStorage store = tickets.forBoard(board);
    final TicketId id = maintenance(store, new Maintenance(Maintenance.Scope.READ_ONLY, ""));
    when(harness.start(any())).thenReturn(completed(PLAN));
    run(next(""));
    review(store, id, MaintenanceApproval.Decision.APPROVE, "");
    final TicketWorkCandidate queued = next("");
    final BoardBaseDbo other = secondBoard();
    final TicketGitRepoStorage copy = tickets.forBoard(other);
    final Path relative = Path.of(".canai/tickets").resolve(id.value());
    FileSystemUtils.copyRecursively(store.checkout().resolve(relative),
        copy.checkout().resolve(relative));
    copy.refresh();
    run(new TicketWorkCandidate(other, copy, copy.metadata(id), queued.tier(), queued.cutoff(),
        Instant.MAX));
    assertThat(copy.metadata(id).ticketSubState())
        .contains(TicketStatus.RUNNING.substate().MAINTENANCE_PLAN);
    run(new TicketWorkCandidate(other, copy, copy.metadata(id), queued.tier(), queued.cutoff(),
        Instant.MAX));
    final TicketInputDbo round = copy.input().current(id).orElseThrow();
    final String text = copy.inputQuestions().list(id, round.id()).getFirst().question();
    approvals.decide(copy, id, boards.sourceCheckoutDirectory(other), new MaintenanceApproval.Review(
        round.ticketVersion(), round.id(), MaintenanceApproval.digest(text),
        MaintenanceApproval.Decision.REJECT, "No longer needed", false, false));
    assertThat(copy.metadata(id).status()).isEqualTo(TicketStatus.DONE);
    assertThat(copy.prompts().history(id)).hasSize(2);
    assertThat(approvals.consume(store, store.tickets().find(id).orElseThrow(),
        boards.sourceCheckoutDirectory(board))).isPresent();
  }

  private static TicketId maintenance(TicketGitRepoStorage store, Maintenance request) {
    final TicketDraft draft = new TicketDraft("Inspection", "Inspect the backup",
        TicketPriority.HIGH, true, ENGINE, ENGINE).toBuilder()
        .maintenance(Optional.of(request)).build();
    return store.register(draft, List.of(), List.of("Verified"), List.of(), "Tester", List.of(),
        Optional.empty(), List.of()).id();
  }

  private UUID review(TicketGitRepoStorage store, TicketId id, MaintenanceApproval.Decision choice,
      String feedback) throws IOException {
    final TicketInputDbo round = store.input().current(id).orElseThrow();
    final String text = store.inputQuestions().list(id, round.id()).getFirst().question();
    final MaintenanceApproval.Review review = new MaintenanceApproval.Review(round.ticketVersion(),
        round.id(), MaintenanceApproval.digest(text), choice, feedback,
        text.contains("DELETE_FILE"), false);
    approvals.decide(store, id, boards.sourceCheckoutDirectory(board), review);
    return round.originatingExchange().orElseThrow();
  }

  private static HarnessRun confirm(UUID plan) {
    return completed("""
        {"outcome":"confirmed","planId":"%s"}
        """.formatted(plan));
  }

  @Test
  void failedThenCanceledPrerequisiteNeverReleasesItsDependents() throws IOException {
    final TicketGitRepoStorage store = tickets.forBoard(board);
    when(harness.supportsRepositoryCleanup()).thenReturn(true);
    settings.saveBoardSettings(board, settings.loadActualSettings(board).orElseThrow()
        .toBuilder().suggestedWithdrawTicketEngine(Optional.of(ENGINE)).build());
    final TicketId a = dependent(store, "Foundation", false);
    final TicketId b = dependent(store, "Dependent", true, a);
    when(harness.start(any())).thenReturn(completed("""
        {"outcome":"failed","reason":"Check build","progress":""}
        """), completed(QUESTION), completed("""
        {"outcome":"canceled","summary":"Clean","revertedCommits":[],
         "localBranch":"absent","remoteBranch":"absent"}
        """));
    run(next(""));
    assertThat(eligible()).isEmpty();
    assertThat(dependencies.snapshot(board, store).check(store.metadata(b)).reason())
        .contains(a.value(), "failed");
    store.retryExecution(a, store.metadata(a).version(), store.blocker(a).orElseThrow().reference());
    assertThat(eligible()).containsExactly(a);
    run(next(""));
    store.cancellations().request(a, store.metadata(a).version(),
        store.input().current(a).orElseThrow().id(), "Reviewer");
    assertThat(eligible()).containsExactly(a);
    run(next(""));
    assertThat(store.metadata(a).status()).isEqualTo(TicketStatus.DONE);
    assertThat(eligible()).isEmpty();
    assertThat(dependencies.snapshot(board, store).check(store.metadata(b)).reason())
        .contains("canceled");
    assertThat(store.prompts().history(b)).isEmpty();
    assertThat(store.metadata(b).ready()).isTrue();
  }

  @Test
  void queuedRetrySurvivesMissingCommitBetweenScanAndStart() throws IOException {
    final TicketGitRepoStorage store = tickets.forBoard(board);
    final TicketId a = dependent(store, "Base", true);
    final TicketId b = dependent(store, "Feature", true, a);
    verified(store, a, HEAD);
    when(merges.testing(any(), eq(BASE), eq(SOURCE), eq(HEAD)))
        .thenReturn(Membership.RETAINED);
    when(harness.start(any())).thenReturn(completed("invalid"), completed(QUESTION));
    run(next(""));
    final UUID failed = store.blocker(b).orElseThrow().reference();
    store.retryInvalidReply(b, store.metadata(b).version(), failed);
    final TicketWorkCandidate retry = next("");
    when(merges.testing(any(), eq(BASE), eq(SOURCE), eq(HEAD)))
        .thenReturn(Membership.MISSING);
    run(retry);
    assertThat(store.currentRetry(b).orElseThrow().id()).isEqualTo(failed);
    assertThat(store.leases().current(b)).isEmpty();
    verify(harness, times(1)).start(any());
    when(merges.testing(any(), eq(BASE), eq(SOURCE), eq(HEAD)))
        .thenReturn(Membership.RETAINED);
    run(next(""));
    assertThat(store.input().current(b)).isPresent();
    verify(harness, times(2)).start(any());
  }

  @Test
  void recordsACleanupFailureWithoutInvokingTheHarnessForABoardBranch() throws IOException {
    when(harness.supportsRepositoryCleanup()).thenReturn(true);
    final TicketGitRepoStorage store = tickets.forBoard(board);
    final TicketDbo ticket = store.tickets().saveTicket(create(store, TicketPriority.MEDIUM)
        .toBuilder().status(TicketStatus.RUNNING).ready(false)
        .ticketSubState(Optional.of(TicketStatus.RUNNING.substate().DESIGNING)).build());
    settings.saveBoardSettings(board, BoardSettingsDbo.builder()
        .testingBranch(Optional.of(TicketBranchName.NAMESPACE + ticket.id().value()))
        .suggestedWithdrawTicketEngine(Optional.of(ENGINE)).build());
    final TicketInputDbo round = store.input().request(ticket.id(), ticket.version(), "Which?");
    store.cancellations().request(ticket.id(), ticket.version(), round.id(), "Reviewer");

    run(next(""));

    verify(harness, never()).start(any());
    assertThat(store.cancellations().current(ticket.id())).get().satisfies(job -> {
      assertThat(job.state()).isEqualTo(State.FAILED);
      assertThat(job.exchange()).isPresent();
      assertThat(job.explanation()).contains("The ticket branch matches a board branch");
      assertThat(store.prompts().diagnostic(ticket.id(), job.exchange().orElseThrow())
          .orElseThrow().code()).isEqualTo("CLEANUP_SCOPE_UNSAFE");
    });
    assertThat(store.metadata(ticket.id()).status()).isEqualTo(TicketStatus.RUNNING);
  }

  @Test
  void missingBranchesKeepReadyTicketsQueuedEvenIfSettingsChangeAfterScanning()
      throws IOException {
    final TicketGitRepoStorage store = tickets.forBoard(board);
    final TicketDbo ticket = create(store, TicketPriority.HIGH);
    final TicketWorkCandidate candidate = next("");
    settings.saveBoardSettings(board, BoardSettingsDbo.builder().build());
    run(candidate);
    assertThat(readiness.problems(board)).singleElement().asString().contains("testing");
    assertThat(queue.scan(settings.loadScheduling(), Instant.now(), key -> false)).isEmpty();
    verify(sync, never()).refresh(any(), any(), any());
    verify(harness, never()).start(any());
    assertThat(store.metadata(ticket.id())).isEqualTo(ticket.metadata());
    assertThat(store.prompts().history(ticket.id())).isEmpty();
  }

  @Test
  void remoteFailuresPauseOnlyThisBoardUntilRecheckedBeforeAnyAgentCall() throws IOException {
    final TicketGitRepoStorage store = tickets.forBoard(board);
    final TicketDbo ticket = create(store, TicketPriority.HIGH);
    when(sync.refresh(any(), any(), anyString()))
        .thenReturn(new Heads(Optional.empty()))
        .thenThrow(new GitCheckoutException("sensitive details"))
        .thenReturn(new Heads(Optional.of(BASE)));
    run(next(""));
    assertThat(readiness.problems(board)).singleElement().asString().contains("test", "not found");
    assertThat(readiness.canAttempt(board, Instant.now())).isFalse();
    assertThat(readiness.canAttempt(board, Instant.now().plusSeconds(61))).isTrue();
    final TicketDbo other = create(tickets.forBoard(secondBoard()), TicketPriority.LOW);
    assertThat(next("").ticket().id()).isEqualTo(other.id());
    assertThat(readiness.refresh(board)).isEmpty();
    assertThat(readiness.problems(board)).singleElement().asString()
        .contains("access").doesNotContain("sensitive");
    assertThat(store.metadata(ticket.id())).isEqualTo(ticket.metadata());
    assertThat(store.prompts().history(ticket.id())).isEmpty();
    verify(harness, never()).start(any());
    assertThat(readiness.refresh(board)).isPresent();
    assertThat(readiness.problems(board)).isEmpty();
    when(harness.start(any())).thenReturn(completed(QUESTION));
    run(next(""));
    assertThat(store.input().current(ticket.id())).isPresent();
    verify(sync, times(4)).refresh(any(), any(), eq("test"));
    verify(harness).start(any());
  }

  @ParameterizedTest
  @ValueSource(booleans = {true, false})
  void resolvesEachQuestionToItsOwnInvocationAfterEditsFollowupAndArchive(boolean typed)
      throws IOException {
    if (typed) {
      legacyPublishingContracts();
    }
    final String questionsJson = typed ? """
        {"question":"Which region?","type":"TEXT","options":["Europe","Asia"]},"Why?"
        """ : "\"Which region?\",\"Why?\"";
    final TicketGitRepoStorage store = tickets.forBoard(board);
    final TicketId id = implementationTicket(store);
    final List<UUID> threads = List.of(UUID.randomUUID(), UUID.randomUUID());
    final List<HarnessRequest> sent = new ArrayList<>();
    when(harness.start(any())).thenAnswer(call -> {
      sent.add(call.getArgument(0));
      return completed(QUESTION.replace("\"Which region?\"", questionsJson),
          Optional.of(threads.get(sent.size() - 1)));
    });
    run(next(""));
    final TicketInputDbo first = store.input().current(id).orElseThrow();
    final List<TicketInputQuestionDbo> questions = store.inputQuestions().list(id, first.id());
    for (final TicketInputQuestionDbo question : questions) {
      store.input().saveAnswer(id, first.ticketVersion(), first.id(),
          new Answer(question.id(), "Initial answer", "Tester", List.of()));
    }
    store.input().saveAnswer(id, store.metadata(id).version(), first.id(),
        new Answer(questions.getFirst().id(), "Europe", "Tester", List.of()));
    run(next(""));
    assertThat(sent).hasSize(2).allMatch(request -> request.thread().isEmpty());
    assertThat(sent.getLast().prompt()).contains("Europe", "Found the settings.")
        .doesNotContain(threads.getFirst().toString());
    if (typed) {
      assertThat(sent.getLast().prompt()).contains("Asia");
    }
    final TicketDbo archived = store.tickets().saveTicket(store.tickets().find(id).orElseThrow()
        .toBuilder().status(TicketStatus.DONE).ticketSubState(Optional.empty()).build());
    final TicketGitRepoStorage opened = reopened();
    final List<TicketInputDbo> rounds = opened.input().history(id);
    final List<TicketPromptExchange> history = opened.prompts().history(id);
    assertThat(rounds).hasSize(2);
    final TicketConversationLookup lookup = conversations();
    for (int i = 0; i < rounds.size(); i++) {
      final TicketInputDbo round = rounds.get(i);
      final TicketPromptExchange exchange = history.get(i);
      assertThat(round.originatingExchange()).contains(exchange.request().id());
      assertThat(exchange.response().orElseThrow().sessionId()).contains(threads.get(i).toString());
      final Origin expected = new Origin(board.id(), exchange.request(),
          Optional.of(threads.get(i)));
      for (final TicketInputQuestionDbo question : opened.inputQuestions().list(id, round.id())) {
        assertThat(lookup.forQuestion(board, id, round.id(), question.id())).contains(expected);
      }
    }
    assertThat(lookup.forQuestion(board, id, rounds.getLast().id(), questions.getFirst().id()))
        .isEmpty();
    opened.tickets().saveTicket(archived.toBuilder().status(TicketStatus.TODO).build());
    assertThat(conversations().forBlocker(board, id, new TicketBlocker(Kind.INTERVIEW, first.id()))
        .flatMap(Origin::threadId)).contains(threads.getFirst());
  }

  @Test
  void savesTheQuestionAndSessionEvenWhenLocalOwnershipCannotBeWritten() throws IOException {
    final TicketGitRepoStorage store = tickets.forBoard(board);
    final TicketId id = implementationTicket(store);
    final UUID thread = UUID.randomUUID();
    Files.createFile(runtime.path().resolve("ticket-sessions"));
    when(harness.start(any())).thenReturn(completed(QUESTION, Optional.of(thread)));
    run(next(""));
    final TicketInputDbo round = store.input().current(id).orElseThrow();
    final UUID exchange = round.originatingExchange().orElseThrow();
    assertThat(reopened().promptResponses().find(id, exchange).orElseThrow().sessionId())
        .contains(thread.toString());
    final TicketBlocker blocker = store.blocker(id).orElseThrow();
    final Origin origin = conversations().forBlocker(board, id, blocker).orElseThrow();
    assertThat(origin.request().id()).isEqualTo(exchange);
    assertThat(origin.threadId()).isEmpty();
  }

  @Test
  void claimsBeforeRefreshingAndSeparatesWorkerTimeFromPreparation() throws Exception {
    final TicketGitRepoStorage store = tickets.forBoard(board);
    final TicketId id = implementationTicket(store);
    final TicketWorkCandidate candidate = next("");
    final List<TicketTimeDbo> atFetch = new ArrayList<>();
    when(sync.refresh(any(), any(), anyString())).thenAnswer(call -> {
      atFetch.add(store.timeLog().history(id).getLast());
      return new Heads(Optional.of(BASE));
    });
    when(harness.start(any())).thenReturn(completed(QUESTION));
    final TicketWorkers workers = new TicketWorkers(workflow, admission);
    try {
      assertThat(workers.start(candidate)).isTrue();
    } finally {
      workers.beginDrain();
      workers.awaitIdle();
    }
    assertThat(store.timeLog().history(id).getFirst().phase()).isEqualTo(TicketTimeDbo.Phase.READY);
    assertThat(atFetch.getFirst().phase()).isEqualTo(TicketTimeDbo.Phase.WORKING);
    final Preparation timing = store.preparations().list(id).getFirst().timing();
    assertThat(timing.milliseconds()).containsKeys(Preparation.Phase.SCHEDULING,
        Preparation.Phase.FETCH, Preparation.Phase.WORKSPACE, Preparation.Phase.CHECKOUT,
        Preparation.Phase.PROMPT, Preparation.Phase.INVOCATION, Preparation.Phase.LAUNCH);
    assertThat(timing.mode()).isEqualTo(Preparation.Mode.FRESH);
  }

  @Test
  void failedRefreshKeepsClaimTimingAndFreshRetryGetsIndependentClock() throws Exception {
    final TicketGitRepoStorage store = tickets.forBoard(board);
    final TicketId id = implementationTicket(store);
    final TicketWorkCandidate candidate = next("");
    when(sync.refresh(any(), any(), anyString()))
        .thenReturn(new Heads(Optional.empty()))
        .thenReturn(new Heads(Optional.of(BASE)));
    final TicketWorkers workers = new TicketWorkers(workflow, admission);
    try {
      assertThat(workers.start(candidate)).isTrue();
    } finally {
      workers.beginDrain();
      workers.awaitIdle();
    }
    assertThat(store.preparations().list(id)).singleElement().satisfies(item ->
        assertThat(item.timing().milliseconds()).containsKey(Preparation.Phase.FETCH)
            .doesNotContainKey(Preparation.Phase.INVOCATION));
    when(harness.start(any())).thenReturn(completed(QUESTION));
    run(candidate);
    assertThat(store.preparations().list(id)).hasSize(2);
  }

  @Test
  void skipsDesignAndResumesImplementationAfterInput() throws IOException {
    final TicketGitRepoStorage store = tickets.forBoard(board);
    final EngineChoice missing = new EngineChoice("missing", null, null);
    final TicketDraft draft = new TicketDraft("Export", "", TicketPriority.MEDIUM, false,
        missing, ENGINE).toBuilder().skipDesign(true).build();
    final TicketDbo ticket = store.tickets().createTicket(draft);
    final TicketId id = ticket.id();
    assertThat(queue.scan(settings.loadScheduling(), Instant.now(), key -> false)).isEmpty();
    store.tickets().saveTicket(ticket.toBuilder().ready(true).build());
    final List<HarnessRequest> sent = new ArrayList<>();
    final UUID thread = UUID.randomUUID();
    when(harness.start(any())).thenAnswer(call -> {
      sent.add(call.getArgument(0));
      return switch (sent.size()) {
        case 1 -> completed(InterviewReplyFixture.REPLY, Optional.of(thread));
        case 2 -> completed(IMPLEMENT);
        case 3 -> completed(MERGED);
        default -> throw new AssertionError("Unexpected harness attempt");
      };
    });

    run(next(""));
    verify(git).open(any(), any(), anyString(), eq(BASE), eq(true), any());
    assertThat(store.metadata(id).ready()).isFalse();
    assertThat(store.metadata(id).ticketSubState())
        .contains(TicketStatus.RUNNING.substate().IMPLEMENTING);
    final TicketInputDbo round = store.input().current(id).orElseThrow();
    final TicketPromptExchange exchange = store.prompts().history(id).getFirst();
    assertThat(round.originatingExchange()).contains(exchange.request().id());
    assertThat(round.sourceRevision()).contains(BASE);
    assertThat(exchange.response().orElseThrow().sessionId()).contains(thread.toString());
    final List<TicketInputQuestionDbo> questions = store.inputQuestions().list(id, round.id());
    assertThat(questions).hasSize(3).allMatch(question -> question.answer().isEmpty());
    assertThat(questions.getFirst().question()).contains("**Recommendation** CSV");
    assertThat(questions.get(1).question()).contains("**Recommendation** Finance");
    assertThat(questions.getLast().question()).contains("preferred reading density")
        .doesNotContain("Recommendation");
    assertThat(queue.scan(settings.loadScheduling(), Instant.now(), key -> false)).isEmpty();
    store.input().saveAnswer(id, round.ticketVersion(), round.id(),
        new Answer(questions.getFirst().id(), "JSON", "Keep nested records", "Reviewer",
            List.of()));
    assertThat(store.metadata(id).ready()).isFalse();
    store.input().saveAnswer(id, round.ticketVersion(), round.id(),
        new Answer(questions.get(1).id(), "Finance only", "Reviewer", List.of()));
    assertThat(queue.scan(settings.loadScheduling(), Instant.now(), key -> false)).isEmpty();
    assertThat(sent).hasSize(1);
    store.input().saveAnswer(id, round.ticketVersion(), round.id(),
        new Answer(questions.getLast().id(), "Compact", "Reviewer", List.of()));
    assertThat(store.metadata(id).ready()).isTrue();
    run(next(""));

    assertThat(sent.getFirst().prompt()).contains("designDocument: null", "ticket context",
        "testingBranch: `test`", BASE).doesNotContain(DEPLOYMENT);
    assertThat(store.preparations().list(id)).extracting(item -> item.timing().mode())
        .contains(Preparation.Mode.FRESH, Preparation.Mode.RESUMED);
    assertThat(sent.get(1).prompt()).contains("designDocument: null", "ticket context",
        "JSON", "Keep nested records", "Finance only", "Compact", "Found the settings.");
    assertThat(store.prompts().history(id)).extracting(TicketPromptExchange::request)
        .extracting(TicketPromptExchange.Request::type)
        .containsExactly(PromptType.IMPLEMENTATION, PromptType.IMPLEMENTATION_RESUME,
            PromptType.MERGE);
    assertThat(store.design().getDesignDocument(id)).isEmpty();
    assertThat(store.metadata(id).status()).isSameAs(TicketStatus.TEST);
    verify(hooks, never()).run(any(), eq(TicketHook.BEGIN_DESIGN), anyLong(), any(), any());
    verify(hooks, never()).run(any(), eq(TicketHook.END_DESIGN), anyLong(), any(), any());
    verify(hooks, times(2)).run(any(), eq(TicketHook.BEGIN_IMPLEMENTATION), anyLong(),
        any(), any());
    verify(hooks).run(any(), eq(TicketHook.END_IMPLEMENTATION), anyLong(), any(), any());
  }

  @Test
  void waitsForTheHarnessOfTheFirstStep() throws IOException {
    final TicketGitRepoStorage store = tickets.forBoard(board);
    final EngineChoice missing = new EngineChoice("missing", null, null);
    store.tickets().createTicket(new TicketDraft("Region", "", TicketPriority.MEDIUM, true,
        ENGINE, missing).toBuilder().skipDesign(true).build());
    store.tickets().createTicket(new TicketDraft("Region", "", TicketPriority.MEDIUM, true,
        missing, ENGINE));
    assertThat(queue.scan(settings.loadScheduling(), Instant.now(), key -> false)).isEmpty();
  }

  @Test
  void skipsDesignAndChecksOnlyTheImplementationHarnessBeforeStarting() throws IOException {
    final TicketGitRepoStorage store = tickets.forBoard(board);
    final EngineChoice missing = new EngineChoice("missing", null, null);
    final TicketDraft draft = TicketDraft.builder().title("Use a region").text("")
        .branchSuffix("").priority(TicketPriority.MEDIUM).ready(true).skipDesign(true)
        .designEngine(ENGINE).implementationEngine(missing).build();
    store.tickets().createTicket(draft);
    assertThat(queue.scan(settings.loadScheduling(), Instant.now(), key -> false)).isEmpty();

    final TicketId id = store.tickets().createTicket(draft.toBuilder()
        .designEngine(missing).implementationEngine(ENGINE).build()).id();
    when(harness.start(any())).thenReturn(completed(IMPLEMENT), completed(MERGED));
    run(next(""));

    verify(git).open(any(), any(), anyString(), eq(BASE), eq(true), any());
    assertThat(store.history().transitions(id).get(1).step())
        .contains(TicketStatus.RUNNING.substate().IMPLEMENTING);
    assertThat(store.prompts().history(id)).extracting(TicketPromptExchange::request)
        .extracting(TicketPromptExchange.Request::type)
        .containsExactly(PromptType.IMPLEMENTATION, PromptType.MERGE);
    assertThat(store.design().getDesignDocument(id)).isEmpty();
    assertThat(store.metadata(id).status()).isSameAs(TicketStatus.TEST);
  }

  @ParameterizedTest
  @EnumSource(TicketStageHooks.Outcome.class)
  void onlySuccessfulManualTestHooksRecordTheVerifiedPublication(TicketStageHooks.Outcome outcome)
      throws Exception {
    final TicketGitRepoStorage store = tickets.forBoard(board);
    final TicketId id = create(store, TicketPriority.MEDIUM).id();
    when(harness.start(any())).thenReturn(completed(DESIGN), completed(IMPLEMENT),
        completed(MERGED));
    final GitWorkspaceCleanup removal = mock(GitWorkspaceCleanup.class);
    final TicketWorkspaceCleanup cleanup =
        new TicketWorkspaceCleanup(runtime, boards, Optional.empty(), admission, removal,
            new WorkspacePools(runtime, settings, trust));
    doAnswer(call -> {
      assertThat(store.tested(id, 1)).isPresent();
      cleanup.scan(board, store);
      verify(removal, never()).retire(any(), any(), any(), any());
      assertThat(TicketWorkspace.directory(runtime, board, id)).isDirectory();
      return outcome;
    }).when(hooks).run(any(), eq(TicketHook.BEGIN_MANUAL_TEST), anyLong(), any(), any());

    run(next(""));
    final TicketWorkers workers = new TicketWorkers(workflow, admission, Optional.empty(),
        event -> cleanup.finished((TicketWorkerFinished) event));
    try {
      assertThat(workers.start(next(""))).isTrue();
    } finally {
      workers.beginDrain();
      workers.awaitIdle();
    }

    assertThat(store.metadata(id).status()).isEqualTo(TicketStatus.TEST);
    verify(hooks).run(any(), eq(TicketHook.BEGIN_MANUAL_TEST), eq(store.metadata(id).version()),
        any(), argThat(work -> work.targetRef().equals(Optional.of(HEAD))));
    verify(deployments).merged(board, "test", HEAD);
    verify(successes, times(outcome == TicketStageHooks.Outcome.SUCCEEDED ? 1 : 0))
        .record(board, "test", HEAD);
    assertThat(store.leases().current(id)).isEmpty();
    verify(removal).retire(any(), any(), argThat(items -> items.getLast().result().equals(HEAD)),
        any());
  }

  @Test
  void consumesReadyPausesForInputAndHandsOffAnUnreadyManualTest() throws IOException {
    final TicketGitRepoStorage store = tickets.forBoard(board);
    final TicketDbo ticket = create(store, TicketPriority.MEDIUM);
    final TicketId id = ticket.id();
    final List<HarnessRequest> sent = new ArrayList<>();
    when(harness.start(any())).thenAnswer(call -> {
      assertThat(store.metadata(id).ready()).isFalse();
      final HarnessRequest request = call.getArgument(0);
      sent.add(request);
      return completed(switch (sent.size()) {
        case 1 -> QUESTION;
        case 2 -> DESIGN;
        case 3 -> IMPLEMENT;
        case 4 -> MERGED;
        default -> throw new AssertionError("Unexpected harness attempt");
      });
    });

    run(next(""));
    final TicketInputDbo round = store.input().current(id).orElseThrow();
    assertThat(store.leases().current(id)).isEmpty();
    assertThat(queue.scan(settings.loadScheduling(), Instant.now(), key -> false)).isEmpty();
    store.input().answer(id, round.ticketVersion(), round.id(), "Europe");
    when(sync.refresh(any(), any(), anyString()))
        .thenReturn(new Heads(Optional.of(HEAD)));
    assertThat(store.metadata(id).ready()).isTrue();
    run(next(""));

    assertThat(store.metadata(id).ready()).isTrue();
    assertThat(store.leases().current(id)).isEmpty();
    run(next(""));

    assertThat(sent).extracting(HarnessRequest::access)
        .containsExactly(Access.READ_ONLY, Access.READ_ONLY, Access.WORKSPACE_WRITE,
            Access.WORKSPACE_WRITE);
    assertThat(sent.subList(0, 3)).extracting(HarnessRequest::workspace)
        .containsOnly(sent.getFirst().workspace());
    assertThat(sent.getFirst().workspace()).isNotEqualTo(boards.checkoutDirectory(board));
    assertThat(sent.getFirst().prompt()).contains(BASE, "boardCheckout", "testingBranch: `test`")
        .doesNotContain(DEPLOYMENT);
    assertThat(sent.get(1).prompt()).contains("Europe", "Found the settings.", BASE);
    assertThat(sent.get(2).prompt()).contains(BASE).doesNotContain(HEAD, DEPLOYMENT);
    verify(git).open(any(), any(), anyString(), eq(BASE), eq(true), any());
    verify(git, times(2)).open(any(), any(), anyString(), eq(HEAD), eq(false), any());
    assertThat(sent.get(2).prompt()).contains("Use the selected region.");
    assertThat(store.prompts().history(id)).extracting(TicketPromptExchange::request)
        .extracting(TicketPromptExchange.Request::type)
        .containsExactly(PromptType.DESIGN, PromptType.DESIGN, PromptType.IMPLEMENTATION,
            PromptType.MERGE);
    verify(merges).publish(any(), any(), any(), eq(HEAD));
    assertThat(store.design().getDesignDocument(id)).contains("Use the selected region.");
    assertThat(store.metadata(id).status()).isSameAs(TicketStatus.TEST);
    assertThat(store.metadata(id).ready()).isFalse();
    assertThat(store.metadata(id).responseVersion()).isOne();
    verify(git).publish(eq(boards.checkoutDirectory(board)), any(), anyString());
  }

  @Test
  void unresolvedSubmissionHoldsOnlyItsOwnTicket() throws Exception {
    final TicketGitRepoStorage store = tickets.forBoard(board);
    final TicketDbo running = store.tickets().saveTicket(create(store, TicketPriority.HIGH)
        .toBuilder().status(TicketStatus.RUNNING)
        .ticketSubState(Optional.of(TicketStatus.RUNNING.substate().DESIGNING))
        .ready(false).build());
    final TicketLeaseDbo lease = store.leases().claim(running.metadata(), UUID.randomUUID(),
        Instant.now()).orElseThrow();
    final UUID unknown = UUID.randomUUID();
    store.leases().reserve(lease, new TicketLeaseDbo.AgentRun(unknown, running.version(),
        60000, Optional.empty(), Optional.empty()));
    final TicketId next = create(store, TicketPriority.EMERGENCY).id();
    final StartupChecks startup = mock(StartupChecks.class);
    when(startup.ready()).thenReturn(true);
    final AgentFixture service = new AgentFixture(home.resolve("unknown-service"), harness);
    final AgentClient client = service.connect(admission, settings);
    when(harness.start(any())).thenReturn(completed(QUESTION));
    final BoardTicketEngine engine = new BoardTicketEngine(startup, settings, queue, workflow,
        admission, Optional.empty(), Optional.of(client));
    try {
      engine.poll();
      new WorkDrain(Optional.of(engine), admission, runs, List.of()).prepareStop();
      assertThat(store.prompts().history(next)).hasSize(1);
      assertThat(store.leases().current(running.id()).orElseThrow().agent().orElseThrow()
          .exchange()).isEqualTo(unknown);
      assertThat(store.promptResponses().find(running.id(), unknown)).isEmpty();
      verify(harness).start(any());
    } finally {
      engine.stop();
    }
  }

  @Test
  void takesOverOnlyAfterExpiryAndReusesASavedDesign() throws IOException {
    final TicketGitRepoStorage store = tickets.forBoard(board);
    final TicketDbo running = store.tickets().saveTicket(create(store, TicketPriority.LOW)
        .toBuilder().status(TicketStatus.RUNNING)
        .ticketSubState(Optional.of(TicketStatus.RUNNING.substate().DESIGNING)).ready(false).build());
    final TicketLeaseDbo previous = store.leases()
        .claim(running.metadata(), UUID.randomUUID(), Instant.now()).orElseThrow();
    final RenderedPrompt prompt = prompts.forBoard(board).render(PromptType.DESIGN,
        new PromptInput.Saved(running.id()));
    final TicketPromptRequestDbo request =
        store.startWork(running.id(), running.version(), ENGINE, prompt);
    new TicketExecution(board, store, previous).record(new TicketPromptResponseDbo(
        request.ticketId(), request.id(), true, DESIGN, request.timestamp(), Optional.empty(),
        Optional.empty(), Optional.empty()));
    final TicketDbo emergency = create(store, TicketPriority.EMERGENCY);
    assertThat(next("").ticket().id()).isEqualTo(emergency.id());
    when(harness.start(any())).thenAnswer(call -> {
      final HarnessRequest invocation = call.getArgument(0);
      assertThat(invocation.access()).isEqualTo(Access.WORKSPACE_WRITE);
      return completed(invocation.prompt().contains(SOURCE) ? MERGED : IMPLEMENT);
    });
    final TicketWorkCandidate expired = TicketWorkOrder.next(queue.scan(settings.loadScheduling(),
        Instant.now().plusSeconds(301), key -> false), "").orElseThrow();
    assertThat(expired.tier()).isEqualTo(Tier.RECOVERY);
    assertThat(expired.ticket().id()).isEqualTo(running.id());
    run(expired);
    final TicketWorkCandidate implementation = queue.scan(settings.loadScheduling(), Instant.now(),
        key -> false).stream().filter(item -> item.ticket().id().equals(running.id()))
        .findFirst().orElseThrow();
    assertThat(implementation.ticket().ticketSubState())
        .contains(TicketStatus.RUNNING.substate().IMPLEMENTING);
    run(implementation);

    assertThat(store.metadata(running.id()).status()).isSameAs(TicketStatus.TEST);
    assertThat(store.prompts().history(running.id())).hasSize(3);
    assertThatThrownBy(() -> store.leases().check(previous))
        .isInstanceOf(TicketOptimisticLockingException.class);
  }

  @ParameterizedTest
  @ValueSource(booleans = {false, true})
  void failedGoalsPauseUntilRevisionSpecificConfirmation(boolean followup) throws IOException {
    legacyPublishingContracts();
    settings.saveBoardSettings(board, settings.boardOverrides(board).toBuilder()
        .suggestedMergeEngine(Optional.of(new EngineChoice("codex", new AIModel("revert"),
            AIEffort.LOW))).build());
    final TicketGitRepoStorage store = tickets.forBoard(board);
    final TicketId id = aiTicket(store, followup);
    final UUID goal = store.goals().add(id, 0, "Reviewer", "Verify region").id();
    when(harness.start(any())).thenAnswer(call -> {
      final HarnessRequest request = call.getArgument(0);
      final UUID exchange = UUID.fromString(request.runDirectory().getFileName().toString());
      assertThat(refresh(exchange)).startsWith("READY");
      final JsonNode failed = AgentJson.decode(failedGoal(goal), JsonNode.class)
          .at("/goalResults/0");
      assertThat(testing.invoke(board, exchange, Optional.of(SOURCE), Optional.of(BASE),
          List.of(), List.of(failed)).orElseThrow()).startsWith("REVIEW_REQUIRED");
      return completed(reviewed(failedGoal(goal), SOURCE, BASE));
    }).thenAnswer(call -> {
      final HarnessRequest request = call.getArgument(0);
      assertThat(request.choice()).isEqualTo(ENGINE);
      assertThat(request.prompt()).contains("invalidatedGoals", "Reset cache");
      return completed(mergedGoals(""));
    });
    run(next(""));
    verify(merges, never()).publish(any(), any(), any(), any());
    verify(merges, never()).integrated(any(), any());
    assertThat(store.tested(id, 1)).isEmpty();
    final AiTestReview review = review(store, id, "");
    assertThat(store.prompts().history(id)).hasSize(1);
    assertThat(store.metadata(id).ready()).isFalse();
    assertThat(store.blocker(id).orElseThrow().kind()).isEqualTo(TicketBlocker.Kind.AI_TESTS);
    assertThat(store.display().aiTests().history(id).getFirst().comment()).contains("Reset cache");
    assertThat(queue.scan(settings.loadScheduling(), Instant.now(), key -> false)).isEmpty();
    assertThatThrownBy(() -> store.confirmManualTest(id, review, false))
        .isInstanceOf(IllegalArgumentException.class);
    final AiTestReview stale = new AiTestReview(review.version(), review.childrenRevision(),
        review.exchange(), HEAD, "Reviewer", "");
    assertThatThrownBy(() -> store.confirmManualTest(id, stale, true))
        .isInstanceOf(TicketOptimisticLockingException.class);
    store.confirmManualTest(id, review, true);
    assertThatThrownBy(() -> store.confirmManualTest(id, review, true))
        .isInstanceOf(TicketOptimisticLockingException.class);
    run(next(""));
    assertThat(store.metadata(id).status()).isSameAs(TicketStatus.TEST);
    assertThat(store.aiTests().decisions(id).getFirst().source()).isEqualTo(SOURCE);
    verify(merges).publish(any(), any(), any(), eq(HEAD));
    assertThat(store.aiTests().current(store.metadata(id))).hasSize(1);
    assertThat(ManualTestReadiness.check(store, store.metadata(id)))
        .isEqualTo(ManualTestReadiness.INCOMPLETE);
  }

  @ParameterizedTest
  @ValueSource(strings = {"missing", "invalid", "stale"})
  void goalPublicationRequiresCompleteEvidenceForTheReadyPair(String scenario) throws IOException {
    legacyPublishingContracts();
    final TicketGitRepoStorage store = tickets.forBoard(board);
    final TicketId id = aiTicket(store);
    final UUID goal = store.goals().add(id, 0, "Reviewer", "Verify region").id();
    when(harness.start(any())).thenAnswer(call -> {
      final HarnessRequest request = call.getArgument(0);
      final UUID exchange = UUID.fromString(request.runDirectory().getFileName().toString());
      assertThat(refresh(exchange)).startsWith("READY");
      final String result = """
          {"goalId":"%s","verdict":"PASSED","comment":"Opened settings","observed":"Oslo"}
          """.formatted(goal);
      return completed(switch (scenario) {
        case "missing" -> reviewed(EMPTY, SOURCE, BASE);
        case "invalid" -> reviewed(withGoals(result.replace("Oslo", "")), SOURCE, BASE);
        default -> reviewed(withGoals(result), SOURCE, DEPLOYMENT);
      });
    });
    run(next(""));
    assertThat(store.blocker(id)).isPresent();
    assertThat(store.aiTests().history(id)).isEmpty();
    verify(merges, never()).publish(any(), any(), any(), any());
  }

  @ParameterizedTest
  @ValueSource(booleans = {true, false})
  void goalPublicationReconcilesLostAcknowledgementOrReassessesAdvancedTesting(boolean lost)
      throws IOException {
    legacyPublishingContracts();
    final TicketGitRepoStorage store = tickets.forBoard(board);
    final TicketId id = aiTicket(store);
    final UUID goal = store.goals().add(id, 0, "Reviewer", "Verify region").id();
    final String passed = """
        {"goalId":"%s","verdict":"PASSED","comment":"Opened settings","observed":"Oslo"}
        """.formatted(goal);
    final AtomicInteger turns = new AtomicInteger();
    when(merges.fetch(any(), any(), eq("test"))).thenReturn(BASE, lost ? HEAD : DEPLOYMENT);
    when(merges.includes(any(), eq(SOURCE), eq(DEPLOYMENT))).thenReturn(true);
    doAnswer(call -> {
      assertThat(reopened().aiTests().history(id)).singleElement()
          .satisfies(test -> assertThat(test.comment()).contains("Oslo"));
      throw lost ? GitFailure.PUBLICATION_UNCONFIRMED.mismatch(HEAD, null)
          : GitFailure.TARGET_CHANGED.mismatch(BASE, DEPLOYMENT);
    }).doNothing().when(merges).publish(any(), any(), any(), any());
    when(harness.start(any())).thenAnswer(call -> {
      final HarnessRequest request = call.getArgument(0);
      final UUID exchange = UUID.fromString(request.runDirectory().getFileName().toString());
      final boolean first = turns.incrementAndGet() == 1;
      final String target = first ? BASE : DEPLOYMENT;
      if (!first) {
        assertThat(request.prompt()).contains("Fetch testing", "Oslo", "Recheck affected");
      }
      assertThat(refresh(exchange)).isEqualTo("READY source=" + SOURCE + " target=" + target);
      return completed(reviewed(withGoals(first ? passed : passed.replace("Oslo", "Bergen")),
          SOURCE, target));
    });
    run(next(""));
    if (!lost) {
      assertThat(store.tested(id, 1)).isEmpty();
      assertThat(store.metadata(id).ready()).isTrue();
      run(next(""));
    }
    assertThat(turns.get()).isEqualTo(lost ? 1 : 2);
    assertThat(store.metadata(id).status()).isEqualTo(TicketStatus.TEST);
    assertThat(store.aiTests().history(id)).hasSize(turns.get());
    assertThat(store.aiTests().current(store.metadata(id))).singleElement()
        .satisfies(test -> assertThat(test.comment()).contains(lost ? "Oslo" : "Bergen"));
    verify(merges, times(turns.get())).publish(any(), any(), any(), any());
    verify(merges).confirm(any(), any(), any(), eq(HEAD));
  }

  @Test
  void replaysSavedGoalEvidenceOnceAfterAnInterruptedHandoff() throws IOException {
    legacyPublishingContracts();
    final TicketGitRepoStorage store = tickets.forBoard(board);
    final TicketId id = aiTicket(store);
    final UUID goal = store.goals().add(id, 0, "Reviewer", "Verify region").id();
    final String passed = """
        {"goalId":"%s","verdict":"PASSED","comment":"Opened settings","observed":"Oslo"}
        """.formatted(goal);
    when(harness.start(any())).thenAnswer(call -> publishGoals(call.getArgument(0), passed));
    doThrow(new AgentException("Worker stopped")).doCallRealMethod().when(hooks)
        .run(any(), eq(TicketHook.END_IMPLEMENTATION), anyLong(), any(), any());
    assertThatThrownBy(() -> run(next(""))).isInstanceOf(AgentException.class)
        .hasMessage("Worker stopped");
    final TicketGitRepoStorage saved = reopened();
    assertThat(saved.aiTests().history(id)).hasSize(1);
    assertThat(saved.tested(id, 1)).isEmpty();
    final TicketWorkCandidate recovery = TicketWorkOrder.next(queue.scan(settings.loadScheduling(),
        Instant.now().plusSeconds(301), key -> false), "").orElseThrow();
    assertThat(recovery.tier()).isEqualTo(Tier.RECOVERY);
    run(new TicketWorkCandidate(board, saved, saved.metadata(id), recovery.tier(),
        recovery.cutoff(), recovery.heartbeat()));
    assertThat(saved.metadata(id).responseVersion()).isOne();
    assertThat(saved.aiTests().history(id)).hasSize(1);
    assertThat(saved.aiTests().current(saved.metadata(id))).hasSize(1);
    assertThat(saved.tested(id, 1).orElseThrow().verified()).contains(HEAD);
    verify(harness).start(any());
    verify(hooks).run(any(), eq(TicketHook.BEGIN_IMPLEMENTATION), anyLong(), any(), any());
    verify(git).verifyImplementation(any(), any());
    verify(git).pending(any());
    verify(merges).publish(any(), any(), any(), eq(HEAD));
    verify(merges).confirm(any(), any(), any(), eq(HEAD));
    verify(hooks).run(any(), eq(TicketHook.BEGIN_MANUAL_TEST), anyLong(), any(), any());
  }

  @Test
  void cancellationAfterFailedGoalsNeedsNoAgentAndKeepsEvidence() throws IOException {
    final TicketGitRepoStorage store = tickets.forBoard(board);
    final TicketId id = aiTicket(store);
    final UUID goal = store.goals().add(id, 0, "Reviewer", "Verify region").id();
    when(harness.start(any())).thenAnswer(call -> failedReview(call.getArgument(0), goal, SOURCE));
    doThrow(new IOException("Workspace busy")).when(cleanupWorkspaces).discard(any(), any());
    run(next(""));
    final AiTestReview review = review(store, id, "Drop the region change");
    store.cancellations().request(id, review.version(), review.exchange(), review.user(),
        review.comment());
    assertThat(store.cancellations().current(id).orElseThrow().state()).isEqualTo(State.QUEUED);
    assertThat(store.metadata(id).status()).isEqualTo(TicketStatus.RUNNING);
    run(next(""));
    final TicketGitRepoStorage saved = reopened();
    assertThat(saved.metadata(id).status()).isEqualTo(TicketStatus.DONE);
    assertThat(saved.aiTests().decisions(id)).singleElement().satisfies(decision -> {
      assertThat(decision.id()).isEqualTo(review.exchange());
      assertThat(decision.comment()).isEqualTo(review.comment());
    });
    assertThat(saved.aiTests().history(id)).hasSize(1);
    assertThat(saved.aiTests().current(saved.metadata(id))).isEmpty();
    assertThat(saved.cancellations().current(id).orElseThrow().exchange()).isEmpty();
    assertThat(saved.tickets().listActive()).isEmpty();
    verify(cleanupWorkspaces).discard(any(), eq("canai/" + id.value()));
    verify(harness).start(any());
  }

  @Test
  void repeatedFailureRequiresANewDecisionEvenAtTheSameSource() throws IOException {
    final TicketGitRepoStorage store = tickets.forBoard(board);
    final TicketId id = aiTicket(store);
    final UUID goal = store.goals().add(id, 0, "Reviewer", "Verify region").id();
    when(harness.start(any())).thenAnswer(call -> failedReview(call.getArgument(0), goal, SOURCE));
    run(next(""));
    final AiTestReview first = review(store, id, "Also try offline mode");
    store.reviseImplementation(id, first, new AiTestReview.Revision("Settings",
        List.of(new TicketGoalEdit(Optional.of(goal), "Verify region"))));
    run(next(""));
    final AiTestReview second = review(store, id, "Test manually");
    assertThat(second.exchange()).isNotEqualTo(first.exchange());
    assertThat(second.source()).isEqualTo(first.source());
    assertThatThrownBy(() -> store.confirmManualTest(id, first, true))
        .isInstanceOf(TicketOptimisticLockingException.class);
    assertThat(store.aiTests().history(id)).hasSize(2);
    assertThat(store.aiTests().current(store.metadata(id))).singleElement()
        .satisfies(item -> assertThat(item.implementation().exchange()).isEqualTo(second.exchange()));
    assertThat(eligible()).isEmpty();
  }

  private void aiOnlyTesting(boolean enabled) throws IOException {
    settings.saveBoardSettings(board, settings.boardOverrides(board).toBuilder()
        .aiOnlyTesting(enabled).build());
  }

  @ParameterizedTest
  @ValueSource(booleans = {true, false})
  void reviseReassessesEveryGoalAndKeepsPriorEvidence(boolean aiOnly) throws IOException {
    aiOnlyTesting(aiOnly);
    legacyPublishingContracts();
    final TicketGitRepoStorage store = tickets.forBoard(board);
    final TicketId id = aiTicket(store);
    final UUID goal = store.goals().add(id, 0, "Reviewer", "Verify region").id();
    final String unable = """
        {"goalId":"%s","verdict":"UNABLE_TO_TEST","comment":"No device. Unit checks passed.",
         "manualCheck":"Open Settings on the device."}
        """.formatted(goal);
    when(harness.start(any())).thenAnswer(call -> failedReview(call.getArgument(0), goal, SOURCE))
        .thenAnswer(call -> publishGoals(call.getArgument(0), unable));
    run(next(""));
    final AiTestReview first = review(store, id, " ");
    final List<TicketGoalEdit> edits = List.of(new TicketGoalEdit(Optional.of(goal),
        "Verify region"));
    assertThatThrownBy(() -> store.reviseImplementation(id, first,
        new AiTestReview.Revision("Settings", edits))).isInstanceOf(IllegalArgumentException.class);
    store.reviseImplementation(id, review(store, id, "Use the local device"),
        new AiTestReview.Revision("Settings on device", edits));
    assertThat(store.aiTests().current(store.metadata(id))).isEmpty();
    run(next(""));
    final List<TicketPromptExchange> calls = store.prompts().history(id);
    assertThat(calls).extracting(item -> item.request().type())
        .containsExactly(PromptType.IMPLEMENTATION, PromptType.IMPLEMENTATION_RESUME);
    assertThat(store.prompts().find(id, calls.get(1).request().id()).orElseThrow().message())
        .contains("Reset cache", "Use the local device", "Settings on device");
    assertThat(store.metadata(id).status()).isSameAs(TicketStatus.TEST);
    assertThat(store.aiTests().history(id)).hasSize(2);
    final ReleaseReview.Result review = new ReleaseReview(store).pending();
    assertThat(review.blocked()).isFalse();
    assertThat(review.warnings()).singleElement().satisfies(issue ->
        assertThat(issue.reason()).contains(aiOnly ? "Unable to test" : "Manual testing"));
    final TicketGitRepoStorage saved = reopened();
    final TicketMergeDbo tested = saved.tested(id, 1).orElseThrow();
    assertThat(tested.verified()).contains(HEAD);
    assertThat(saved.aiTests().current(saved.metadata(id))).singleElement().satisfies(test -> {
      assertThat(test.comment()).contains("Open Settings on the device");
      assertThat(test.implementation()).isEqualTo(tested.implementation().orElseThrow());
      assertThat(test.implementation().exchange()).isEqualTo(calls.get(1).request().id());
      assertThat(test.testedGoalText()).isEqualTo("Verify region");
    });
    verify(merges).publish(any(), any(), any(), eq(HEAD));
    verify(hooks).run(any(), eq(TicketHook.BEGIN_MANUAL_TEST), anyLong(), any(), any());
  }

  @Test
  void mergeCanInvalidateIndividualPassedGoalsWithoutHumanApproval() throws IOException {
    final TicketGitRepoStorage store = tickets.forBoard(board);
    final TicketId id = aiTicket(store);
    final UUID goal = store.goals().add(id, 0, "Reviewer", "Verify region").id();
    // An in-flight implementation from before publication still needs its merge assessment.
    final Map<UUID, String> original = Map.of(goal, "Verify region");
    doReturn(SavedImplementation.withGoals(original)).when(contracts)
        .forGoals(ReplyKind.IMPLEMENTATION, original);
    final String passed = """
        {"goalId":"%s","verdict":"PASSED","comment":"Opened settings","observed":"Oslo"}
        """.formatted(goal);
    when(harness.start(any())).thenReturn(completed(withGoals(passed)),
        completed(mergedGoals("\"" + goal + "\"")));
    run(next(""));
    assertThat(store.metadata(id).status()).isSameAs(TicketStatus.TEST);
    assertThat(store.aiTests().history(id).getFirst().invalidatedAt()).isPresent();
    assertThat(store.aiTests().current(store.metadata(id))).isEmpty();
    assertThat(ManualTestReadiness.check(store, store.metadata(id)))
        .isEqualTo(ManualTestReadiness.INCOMPLETE);
  }

  @Test
  void cancelingAFailedCorrectionArchivesAndRevertsTheTestedChangeSeparately() throws IOException {
    legacyPublishingContracts();
    final TicketGitRepoStorage store = tickets.forBoard(board);
    final TicketId id = aiTicket(store);
    final UUID goal = store.goals().add(id, 0, "Reviewer", "Verify region").id();
    final String passed = """
        {"goalId":"%s","verdict":"PASSED","comment":"Opened settings","observed":"Oslo"}
        """.formatted(goal);
    when(harness.start(any())).thenAnswer(call -> publishGoals(call.getArgument(0), passed))
        .thenAnswer(call -> failedReview(call.getArgument(0), goal, "f".repeat(40)));
    run(next(""));
    assertThat(store.prompts().history(id)).hasSize(1);
    assertThat(store.tested(id, 1).orElseThrow().verified()).contains(HEAD);
    assertThat(store.aiTests().current(store.metadata(id))).hasSize(1);
    assertThat(ManualTestReadiness.check(store, store.metadata(id)))
        .isEqualTo(ManualTestReadiness.INCOMPLETE);
    store.testResponses().record(id, goal, 1, "Tester", TestResult.FAILED, "Incorrect region");
    TestResolution.FIX.queue(store, id, store.metadata(id).version(), 1);
    assertThat(store.aiTests().current(store.metadata(id))).isEmpty();
    when(git.publish(any(), any(), anyString())).thenReturn("f".repeat(40));
    run(next(""));
    final UUID exchange = store.blocker(id).orElseThrow().reference();
    assertThat(store.blocker(id).orElseThrow().kind()).isEqualTo(Kind.AI_TESTS);
    verify(merges).publish(any(), any(), any(), eq(HEAD));
    assertThat(store.tested(id, 2)).isEmpty();
    store.cancellations().request(id, store.metadata(id).version(), exchange, "Reviewer");
    run(next(""));
    final TicketId withdrawal = store.cancellations().current(id).orElseThrow()
        .withdrawal().orElseThrow();
    assertThat(store.metadata(id).status()).isEqualTo(TicketStatus.DONE);
    assertThat(store.metadata(withdrawal).ticketSubState())
        .contains(TicketStatus.RUNNING.substate().REVERTING);
    assertThat(new ReleaseReview(store).pending().blocked()).isTrue();
    assertThat(store.prompts().history(id)).hasSize(2);
    assertThat(store.aiTests().history(id)).hasSize(2);
    assertThat(store.tested(id, 1)).isPresent();
    when(merges.verifyRevert(any(), any(), any(), any(), any())).thenReturn(DEPLOYMENT);
    doReturn(completed("""
        {"outcome":"reverted","summary":"Removed changes.","commits":[]}
        """)).when(harness).start(any());
    run(next(""));
    verify(merges).publishRevert(any(), any(), any(), eq(DEPLOYMENT), eq(List.of(HEAD)));
    assertThat(store.prompts().history(withdrawal)).singleElement()
        .satisfies(item -> assertThat(item.request().type()).isEqualTo(PromptType.REVERT));
    assertThat(TicketLifecycle.read(store, store.metadata(withdrawal)).closure().name())
        .isEqualTo("REVERTED");
    assertThat(new ReleaseReview(store).pending().blocked()).isFalse();
  }

  private static TicketId aiTicket(TicketGitRepoStorage store) {
    return aiTicket(store, false);
  }

  private static TicketId aiTicket(TicketGitRepoStorage store, boolean followup) {
    return store.tickets().createTicket(new TicketDraft("Region", "Settings", TicketPriority.HIGH,
        true, ENGINE, ENGINE).toBuilder().skipDesign(true).aiTests(true)
        .subtype(followup ? Optional.of(TicketSubtype.DREAMING_FOLLOWUP) : Optional.empty())
        .build()).id();
  }

  private static AiTestReview review(TicketGitRepoStorage store, TicketId id, String comment)
      throws IOException {
    return new AiTestReview(store.metadata(id).version(), store.children(id).revision(),
        store.blocker(id).orElseThrow().reference(), SOURCE, "Reviewer", comment);
  }

  private static String failedGoal(UUID goal) {
    return withGoals("""
        {"goalId":"%s","verdict":"FAILED","comment":"Still wrong","expected":"Oslo",
         "observed":"Paris","repairs":"Reset cache and retested"}
        """.formatted(goal));
  }

  private static String withGoals(String results) {
    return EMPTY.replace("\"lessons\":[]", "\"lessons\":[],\"goalResults\":[" + results + "]");
  }

  private static String mergedGoals(String ids) {
    return MERGED.replace("\"commits\":[]", "\"commits\":[],\"invalidatedGoals\":[" + ids + "]");
  }

  @Test
  void keepsPublishedVerificationSeparateFromMergeProgressAfterQuestions() throws IOException {
    final TicketGitRepoStorage store = tickets.forBoard(board);
    final TicketId id = implementationTicket(store);
    final String summary = "RegionTest passed for final settings. Browser check passed before "
        + "CSS edits. Gap remains for mobile layout.";
    when(harness.start(any())).thenReturn(completed(EMPTY.replace("Checked.", summary)),
        completed(QUESTION), completed(MERGED));
    run(next(""));
    final List<TicketPromptExchange> first = store.prompts().history(id);
    final UUID exchange = first.getFirst().request().id();
    final JsonNode initial = mergeOperation(store, id, first.getLast().request().id());
    assertThat(initial.required("progress").isNull()).isTrue();
    assertThat(initial.required("sourceRef").asText()).isEqualTo(SOURCE);
    assertThat(initial.required("targetRef").asText()).isEqualTo(BASE);
    final JsonNode evidence = initial.required("implementationVerification");
    assertThat(evidence.required("exchange").asText()).isEqualTo(exchange.toString());
    assertThat(evidence.required("sourceRef").asText()).isEqualTo(SOURCE);
    assertThat(evidence.required("summary").asText()).isEqualTo(summary);
    assertThat(evidence.size()).isEqualTo(3);

    final TicketInputDbo input = store.input().current(id).orElseThrow();
    store.input().answer(id, input.ticketVersion(), input.id(), "Continue");
    when(merges.fetch(any(), any(), eq("test"))).thenReturn(HEAD);
    run(next(""));
    final TicketPromptExchange.Request resume = store.prompts().history(id).getLast().request();
    assertThat(resume.type()).isEqualTo(PromptType.MERGE_RESUME);
    final JsonNode resumed = mergeOperation(reopened(), id, resume.id());
    assertThat(resumed.required("progress").asText()).isEqualTo("Found the settings.");
    assertThat(resumed.required("targetRef").asText()).isEqualTo(HEAD);
    assertThat(resumed.required("implementationVerification")).isEqualTo(evidence);
    assertThat(store.metadata(id).status()).isEqualTo(TicketStatus.TEST);
  }

  private static JsonNode mergeOperation(TicketGitRepoStorage store, TicketId id, UUID merge)
      throws IOException {
    final String prompt = store.prompts().find(id, merge).orElseThrow().message();
    final String operation = prompt.substring(prompt.lastIndexOf("\noperation:"));
    return RepositoryYaml.builder().build().readTree(operation).required("operation");
  }

  @ParameterizedTest
  @ValueSource(strings = {"legacy", "superseded", "missing", "invalid", "failed", "questions"})
  @Tag("merge-evidence")
  void rejectsUnusableMergeEvidence(String scenario) throws IOException {
    final TicketGitRepoStorage store = tickets.forBoard(board);
    final TicketDbo ticket = withMergeEvidence(store, scenario);
    final TicketLeaseDbo lease = store.leases()
        .claim(ticket.metadata(), UUID.randomUUID(), Instant.now()).orElseThrow();
    try {
      final TicketExecution execution = new TicketExecution(board, store, lease);
      final TicketMergePlan plan = new TicketMergePlan(execution,
          boards.sourceCheckoutDirectory(board), boards, merges);
      final MergeRefs refs = plan.checkpoint().inputs().orElseThrow();
      assertThat(new MergeVerification(prompts).forMerge(plan, refs)).isEmpty();
    } finally {
      store.leases().release(lease);
    }
  }

  private static TicketDbo withMergeEvidence(TicketGitRepoStorage store, String scenario) {
    final TicketDbo ticket = create(store, TicketPriority.HIGH);
    final TicketId id = ticket.id();
    final TicketPromptRequestDbo request = store.prompts().create(id, PromptType.IMPLEMENTATION,
        ENGINE, implementationV9.text(), Optional.empty());
    final String reply = switch (scenario) {
      case "invalid" -> "{}";
      case "questions" -> QUESTION;
      default -> EMPTY.replace("Checked.", "Obsolete verification.");
    };
    store.promptResponses().record(new TicketPromptResponseDbo(id, request.id(),
        !scenario.equals("failed"), reply, request.timestamp(), Optional.empty(),
        Optional.empty(), Optional.empty()));
    final Optional<ImplementationRevision> revision = switch (scenario) {
      case "legacy" -> Optional.empty();
      case "superseded" -> Optional.of(new ImplementationRevision(request.id(), HEAD));
      case "missing" -> Optional.of(new ImplementationRevision(UUID.randomUUID(), SOURCE));
      default -> Optional.of(new ImplementationRevision(request.id(), SOURCE));
    };
    final MergeRefs refs = new MergeRefs(TicketBranchName.forTicket(ticket.metadata()), SOURCE,
        "test", BASE, Optional.empty());
    final TicketMergeDbo checkpoint = new TicketMergeDbo(id, TicketMergeDbo.key(id), SOURCE,
        Optional.of(refs), Optional.empty()).toBuilder().implementation(revision).build();
    return store.beginIntegration(ticket.toBuilder().status(TicketStatus.RUNNING)
        .ticketSubState(Optional.of(TicketStatus.RUNNING.substate().MERGING)).build(), checkpoint);
  }

  @Test
  @Tag("native-filesystem")
  void mergesWithoutGuessingFromSupersededEvidence() throws IOException {
    final TicketGitRepoStorage store = tickets.forBoard(board);
    final TicketId id = withMergeEvidence(store, "superseded").id();
    when(harness.start(any())).thenReturn(completed(MERGED));
    run(next(""));

    final UUID merge = store.prompts().history(id).getLast().request().id();
    final JsonNode operation = mergeOperation(store, id, merge);
    assertThat(operation.required("sourceRef").asText()).isEqualTo(SOURCE);
    assertThat(operation.required("implementationVerification").isNull()).isTrue();
    assertThat(store.prompts().find(id, merge).orElseThrow().message())
        .contains("run focused checks for the uncovered behavior")
        .doesNotContain("Obsolete verification.");
    assertThat(store.metadata(id).status()).isEqualTo(TicketStatus.TEST);
    verify(merges).verify(any(), any(), any(), any());
    verify(merges).publish(any(), any(), any(), eq(HEAD));
  }

  @ParameterizedTest
  @ValueSource(booleans = {false, true})
  void categorizesBeforeDesignAndReconsidersWithDesignAndAnswers(boolean disabled)
      throws IOException {
    settings.knowledgeEnabled(board, !disabled);
    final TicketGitRepoStorage store = tickets.forBoard(board);
    final TicketId id = store.register(new TicketDraft("Region selector", "Select a tenant",
        TicketPriority.HIGH, true, ENGINE, ENGINE), List.of(), List.of("Show local regions"),
        List.of(), "Tester").id();
    store.attachments().add(id, "Tester", "private.txt", "text/plain",
        new ByteArrayInputStream(new byte[]{42}));
    store.comments().add(id, "Tester", "Private comment");
    for (final String category : List.of("Regions", "Tenants", "Storage")) {
      memories.forBoard(board).createProduct(category, List.of(category), category + " policy");
      memories.lessonsForBoard(board).create(category + " advice", "Details", List.of(category),
          Optional.empty());
      final String aliases = category.equals("Regions") ? "\nAliases: Europe, Brukawearer" : "";
      memories.forBoard(board).saveCategoryInstructions(category, category + " guidance" + aliases,
          "");
    }
    final EngineChoice classifier = new EngineChoice("codex", new AIModel("small"), AIEffort.LOW);
    settings.saveBoardSettings(board, settings.boardOverrides(board).toBuilder()
        .suggestedClassificationEngine(Optional.of(classifier)).build());
    when(harness.supportsTextOnly()).thenReturn(true);
    final List<HarnessRequest> sent = new ArrayList<>();
    when(harness.start(any())).thenAnswer(call -> {
      final HarnessRequest request = call.getArgument(0);
      sent.add(request);
      if (request.operation() == HarnessRequest.Operation.TEXT_ONLY) {
        assertThat(request.choice()).isEqualTo(classifier);
        assertThat(request.workspace()).isEmptyDirectory();
        assertThat(request.access()).isEqualTo(Access.READ_ONLY);
        assertThat(request.thread()).isEmpty();
        assertThat(request.mcp()).isEmpty();
        assertThat(request.prompt()).contains("Region selector", "Select a tenant",
            "Show local regions", "Tenants", "Storage", "Regions")
            .doesNotContain(id.value(), "private.txt", "Private comment", "policy", "advice",
                "guidance", BASE, "attachments", "productKnowledge", "Found the settings.");
      }
      return completed(switch (sent.size()) {
        case 1 -> "{\"categories\":[\"Regions\"]}";
        case 2 -> QUESTION;
        case 3 -> DESIGN;
        case 4 -> "{\"categories\":[\"Regions\",\"Tenants\"]}";
        case 5 -> EMPTY;
        case 6 -> MERGED;
        default -> throw new AssertionError("Unexpected call");
      });
    });
    run(next(""));
    assertThat(sent.getFirst().prompt()).doesNotContain("interview", "designDocument",
        "alternateNames", "Brukawearer");
    assertThat(sent.get(1).prompt()).contains("Regions guidance").doesNotContain("Tenants policy");
    if (disabled) {
      assertThat(sent.get(1).prompt()).doesNotContain("Regions policy", "Regions advice",
          "get_product_knowledge");
    } else {
      assertThat(sent.get(1).prompt()).contains("Regions policy", "Regions advice");
    }
    final TicketInputDbo round = store.input().current(id).orElseThrow();
    final UUID question = store.inputQuestions().list(id, round.id()).getFirst().id();
    store.input().saveAnswer(id, round.ticketVersion(), round.id(),
        new Answer(question, "Europe only", "Tester", List.of()));
    run(next(""));
    assertThat(sent).hasSize(3);
    run(next(""));
    assertThat(sent.get(3).prompt()).contains("Use the selected region.", "Which region?",
        "Europe only").containsSubsequence("alternateNames", "Regions", "Europe")
        .doesNotContain("Brukawearer");
    assertThat(sent.get(4).prompt()).contains("Tenants guidance", "Regions guidance")
        .doesNotContain("Storage policy");
    if (disabled) {
      assertThat(sent.get(4).prompt()).doesNotContain("Tenants policy", "Tenants advice",
          "get_lesson");
    } else {
      assertThat(sent.get(4).prompt()).contains("Tenants policy", "Tenants advice");
    }
    final KnowledgeStatistics stats = new KnowledgeStatistics(store.checkout());
    final LessonDbo region = memories.lessonsForBoard(board).byCategory("Regions").getFirst();
    final VersionStatistics usage = stats.compare(EntryVersionDbo.lesson(region)).getFirst();
    assertThat(usage.supplied()).isEqualTo(disabled ? 0 : 3);
    assertThat(usage.reports()).isZero();
    assertThat(reopened().categories().list(id)).hasSize(2);
    assertThat(store.metadata(id).status()).isEqualTo(TicketStatus.TEST);
    assertThat(store.prompts().history(id)).extracting(item -> item.request().type())
        .containsExactly(PromptType.TICKET_CLASSIFICATION, PromptType.DESIGN, PromptType.DESIGN,
            PromptType.TICKET_CLASSIFICATION, PromptType.IMPLEMENTATION, PromptType.MERGE);
  }

  @Test
  void sharedAlternateNameCanRemainUnmatchedBeforeDesign() throws IOException {
    final TicketGitRepoStorage store = tickets.forBoard(board);
    final TicketId id = store.tickets().createTicket(new TicketDraft("Courier", "",
        TicketPriority.HIGH, true, ENGINE, ENGINE)).id();
    final MemoryService catalog = memories.forBoard(board);
    for (final String name : List.of("Shipping", "Messages")) {
      catalog.createCategory(name);
      catalog.saveCategoryInstructions(name, "Alias: Courier", "");
    }
    when(harness.supportsTextOnly()).thenReturn(true);
    when(harness.start(any())).thenAnswer(call -> {
      final HarnessRequest request = call.getArgument(0);
      if (request.operation() == HarnessRequest.Operation.TEXT_ONLY) {
        assertThat(request.prompt()).containsSubsequence("alternateNames", "Messages", "Courier",
            "Shipping", "Courier").contains("ambiguous");
        return completed("{\"categories\":[]}");
      }
      return completed(DESIGN);
    });
    run(next(""));
    assertThat(store.categories().list(id)).isEmpty();
    assertThat(store.design().getDesignDocument(id)).isPresent();
  }

  @ParameterizedTest
  @ValueSource(booleans = {false, true})
  void unrelatedAlternateNameLeavesTicketCategoriesIntact(boolean categorized) throws IOException {
    final TicketGitRepoStorage store = tickets.forBoard(board);
    final TicketId id = store.tickets().createTicket(new TicketDraft(
        categorized ? "Improve shipping estimates" : "Change the font", "",
        TicketPriority.HIGH, true, ENGINE, ENGINE)).id();
    final MemoryService catalog = memories.forBoard(board);
    catalog.createCategory("Shipping");
    catalog.createCategory("Enemy-SandMaster");
    catalog.saveCategoryInstructions("Enemy-SandMaster", "Alias: Brukawearer", "");
    if (categorized) {
      store.categories().add(id, "Shipping", "Tester");
    }
    final List<TicketMemoryCategoryDbo> before = store.categories().list(id);
    assertThat(before).extracting(TicketMemoryCategoryDbo::categoryId)
        .containsExactlyElementsOf(categorized ? List.of("Shipping") : List.of());
    assertThat(reopened().categories().list(id)).isEqualTo(before);
    when(harness.supportsTextOnly()).thenReturn(true);
    when(harness.start(any())).thenAnswer(call -> {
      final HarnessRequest request = call.getArgument(0);
      if (request.operation() == HarnessRequest.Operation.TEXT_ONLY) {
        assertThat(request.prompt()).contains("Shipping", "Enemy-SandMaster")
            .doesNotContain("alternateNames", "Brukawearer");
        return completed(categorized ? "{\"categories\":[\"Shipping\"]}" : "{\"categories\":[]}");
      }
      return completed(DESIGN);
    });
    run(next(""));
    assertThat(store.prompts().history(id)).extracting(item -> item.request().type())
        .containsExactly(PromptType.TICKET_CLASSIFICATION, PromptType.DESIGN);
    assertThat(reopened().categories().list(id)).isEqualTo(before);
  }

  @Test
  void reconsiderAfterAnAlternateNameEditBeforeImplementation() throws IOException {
    final TicketGitRepoStorage store = tickets.forBoard(board);
    final TicketId id = store.tickets().createTicket(new TicketDraft("Brukawearer", "",
        TicketPriority.HIGH, true, ENGINE, ENGINE).toBuilder().skipDesign(true).build()).id();
    final MemoryService catalog = memories.forBoard(board);
    catalog.createCategory("Manual");
    store.categories().add(id, "Manual", "Tester");
    final String category = catalog.createCategory("Enemy-SandMaster");
    catalog.saveCategoryInstructions(category, "Also known as Dune King.\nPrivate rule.", "");
    when(harness.supportsTextOnly()).thenReturn(true);
    final List<HarnessRequest> sent = new ArrayList<>();
    when(harness.start(any())).thenAnswer(call -> {
      final HarnessRequest request = call.getArgument(0);
      if (request.prompt().startsWith("Correct only")) {
        return completed("still invalid");
      }
      sent.add(request);
      if (request.operation() == HarnessRequest.Operation.TEXT_ONLY) {
        assertThat(request.prompt()).contains("Brukawearer", "Enemy-SandMaster")
            .doesNotContain("Private rule", "Also known as");
        return completed(request.prompt().contains("alternateNames")
            ? "{\"categories\":[\"Enemy-SandMaster\"]}" : "{\"categories\":[]}");
      }
      return completed(sent.size() == 2 ? "invalid work reply" : QUESTION);
    });
    run(next(""));
    assertThat(sent.getFirst().prompt()).doesNotContain("alternateNames", "Dune King");
    assertThat(sent.get(1).prompt()).doesNotContain("Private rule");
    final String revision = catalog.categoryInstructions(List.of(category)).getFirst().revision();
    catalog.saveCategoryInstructions(category, "Also known as Brukawearer. Private rule.",
        revision);
    store.retryInvalidReply(id, store.metadata(id).version(), diagnostic(store, id).id());
    run(next(""));
    assertThat(sent).hasSize(4);
    assertThat(sent.get(2).prompt()).containsSubsequence("alternateNames", category, "Brukawearer")
        .doesNotContain("Dune King");
    assertThat(sent.getLast().prompt()).contains("Private rule");
    assertThat(store.categories().find(id, "Manual").orElseThrow().userId()).isEqualTo("Tester");
    assertThat(store.categories().find(id, category)).isPresent();
  }

  @Test
  void skipDesignClassifiesBeforeCodingAndSkipsUnchangedRetries() throws IOException {
    final TicketGitRepoStorage store = tickets.forBoard(board);
    final TicketId id = implementationTicket(store);
    memories.forBoard(board).createCategory("Manual");
    memories.forBoard(board).createCategory("Regions");
    memories.forBoard(board).saveCategoryInstructions("Regions", "Check boundaries.", "");
    store.categories().add(id, "manual", "Tester");
    when(harness.supportsTextOnly()).thenReturn(true);
    final AtomicLong ms = new AtomicLong();
    when(sync.refresh(any(), any(), anyString())).thenAnswer(call -> {
      ms.addAndGet(250);
      return new Heads(Optional.of(BASE));
    });
    final List<HarnessRequest> sent = new ArrayList<>();
    when(harness.start(any())).thenAnswer(call -> {
      final HarnessRequest request = call.getArgument(0);
      if (request.prompt().startsWith("Correct only")) {
        return completed("still invalid");
      }
      sent.add(request);
      ms.addAndGet(75);
      return completed(switch (sent.size()) {
        case 1 -> "{\"categories\":[\"Regions\",\"Manual\"]}";
        case 2, 3 -> "invalid work reply";
        case 4 -> "{\"categories\":[]}";
        case 5 -> QUESTION;
        default -> throw new AssertionError("Unexpected attempt");
      });
    });
    final TicketWorkCandidate candidate = next("");
    final TicketLeaseDbo lease = workflow.claim(candidate, UUID.randomUUID()).orElseThrow();
    final PreparationTimer timer = new PreparationTimer(() -> ms.get() * 1000000, Instant.now());
    workflow.run(new TicketExecution(board, store, lease)
        .withPreparation(new TicketPreparation(timer)), candidate.ticket());
    store.leases().release(lease);
    assertThat(store.preparations().list(id)).hasSize(2).anySatisfy(item -> {
      assertThat(item.timing().operation()).isEqualTo("IMPLEMENTATION");
      assertThat(item.timing().milliseconds()).containsEntry(Preparation.Phase.FETCH, 250L)
          .containsEntry(Preparation.Phase.FIRST_INVOCATION, 250L)
          .containsEntry(Preparation.Phase.INVOCATION, 325L);
    });
    assertThat(sent.get(1).prompt()).contains("Check boundaries.");
    assertThat(store.categories().list(id)).hasSize(2);
    assertThat(store.categories().find(id, "manual").orElseThrow().userId()).isEqualTo("Tester");
    store.comments().add(id, "Tester", "Unrelated comment");
    store.retryInvalidReply(id, store.metadata(id).version(), diagnostic(store, id).id());
    run(next(""));
    assertThat(sent).hasSize(3);
    assertThat(sent.getLast().operation()).isEqualTo(HarnessRequest.Operation.IMPLEMENTATION);
    store.goals().add(id, 1, "Tester", "Changed goal");
    store.retryInvalidReply(id, store.metadata(id).version(), diagnostic(store, id).id());
    run(next(""));
    assertThat(sent.get(3).prompt()).contains("Changed goal").doesNotContain("Unrelated comment");
    assertThat(store.input().current(id)).isPresent();
  }

  @ParameterizedTest
  @ValueSource(strings = {"{}", "bad json", "{\"categories\":[]}",
      "{\"categories\":[\"Regions\",\"Unknown\"]}", "timeout", "unavailable"})
  void continuesWorkWhenClassificationAddsNothing(String reply) throws IOException {
    final TicketGitRepoStorage store = tickets.forBoard(board);
    final TicketId id = implementationTicket(store);
    memories.forBoard(board).createCategory("Regions");
    memories.forBoard(board).createCategory("Manual");
    store.categories().add(id, "Manual", "Tester");
    when(harness.supportsTextOnly()).thenReturn(!reply.equals("unavailable"));
    final HarnessRun stalled = mock(HarnessRun.class);
    when(stalled.completion()).thenReturn(new CompletableFuture<>());
    when(harness.runTimeout()).thenReturn(Duration.ofMillis(50));
    when(harness.start(any())).thenAnswer(call -> {
      final HarnessRequest request = call.getArgument(0);
      if (request.operation() == HarnessRequest.Operation.TEXT_ONLY) {
        return reply.equals("timeout") ? stalled : completed(reply);
      }
      return completed(QUESTION);
    });
    run(next(""));
    if (reply.equals("timeout")) {
      verify(stalled).cancel();
    }
    assertThat(store.categories().list(id)).singleElement()
        .satisfies(link -> assertThat(link.categoryId()).isEqualTo("Manual"));
    final List<TicketPromptExchange> history = store.prompts().history(id);
    assertThat(history).extracting(item -> item.request().type())
        .containsExactly(PromptType.TICKET_CLASSIFICATION, PromptType.IMPLEMENTATION);
    assertThat(history.getFirst().response().orElseThrow().successfullyCalled())
        .isEqualTo(!reply.equals("timeout") && !reply.equals("unavailable"));
    assertThat(store.input().current(id).orElseThrow().originatingExchange())
        .contains(history.getLast().request().id());
    assertThat(store.prompts().currentExecutionFailure(id)).isEmpty();
    assertThat(store.prompts().currentInvalidReply(id)).isEmpty();
  }

  @Test
  void recoversAnInterruptedClassificationWithoutRepeatingOrConsumingWork() throws IOException {
    final TicketGitRepoStorage store = tickets.forBoard(board);
    final TicketDbo ticket = store.tickets().saveTicket(create(store, TicketPriority.HIGH)
        .toBuilder().status(TicketStatus.RUNNING).ready(false)
        .ticketSubState(Optional.of(TicketStatus.RUNNING.substate().DESIGNING)).build());
    final TicketId id = ticket.id();
    memories.forBoard(board).createCategory("Regions");
    final RenderedPrompt prompt = prompts.forBoard(board).render(PromptType.TICKET_CLASSIFICATION,
        new PromptInput.Classification(id, false, List.of("Regions")));
    store.prompts().create(id, prompt.type(), ENGINE, prompt.text(), Optional.empty());
    final TicketWorkCandidate recovered = TicketWorkOrder.next(queue.scan(settings.loadScheduling(),
        Instant.now().plusSeconds(301), key -> false), "").orElseThrow();
    assertThat(recovered.tier()).isEqualTo(Tier.RECOVERY);
    when(harness.supportsTextOnly()).thenReturn(true);
    when(harness.start(any())).thenReturn(completed(DESIGN));
    run(recovered);
    verify(harness).start(any());
    assertThat(reopened().prompts().history(id)).extracting(item -> item.request().type())
        .containsExactly(PromptType.TICKET_CLASSIFICATION, PromptType.DESIGN);
    assertThat(store.design().getDesignDocument(id)).contains("Use the selected region.");
    assertThat(store.metadata(id).ready()).isTrue();
  }

  @ParameterizedTest
  @ValueSource(booleans = {true, false})
  void continuesImplementationWhenACategoryIsMergedDuringTheCall(boolean empty) throws IOException {
    changedDuringCall(empty, false);
  }

  @Test
  void keepsThePromptIdentityAfterRenameAndNameReuse() throws IOException {
    changedDuringCall(true, true);
  }

  private void changedDuringCall(boolean empty, boolean rename) throws IOException {
    legacyPublishingContracts();
    final TicketGitRepoStorage store = tickets.forBoard(board);
    final TicketId id = implementationTicket(store);
    final MemoryService catalog = memories.forBoard(board);
    if (empty) {
      catalog.createCategory("Regions");
    } else {
      catalog.createProduct("Policy", List.of("Regions"), "Use the tenant region.");
    }
    catalog.createCategory("Testing");
    store.categories().add(id, "Testing", "Tester");
    final UUID original = catalog.aliases().primary("Regions").orElseThrow();
    if (!rename) {
      catalog.createCategory("Locations");
    }
    store.categories().add(id, "Regions", "Tester");
    when(harness.start(any())).thenAnswer(call -> {
      final HarnessRequest request = call.getArgument(0);
      assertThat(request.prompt()).contains("Regions");
      final UUID exchange = UUID.fromString(request.runDirectory().getFileName().toString());
      if (rename) {
        catalog.renameCategory(original, "Regions", "Locations");
        catalog.createCategory("Regions");
        assertThat(catalog.aliases().reference("Regions")).isNotEqualTo(original.toString());
      } else {
        catalog.mergeCategory("Regions", "", "", "Locations");
      }
      assertThat(refresh(exchange)).startsWith("READY");
      assertThat(publish(exchange, SOURCE, BASE, List.of())).isEqualTo("PUBLISHED " + HEAD);
      return completed(published(SUPPORTED, HEAD));
    });
    run(next(""));
    verify(harness).start(any());
    assertThat(store.metadata(id).status()).isEqualTo(TicketStatus.TEST);
    assertThat(store.blocker(id)).isEmpty();
    assertThat(store.unresolvedMemories(catalog)).isEmpty();
    assertThat(store.categories().find(id, "Locations")).isPresent();
    assertThat(memories.suggestionsForBoard(board).pending(id).getFirst().categories(true))
        .containsExactly("Locations");
    catalog.refresh();
    assertThat(catalog.listCategories()).containsExactlyElementsOf(rename
        ? List.of("Locations", "Regions", "Testing") : List.of("Locations", "Testing"));
    assertThat(store.categories().find(id, "Regions")).isEmpty();
    assertThat(memories.lessonsForBoard(board).byCategory("Locations")).hasSize(1);
  }

  @Test
  void ticketUsesKnowledgeAndLessonsFromEachOfItsCategories() throws IOException {
    final TicketGitRepoStorage store = tickets.forBoard(board);
    final TicketId id = implementationTicket(store);
    for (final String category : List.of("Regions", "Testing", "Other")) {
      memories.forBoard(board).createProduct(category, List.of(category), category + " policy");
      memories.lessonsForBoard(board).create(category + " advice", "Details", List.of(category),
          Optional.empty());
    }
    store.categories().add(id, "Regions", "Tester");
    store.categories().add(id, "Testing", "Tester");
    final RenderedPrompt request = prompts.forBoard(board).render(PromptType.IMPLEMENTATION,
        new PromptInput.Saved(id));
    assertThat(request.knowledgeRevisions()).hasSize(6);
    assertThat(request.suppliedKnowledge().orElseThrow()).hasSize(4);
    assertThat(request.text()).contains("Regions policy", "Regions advice", "Testing policy",
        "Testing advice").doesNotContain("Other policy", "Other advice");
    assertThat(store.categories().list(id)).hasSize(2);
  }

  @Test
  void publishesOnlyAfterTestingAndUpdatesBothStableIdsAfterRestart() throws IOException {
    final TicketGitRepoStorage store = tickets.forBoard(board);
    final TicketId id = implementationTicket(store);
    final MemorySuggestionService reviews = memories.suggestionsForBoard(board);
    when(harness.start(any())).thenReturn(completed(IMPLEMENT), completed(QUESTION),
        completed(MERGED));
    run(next(""));
    final UUID exchange = store.prompts().history(id).getFirst().request().id();
    assertThat(store.merges().find(id, TicketMergeDbo.key(id)).orElseThrow().knowledgeExchange())
        .contains(exchange);
    assertThat(reviews.pending(id)).isEmpty();
    assertThat(reviews.snapshot().lessons()).isEmpty();
    final TicketInputDbo input = store.input().current(id).orElseThrow();
    store.input().answer(id, input.ticketVersion(), input.id(), "Continue");
    run(next(""));

    final MemoryReview proposal = reviews.pending(id).getFirst();
    final UUID productId = proposal.suggestion().entryId();
    final LessonDbo lesson = reviews.snapshot().lessons().values().iterator().next();
    assertThat(lesson.origin().exchange()).isEqualTo(exchange);
    assertThat(lesson.origin().source()).isEqualTo(SOURCE);
    assertThat(reviews.snapshot().products()).isEmpty();
    reviews.accept(proposal.suggestion().id(), "", new MemoryReview.Edit(MemoryReview.Mode.NEW,
        proposal.suggestion().proposal().content(), false));
    final MemorySuggestionService restarted = new BoardMemoryManager(boards)
        .suggestionsForBoard(board);
    assertThat(restarted.snapshot().products()).containsKey(productId);
    assertThat(restarted.snapshot().products().get(productId).memorySummary())
        .isEqualTo("Tenant region");
    assertThat(restarted.snapshot().lessons()).containsEntry(lesson.entryId(), lesson);

    final TicketId nextId = implementationTicket(store);
    store.categories().add(nextId, "Regions", "Tester");
    final String update = """
        {"outcome":"implemented","summary":"Updated region handling",
         "report":{"excitement":"AVERAGE",
           "paragraphs":["The region is saved.","Choose a region."],"images":[]},
         "proposedProductKnowledge":[%s],"lessons":[%s]}
        """.formatted(UPDATE.formatted(productId, "Region", "Keep the selected region."),
        UPDATE.formatted(lesson.entryId(), "Fixtures", "Use two isolated tenant fixtures."));
    when(harness.start(any())).thenAnswer(call -> {
      final HarnessRequest request = call.getArgument(0);
      assertThat(request.prompt()).contains(productId.toString(), lesson.entryId().toString(),
          "Multi-region fixtures").doesNotContain(proposal.suggestion().proposal().filename());
      return completed(update);
    }).thenReturn(completed(MERGED));
    run(next(""));
    final KnowledgeSnapshot updated = reviews.snapshot();
    // The second manager observes another owner's writes only after refresh or reopen.
    restarted.refresh(store);
    assertThat(restarted.snapshot()).isEqualTo(updated);
    assertThat(updated.lessons()).hasSize(1);
    assertThat(updated.lessons().get(lesson.entryId()).categories()).containsExactly("Testing");
    assertThat(updated.lessons().get(lesson.entryId()).content())
        .isEqualTo("Use two isolated tenant fixtures.");
    final MemoryReview changed = reviews.pending(nextId).getFirst();
    assertThat(changed.suggestion().entryId()).isEqualTo(productId);
    assertThat(changed.saved().orElseThrow().memory()).contains("Infer the region");
    reviews.accept(changed.suggestion().id(), changed.revision(),
        new MemoryReview.Edit(MemoryReview.Mode.REPLACE, "", true));
    final MemoryDbo accepted = reviews.snapshot().products().get(productId);
    assertThat(accepted.memory()).isEqualTo("Keep the selected region.");
    assertThat(accepted.category()).containsExactly("Testing");

    final String revision = store.prompts().history(nextId).stream()
        .map(TicketPromptExchange::request).filter(item -> item.type() == PromptType.IMPLEMENTATION)
        .findFirst().orElseThrow().contextRevision().orElseThrow();
    final KnowledgeSnapshot original = memories.revision(board, revision).snapshot();
    assertThat(original.products().get(productId).memory()).contains("Infer the region");
    assertThat(original.lessons().get(lesson.entryId())).isEqualTo(lesson);
  }

  @ParameterizedTest
  @ValueSource(booleans = {true, false})
  void rejectsMissingOrWrongKindTargetsBeforePublishingAndRetriesWithEmptyCollections(
      boolean missing)
      throws IOException {
    final TicketGitRepoStorage store = tickets.forBoard(board);
    final TicketId id = implementationTicket(store);
    final MemorySuggestionService reviews = memories.suggestionsForBoard(board);
    final MemoryDbo product = MemoryDbo.draft("old.md", List.of("Regions"), "Original");
    memories.forBoard(board).saveMemory(product);
    final UUID target = missing ? UUID.randomUUID() : product.entryId();
    final String invalidBatch = """
        {"outcome":"implemented","summary":"Done",
         "report":{"excitement":"AVERAGE",
           "paragraphs":["The region is saved.","Choose a region."],"images":[]},
         "proposedProductKnowledge":[{"operation":"create","summary":"New",
         "category":"Regions","content":"New rule."}],"lessons":[%s]}
        """.formatted(UPDATE.formatted(target, "Lesson", "Technique"));
    when(harness.start(any())).thenReturn(completed(invalidBatch), completed(EMPTY),
        completed(MERGED));
    run(next(""));
    final TicketBlocker invalid = store.blocker(id).orElseThrow();
    assertThat(invalid.kind()).isEqualTo(TicketBlocker.Kind.INVALID_REPLY);
    verify(git, never()).publish(any(), any(), any());
    store.retryInvalidReply(id, store.metadata(id).version(), invalid.reference());
    run(next(""));
    assertThat(store.metadata(id).status()).isEqualTo(TicketStatus.TEST);
    assertThat(store.tested(id, 1).orElseThrow().knowledgeExchange()).isEmpty();
    assertThat(reviews.pending(id)).isEmpty();
    assertThat(reviews.snapshot().lessons()).isEmpty();
    assertThat(reviews.snapshot().products()).containsOnlyKeys(product.entryId());
  }

  @Test
  void resumedImplementationDropsUnsupportedSuggestionAndReachesManualTesting() throws IOException {
    legacyPublishingContracts();
    final TicketGitRepoStorage store = tickets.forBoard(board);
    final TicketId id = implementationTicket(store);
    final String reply = EMPTY.replace("\"proposedProductKnowledge\":[]", """
        "proposedProductKnowledge":[{"operation":"create","summary":"Region","category":"Regions",
          "content":"Save the region.","quote":"Save it.","source":"Ticket"}]
        """);
    when(harness.start(any())).thenReturn(completed(QUESTION)).thenAnswer(call -> {
      final HarnessRequest request = call.getArgument(0);
      final UUID exchange = UUID.fromString(request.runDirectory().getFileName().toString());
      assertThat(refresh(exchange)).startsWith("READY");
      assertThat(publish(exchange, SOURCE, BASE, List.of())).isEqualTo("PUBLISHED " + HEAD);
      return completed(published(reply, HEAD));
    });
    run(next(""));
    final TicketInputDbo input = store.input().current(id).orElseThrow();
    store.input().answer(id, input.ticketVersion(), input.id(), "North");
    run(next(""));
    assertThat(store.prompts().history(id)).extracting(item -> item.request().type())
        .containsExactly(PromptType.IMPLEMENTATION, PromptType.IMPLEMENTATION_RESUME);
    assertThat(store.metadata(id).status()).isEqualTo(TicketStatus.TEST);
    assertThat(store.tested(id, 1).orElseThrow().knowledgeExchange()).isEmpty();
    assertThat(memories.suggestionsForBoard(board).pending(id)).isEmpty();
  }

  @Test
  void rewritesSurviveHumanEditsDuringImplementationAndAfterStagedValidation() throws IOException {
    legacyPublishingContracts();
    final TicketGitRepoStorage store = tickets.forBoard(board);
    final TicketId id = implementationTicket(store);
    final MemorySuggestionService reviews = memories.suggestionsForBoard(board);
    final MemoryDbo product = memories.forBoard(board).createProduct("Policy", List.of("Regions"),
        "Initial policy");
    store.categories().add(id, "Regions", "Tester");
    final String changes = """
        {"outcome":"implemented","summary":"Checked","proposedProductKnowledge":[
           {"operation":"update","entryId":"%s","summary":"Policy","category":"Testing",
            "quote":"Use the tenant region.","source":"Ticket","justification":"Explicit rule.",
            "content":"Use the tenant region."},
           {"operation":"create","summary":"Unsupported","content":"Skip","category":"Regions",
            "quote":"Any region","source":"Ticket","justification":" "}],
         "report":{"excitement":"AVERAGE",
           "paragraphs":["The region is saved.","Choose a region."],"images":[]},
         "usedKnowledge":["%s"],
         "lessons":[{"operation":"create","summary":"Time","content":"Use a fixed clock.",
         "evidence":"Tied timestamps hid edits.","repositoryRelevance":"Writes share a clock.",
         "category":"Testing"}]}
        """.formatted(product.entryId(), product.entryId());
    when(harness.start(any())).thenAnswer(call -> {
      final HarnessRequest request = call.getArgument(0);
      assertThat(request.prompt()).contains("Initial policy");
      final UUID exchange = UUID.fromString(request.runDirectory().getFileName().toString());
      assertThat(refresh(exchange)).startsWith("READY");
      memories.forBoard(board).saveMemory(product.toBuilder().memory("First edit").build());
      assertThat(publish(exchange, SOURCE, BASE, List.of())).isEqualTo("PUBLISHED " + HEAD);
      return completed(published(changes, HEAD));
    });
    // Confirmation runs between staged validation and the final knowledge write.
    doAnswer(call -> {
      memories.forBoard(board).saveMemory(product.toBuilder().memory("Second edit")
          .category(List.of("Operations")).build());
      return null;
    }).when(merges).confirm(any(), any(), any(), eq(HEAD));
    run(next(""));
    verify(harness).start(any());
    assertThat(store.metadata(id).status()).isEqualTo(TicketStatus.TEST);
    assertThat(store.blocker(id)).isEmpty();
    final UUID exchange = store.tested(id, 1).orElseThrow().knowledgeExchange().orElseThrow();
    assertThat(store.knowledgeContexts().find(id, exchange).orElseThrow().revisions())
        .containsEntry(product.entryId(), product.revision());
    final List<VersionStatistics> versions = new KnowledgeStatistics(store.checkout())
        .compare(EntryVersionDbo.product(memories.forBoard(board).find(product.entryId())
            .orElseThrow()));
    assertThat(versions.getFirst().supplied()).isZero();
    assertThat(versions).filteredOn(item -> item.text().content().equals("Initial policy"))
        .singleElement().satisfies(item -> {
          assertThat(item.used()).isOne();
          assertThat(item.history().getFirst().exchange()).isEqualTo(exchange);
        });
    assertThat(reviews.snapshot().lessons().values()).extracting(LessonDbo::content)
        .containsExactly("Use a fixed clock.");
    assertThat(reviews.pending(id)).hasSize(1);
    final MemoryReview review = reviews.pending(id).getFirst();
    assertThat(review.suggestion().entryId()).isEqualTo(product.entryId());
    assertThat(review.suggestion().proposal().content()).isEqualTo("Use the tenant region.");
    assertThat(review.saved().orElseThrow().memory()).isEqualTo("Second edit");
    assertThat(review.categories(true)).containsExactly("Testing");
    final MemoryReview.Edit replace = new MemoryReview.Edit(MemoryReview.Mode.REPLACE, "", true);
    assertThatThrownBy(() -> reviews.accept(review.suggestion().id(), product.revision(), replace))
        .isInstanceOf(MemoryReviewConflict.class);
    assertThat(reviews.snapshot().products().get(product.entryId()).memory())
        .isEqualTo("Second edit");
    reviews.accept(review.suggestion().id(), review.revision(), replace);
    assertThat(reviews.snapshot().products().get(product.entryId()).memory())
        .isEqualTo("Use the tenant region.");
  }

  @Test
  void overlappingTicketsPublishDifferentRewritesOfTheSameLesson() throws IOException {
    final TicketGitRepoStorage store = tickets.forBoard(board);
    final LessonDbo lesson = memories.lessonsForBoard(board).create("Clock", "Initial advice",
        List.of("Testing"), Optional.empty());
    final TicketId first = implementationTicket(store);
    store.categories().add(first, "Testing", "Tester");
    final String rewrite = EMPTY.replace("\"lessons\":[]", "\"lessons\":[%s]");
    when(harness.start(any())).thenReturn(
        completed(rewrite.formatted(UPDATE.formatted(lesson.entryId(), "Clock", "Freeze time."))),
        completed(QUESTION),
        completed(rewrite.formatted(UPDATE.formatted(lesson.entryId(), "Clock", "Inject time."))),
        completed(MERGED), completed(MERGED));
    run(next(""));
    final TicketInputDbo round = store.input().current(first).orElseThrow();
    final TicketId second = implementationTicket(store);
    store.categories().add(second, "Testing", "Tester");
    run(next(""));
    assertThat(store.metadata(second).status()).isEqualTo(TicketStatus.TEST);
    assertThat(memories.lessonsForBoard(board).find(lesson.entryId()).orElseThrow().content())
        .isEqualTo("Inject time.");

    store.input().answer(first, round.ticketVersion(), round.id(), "Continue");
    run(next(""));
    assertThat(store.metadata(first).status()).isEqualTo(TicketStatus.TEST);
    final MemorySuggestionService reopened = new BoardMemoryManager(boards)
        .suggestionsForBoard(board);
    assertThat(reopened.snapshot().lessons()).containsOnlyKeys(lesson.entryId());
    final LessonDbo current = reopened.snapshot().lessons().get(lesson.entryId());
    assertThat(current.content()).isEqualTo("Freeze time.");
    assertThat(current.origin().ticketId()).isEqualTo(first);
    for (final TicketId ticket : List.of(first, second)) {
      final UUID exchange = store.tested(ticket, 1).orElseThrow().knowledgeExchange().orElseThrow();
      assertThat(store.knowledgeContexts().find(ticket, exchange).orElseThrow().revisions())
          .containsEntry(lesson.entryId(), lesson.revision().toString());
    }
  }

  @Test
  void recoversInterruptedKnowledgePublicationFromTheTestedExchange() throws IOException {
    final TicketGitRepoStorage store = tickets.forBoard(board);
    final TicketId id = implementationTicket(store);
    when(harness.start(any())).thenReturn(completed(IMPLEMENT), completed(MERGED));
    run(next(""));
    final TicketMergeDbo tested = store.tested(id, 1).orElseThrow();
    final UUID exchange = tested.knowledgeExchange().orElseThrow();
    final Path marker = boards.boardCheckoutDirectory(board).resolve(CanaiDirectory.NAME)
        .resolve("knowledge").resolve(exchange.toString()).resolve("published");
    // Simulate losing the worker after the tested checkpoint and before publication.
    Files.delete(marker);
    final MemorySuggestionService reopened = new BoardMemoryManager(boards)
        .suggestionsForBoard(board);
    assertThat(reopened.snapshot().lessons()).isEmpty();
    assertThat(reopened.pending(id)).isEmpty();
    reopened.recover(store);
    reopened.recover(store);
    assertThat(reopened.snapshot().lessons()).hasSize(1);
    assertThat(reopened.pending(id)).hasSize(1);
    assertThat(store.metadata(id).responseVersion()).isOne();
  }

  @Test
  void rejectsARepackagedDecisionAndPreservesExplicitFailureProgress() throws IOException {
    final TicketGitRepoStorage store = tickets.forBoard(board);
    final TicketId id = implementationTicket(store);
    final MemorySuggestionService reviews = memories.suggestionsForBoard(board);
    final UUID rejected = reviews.submit(new MemoryProposal.Create("region.md", List.of("Regions"),
        "TEST with two tenants in different regions."), Optional.of(id));
    reviews.reject(rejected);
    final String failure = """
        {"outcome":"failed","reason":"Cannot build","progress":"Checked dependencies."}
        """;
    when(harness.start(any())).thenReturn(completed(IMPLEMENT), completed(failure));
    run(next(""));
    final TicketBlocker invalid = store.blocker(id).orElseThrow();
    assertThat(invalid.kind()).isEqualTo(TicketBlocker.Kind.INVALID_REPLY);
    store.retryInvalidReply(id, store.metadata(id).version(), invalid.reference());
    run(next(""));
    final TicketBlocker parked = store.blocker(id).orElseThrow();
    assertThat(parked.kind()).isEqualTo(TicketBlocker.Kind.EXECUTION_ERROR);
    assertThat(store.executionExplanation(id, parked.reference()).orElseThrow())
        .contains("Cannot build", "Checked dependencies.");
    assertThat(reviews.pending(id)).isEmpty();
    assertThat(reviews.snapshot().lessons()).isEmpty();
    verify(git, never()).publish(any(), any(), any());
  }

  @ParameterizedTest
  @ValueSource(strings = {"implementation-v1", "implementation-v2", "implementation-v3",
      "implementation-v4"})
  void replaysAPublishedProposalWithoutAnotherImplementationCallOrReview(String version)
      throws IOException {
    final TicketGitRepoStorage store = tickets.forBoard(board);
    final TicketDbo running = store.tickets().saveTicket(create(store, TicketPriority.LOW)
        .toBuilder().status(TicketStatus.RUNNING).ready(false)
        .ticketSubState(Optional.of(TicketStatus.RUNNING.substate().IMPLEMENTING)).build());
    final TicketId id = running.id();
    final TicketLeaseDbo lease = store.leases()
        .claim(running.metadata(), UUID.randomUUID(), Instant.now()).orElseThrow();
    final RenderedPrompt prompt = SavedImplementation.prompt(version);
    final String previous = SavedImplementation.example(version);
    final TicketPromptRequestDbo request = store.startWork(id, running.version(), ENGINE, prompt);
    new TicketExecution(board, store, lease).record(new TicketPromptResponseDbo(
        id, request.id(), true, previous, request.timestamp(), Optional.empty(),
        Optional.empty(), Optional.empty()));
    final PromptReply.Implementation work = (PromptReply.Implementation) prompt
        .validateReply(previous);
    final MemorySuggestionService suggestions = memories.suggestionsForBoard(board);
    for (final MemoryProposal proposal : work.proposedMemories()) {
      if (proposal instanceof MemoryProposal.Update update) {
        memories.forBoard(board).saveMemory(MemoryDbo.draft(update.filename(),
            List.of("Board"), "Previous text."));
      }
    }
    final List<UUID> proposals = suggestions.submitAll(work.proposedMemories(), Optional.of(id));
    for (final UUID proposal : proposals) {
      suggestions.reject(proposal);
    }
    // The worker stopped after submitting the proposal, before the transition to merging.
    when(harness.start(any())).thenReturn(completed(MERGED));
    run(TicketWorkOrder.next(queue.scan(settings.loadScheduling(), Instant.now().plusSeconds(301),
        key -> false), "").orElseThrow());
    verify(harness).start(any());
    assertThat(store.metadata(id).status()).isEqualTo(TicketStatus.TEST);
    assertThat(suggestions.pending(id)).isEmpty();
    assertThat(suggestions.history()).extracting(item -> item.id())
        .containsExactlyInAnyOrderElementsOf(proposals);
    assertThat(suggestions.snapshot().lessons()).isEmpty();
    final TicketMergeDbo tested = reopened().tested(id, 1).orElseThrow();
    assertThat(tested.reportExchange()).isEmpty();
    assertThat(tested.implementation()).contains(new ImplementationRevision(request.id(), SOURCE));
    final UUID merge = store.prompts().history(id).getLast().request().id();
    final JsonNode evidence = mergeOperation(store, id, merge)
        .required("implementationVerification");
    assertThat(evidence.required("exchange").asText()).isEqualTo(request.id().toString());
    assertThat(evidence.required("sourceRef").asText()).isEqualTo(SOURCE);
    assertThat(evidence.required("summary").asText()).isEqualTo(work.summary());
  }

  @Test
  @Tag("native-runtime")
  void importsOnlyReferencedScreenshotsWithTheVerifiedImplementation() throws IOException {
    final TicketGitRepoStorage store = tickets.forBoard(board);
    final TicketId id = implementationTicket(store);
    final String report = EMPTY.replace("\"images\":[]", """
        "video":"Region demo","images":[{"file":"region.png","alt":"Selected region"}]""");
    final List<Path> outputs = new ArrayList<>();
    when(harness.start(any())).thenAnswer(call -> {
      final HarnessRequest request = call.getArgument(0);
      if (request.reportDirectory().isEmpty()) {
        return completed(MERGED);
      }
      final Path directory = request.reportDirectory().orElseThrow();
      assertThat(directory).isDirectory();
      assertThat(directory.startsWith(request.workspace())).isFalse();
      outputs.add(directory);
      Files.writeString(directory.resolve("demo.webm"), "bad recording");
      Files.writeString(directory.resolve("private.txt"), "unrelated feedback");
      if (outputs.size() > 1) {
        final BufferedImage image = new BufferedImage(5, 4, BufferedImage.TYPE_INT_RGB);
        ImageIO.write(image, "png", directory.resolve("region.png").toFile());
      }
      return completed(report);
    });
    run(next(""));
    final TicketDiagnosticDbo invalid = diagnostic(store, id);
    assertThat(invalid.code()).isEqualTo("REPORT_IMAGE_INVALID");
    verify(git, never()).publish(any(), any(), any());
    store.retryInvalidReply(id, store.metadata(id).version(), invalid.id());
    run(next(""));
    final TicketMergeDbo merge = store.tested(id, 1).orElseThrow();
    final UUID exchange = merge.reportExchange().orElseThrow();
    assertThat(outputs).hasSize(2).doesNotHaveDuplicates();
    assertThat(outputs).allSatisfy(path -> assertThat(path.resolve("demo.webm")).doesNotExist());
    assertThat(merge.knowledgeExchange()).isEmpty();
    Files.writeString(outputs.getLast().resolve("region.png"), "modified after import");
    final byte[] png = store.reportImages().png(id, exchange, "region.png");
    assertThat(ImageIO.read(new ByteArrayInputStream(png)).getWidth()).isEqualTo(5);
    assertThatThrownBy(() -> store.reportImages().png(id, exchange, "private.txt"))
        .isInstanceOf(NoSuchElementException.class);
  }

  @Test
  void recoversAnInterruptedImplementationResumeWithTheRecordedProgress() throws IOException {
    final TicketGitRepoStorage store = tickets.forBoard(board);
    final TicketDbo ticket = create(store, TicketPriority.HIGH);
    final List<HarnessRequest> sent = new ArrayList<>();
    when(harness.start(any())).thenAnswer(call -> {
      sent.add(call.getArgument(0));
      return completed(switch (sent.size()) {
        case 1 -> DESIGN;
        case 2 -> QUESTION;
        case 3 -> IMPLEMENT;
        case 4 -> MERGED;
        default -> throw new AssertionError("Unexpected harness attempt");
      });
    });
    run(next(""));
    run(next(""));
    final TicketInputDbo stopped = store.input().current(ticket.id()).orElseThrow();
    final TicketInputDbo answered = store.input().answer(ticket.id(), stopped.ticketVersion(),
        stopped.id(), "Europe");
    final TicketInputDbo resumed =
        store.input().resume(ticket.id(), answered.ticketVersion(), answered.id());
    final RenderedPrompt incomplete = prompts.forBoard(board).render(PromptType.IMPLEMENTATION_RESUME,
        new PromptInput.Saved(ticket.id()));
    store.startWork(ticket.id(), resumed.ticketVersion(), ENGINE, incomplete);
    final TicketWorkCandidate recovered = TicketWorkOrder.next(queue.scan(settings.loadScheduling(),
        Instant.now().plusSeconds(301), key -> false), "").orElseThrow();
    assertThat(recovered.tier()).isEqualTo(Tier.RECOVERY);
    run(recovered);

    assertThat(sent.get(2).workspace()).isEqualTo(sent.get(1).workspace());
    assertThat(sent.get(2).prompt()).contains("Found the settings.", "Europe",
        "implementation-v9");
    assertThat(sent.get(1).reportDirectory().orElseThrow())
        .isNotEqualTo(sent.get(2).reportDirectory().orElseThrow());
    assertThat(sent.getFirst().reportDirectory()).isEmpty();
    assertThat(sent.getLast().reportDirectory()).isEmpty();
    assertThat(store.prompts().history(ticket.id()).get(3).request().type())
        .isEqualTo(PromptType.IMPLEMENTATION_RESUME);
    assertThat(store.metadata(ticket.id()).status()).isSameAs(TicketStatus.TEST);
  }

  @Test
  void rotatesNormalWorkAcrossBoardsAndPrefersEmergencyInput() throws IOException {
    final TicketGitRepoStorage first = tickets.forBoard(board);
    final BoardBaseDbo another = secondBoard();
    final TicketGitRepoStorage second = tickets.forBoard(another);
    final TicketDbo high = create(first, TicketPriority.HIGH);
    create(first, TicketPriority.MEDIUM);
    final TicketDbo low = create(second, TicketPriority.LOW);
    assertThat(next("").ticket().id()).isEqualTo(high.id());
    assertThat(next(board.id()).ticket().id()).isEqualTo(low.id());
    final TicketDbo emergency = create(second, TicketPriority.EMERGENCY);
    assertThat(next("").ticket().id()).isEqualTo(emergency.id());
    final TicketDbo waiting = storeReadyInterview(first, TicketPriority.EMERGENCY);
    assertThat(next("").ticket().id()).isEqualTo(waiting.id());
  }

  @ParameterizedTest
  @ValueSource(ints = {3, 11})
  void reportsOnlyLiveWorkersAsImplementationSlotsChangeHands(int capacity) throws Exception {
    settings.saveAppSettings(settings.loadAppDefaults().toBuilder()
        .writeParallelism(Optional.of(1)).build());
    final TicketGitRepoStorage store = tickets.forBoard(board);
    final List<TicketId> ids = new ArrayList<>();
    for (int index = 0; index < capacity + 2; index++) {
      final TicketDbo design = store.tickets().saveTicket(create(store, TicketPriority.HIGH)
          .toBuilder().status(TicketStatus.RUNNING)
          .ticketSubState(Optional.of(TicketStatus.RUNNING.substate().DESIGNING)).build());
      ids.add(store.finishDesign(design, "Plan").id());
    }
    final StartupChecks startup = mock(StartupChecks.class);
    when(startup.ready()).thenReturn(true);
    final BoardTicketWorkflow hold = spy(workflow);
    final CountDownLatch finishFirst = new CountDownLatch(1);
    final CountDownLatch finishOthers = new CountDownLatch(1);
    final TicketId first = next("").ticket().id();
    doAnswer(call -> {
      final TicketExecution execution = call.getArgument(0);
      if (execution.id().equals(first)) {
        finishFirst.await(10, TimeUnit.SECONDS);
        store.tickets().saveTicket(execution.ticket().toBuilder().status(TicketStatus.TEST)
            .ticketSubState(Optional.empty()).ready(false).build());
      } else {
        finishOthers.await(10, TimeUnit.SECONDS);
      }
      return null;
    }).when(hold).run(any(), any());
    final BoardTicketEngine engine = new BoardTicketEngine(startup, settings, queue,
        hold, admission);
    try {
      engine.poll();
      assertThat(engine.activeTickets(board.id())).containsExactly(first);
      assertThat(engine.activeTickets("other")).isEmpty();
      finishFirst.countDown();
      await().pollDelay(Duration.ZERO).until(() -> engine.activeTickets(board.id()).isEmpty());
      ids.remove(first);
      final TicketId second = next("").ticket().id();
      engine.poll();
      assertThat(engine.activeTickets(board.id())).containsExactly(second);
      settings.saveAppSettings(settings.loadAppDefaults().toBuilder()
          .writeParallelism(Optional.of(capacity)).build());
      engine.poll();
      assertThat(engine.activeTickets(board.id())).hasSize(capacity).isSubsetOf(ids);
      settings.saveAppSettings(settings.loadAppDefaults().toBuilder()
          .writeParallelism(Optional.of(1)).build());
      engine.poll();
      assertThat(engine.activeTickets(board.id())).hasSize(capacity);
    } finally {
      finishFirst.countDown();
      finishOthers.countDown();
      engine.beginDrain();
      engine.awaitIdle();
    }
  }

  @Test
  void addsReservedWorkersWithoutLendingIdleOnesToAnotherBoard() throws Exception {
    settings.saveAppSettings(settings.loadAppDefaults().toBuilder()
        .writeParallelism(Optional.of(10)).build());
    final BoardSettingsDbo defaults = settings.boardOverrides(board);
    final BoardSettingsDbo reserved = defaults.toBuilder().reservedWorkers(3).build();
    settings.saveBoardSettings(board, reserved);
    final BoardBaseDbo other = secondBoard();
    final TicketGitRepoStorage first = tickets.forBoard(board);
    final TicketGitRepoStorage second = tickets.forBoard(other);
    for (int i = 0; i < 14; i++) {
      create(first, TicketPriority.EMERGENCY);
    }
    final CountDownLatch finish = new CountDownLatch(1);
    final BoardTicketEngine engine = holdingEngine(finish, Optional.empty());
    try {
      engine.poll();
      assertThat(engine.activeTickets(board.id())).hasSize(13);
      assertThat(engine.activeTickets(other.id())).isEmpty();

      final TicketId implementation = implementationTicket(second);
      for (int i = 0; i < 4; i++) {
        create(second, TicketPriority.LOW);
      }
      engine.poll();
      assertThat(engine.activeTickets(board.id())).hasSize(13);
      assertThat(engine.activeTickets(other.id())).hasSize(3).contains(implementation);
      assertThat(admission.status().workers()).isEqualTo(16);

      // A reduction drains existing work, even while another board gains a reservation.
      settings.saveBoardSettings(board, defaults);
      settings.saveBoardSettings(other, reserved.toBuilder().reservedWorkers(4).build());
      engine.poll();
      assertThat(engine.activeTickets(board.id())).hasSize(13);
      assertThat(engine.activeTickets(other.id())).hasSize(4);
    } finally {
      finish.countDown();
      engine.beginDrain();
      engine.awaitIdle();
    }
  }

  @Test
  void chargesOutstandingReceiptsAndLiveWorkToTheirOwnBoardFirst() throws Exception {
    final BoardBaseDbo other = secondBoard();
    final TicketGitRepoStorage first = tickets.forBoard(board);
    final TicketGitRepoStorage second = tickets.forBoard(other);
    final TicketId blocked = create(first, TicketPriority.EMERGENCY).id();
    final TicketId waiting = create(first, TicketPriority.HIGH).id();
    final TicketId urgent = create(second, TicketPriority.EMERGENCY).id();
    final AgentClient client = mock(AgentClient.class);
    when(client.canLaunch()).thenReturn(true);
    when(client.outstanding()).thenReturn(List.of(new RunReceiptDbo(UUID.randomUUID(),
        board.id(), blocked.value(), "unmatched", Instant.MAX)));
    final CountDownLatch finish = new CountDownLatch(1);
    final BoardTicketEngine engine = holdingEngine(finish, Optional.of(client));
    try {
      engine.poll();
      assertThat(admission.status().workers()).isZero();
      settings.saveBoardSettings(board, settings.boardOverrides(board).toBuilder()
          .reservedWorkers(1).build());
      engine.poll();
      assertThat(engine.activeTickets(other.id())).containsExactly(urgent);
      assertThat(engine.activeTickets(board.id())).isEmpty();
      settings.saveBoardSettings(other, settings.boardOverrides(other).toBuilder()
          .reservedWorkers(1).build());
      engine.poll();
      assertThat(engine.activeTickets(board.id())).containsExactly(waiting);
      assertThat(first.leases().current(blocked)).isEmpty();
    } finally {
      finish.countDown();
      engine.beginDrain();
      engine.awaitIdle();
    }
  }

  private BoardTicketEngine holdingEngine(CountDownLatch finish, Optional<AgentClient> service)
      throws IOException {
    final BoardTicketWorkflow hold = spy(workflow);
    doAnswer(call -> {
      finish.await(10, TimeUnit.SECONDS);
      return null;
    }).when(hold).run(any(), any());
    final StartupChecks startup = mock(StartupChecks.class);
    when(startup.ready()).thenReturn(true);
    return new BoardTicketEngine(startup, settings, queue, hold, admission, Optional.empty(),
        service);
  }

  @Test
  void limitsOnlyImplementationOnTheSelectedBoardAcrossPolls() throws Exception {
    settings.saveAppSettings(settings.loadAppDefaults().toBuilder()
        .writeParallelism(Optional.of(6)).build());
    final BoardBaseDbo other = secondBoard();
    final TicketGitRepoStorage store = tickets.forBoard(board);
    final TicketGitRepoStorage parallel = tickets.forBoard(other);
    final BoardSettingsDbo defaults = settings.boardOverrides(board);
    settings.saveBoardSettings(board, defaults.toBuilder().singleImplementation(true).build());
    final TicketId waiting = sequential(store, 2);
    final TicketId design = create(store, TicketPriority.LOW).id();
    final TicketId urgent = store.tickets().createTicket(new TicketDraft("Urgent", "",
        TicketPriority.EMERGENCY, true, ENGINE, ENGINE).toBuilder().skipDesign(true).build()).id();
    final TicketId one = implementationTicket(parallel);
    final TicketId two = implementationTicket(parallel);
    final CountDownLatch finish = new CountDownLatch(1);
    final BoardTicketEngine engine = holdingEngine(finish, Optional.empty());
    try {
      engine.poll();
      assertThat(engine.activeTickets(board.id())).containsExactlyInAnyOrder(urgent, design);
      assertThat(engine.activeTickets(other.id())).containsExactlyInAnyOrder(one, two);
      engine.poll();
      assertThat(store.leases().current(waiting)).isEmpty();
      assertThat(store.metadata(waiting).ready()).isTrue();
      settings.saveBoardSettings(board, defaults);
      engine.poll();
      assertThat(engine.activeTickets(board.id()))
          .containsExactlyInAnyOrder(urgent, design, waiting);
    } finally {
      finish.countDown();
      engine.beginDrain();
      engine.awaitIdle();
    }
  }

  @Test
  @Timeout(20)
  void releasesTheImplementationSlotForInputAndQueuesTheAnswerBehindLiveWork() throws Exception {
    settings.saveAppSettings(settings.loadAppDefaults().toBuilder()
        .writeParallelism(Optional.of(3)).build());
    settings.saveBoardSettings(board, settings.boardOverrides(board).toBuilder()
        .singleImplementation(true).build());
    final TicketGitRepoStorage store = tickets.forBoard(board);
    final TicketDbo designed = store.tickets().saveTicket(create(store, TicketPriority.HIGH)
        .toBuilder().status(TicketStatus.RUNNING)
        .ticketSubState(Optional.of(TicketStatus.RUNNING.substate().DESIGNING)).build());
    final TicketId first = store.finishDesign(designed, "Plan").id();
    final TicketId second = implementationTicket(store);
    final ControlledHarness agent = new ControlledHarness(ENGINE);
    final ControlledHarness.Run asking = agent.expectRun();
    final ControlledHarness.Run working = agent.expectRun();
    final ControlledHarness.Run resumed = agent.expectRun();
    when(harness.start(any())).thenAnswer(call -> agent.start(call.getArgument(0)));
    final BoardTicketEngine engine = drainingEngine();
    try {
      engine.poll();
      assertThat(engine.activeTickets(board.id())).containsExactly(first);
      asking.reply(QUESTION);
      await().until(() -> engine.activeTickets(board.id()).isEmpty());
      final TicketInputDbo question = store.input().current(first).orElseThrow();
      engine.poll();
      await().until(() -> pauses.controls(board.id()).containsKey(second));
      store.input().answer(first, question.ticketVersion(), question.id(), "Europe");
      engine.poll();
      assertThat(engine.activeTickets(board.id())).containsExactly(second);
      assertThat(store.leases().current(first)).isEmpty();
      working.reply(QUESTION);
      await().until(() -> engine.activeTickets(board.id()).isEmpty());
      engine.poll();
      await().until(() -> pauses.controls(board.id()).containsKey(first));
      assertThat(agent.calls()).hasSize(3);
      assertThat(agent.calls().getLast().prompt()).contains("Europe");
      resumed.reply(QUESTION);
      await().until(() -> engine.activeTickets(board.id()).isEmpty());
    } finally {
      engine.stop();
      engine.awaitIdle();
    }
  }

  @Test
  void enablingTheLimitWaitsUntilTheCurrentWorkerFinishesHandoff() throws Exception {
    settings.saveAppSettings(settings.loadAppDefaults().toBuilder()
        .writeParallelism(Optional.of(2)).build());
    final TicketGitRepoStorage store = tickets.forBoard(board);
    final TicketId first = implementationTicket(store);
    final CountDownLatch handoff = new CountDownLatch(1);
    final CountDownLatch finish = new CountDownLatch(1);
    doAnswer(call -> {
      handoff.countDown();
      finish.await(15, TimeUnit.SECONDS);
      return TicketStageHooks.Outcome.SUCCEEDED;
    }).when(hooks).run(any(), eq(TicketHook.BEGIN_MANUAL_TEST), anyLong(), any(), any());
    when(harness.start(any())).thenReturn(completed(IMPLEMENT), completed(MERGED),
        completed(QUESTION));
    final BoardTicketEngine engine = drainingEngine();
    try {
      engine.poll();
      assertThat(handoff.await(10, TimeUnit.SECONDS)).isTrue();
      assertThat(store.metadata(first).status()).isSameAs(TicketStatus.TEST);
      settings.saveBoardSettings(board, settings.boardOverrides(board).toBuilder()
          .singleImplementation(true).build());
      final TicketId second = implementationTicket(store);
      engine.poll();
      assertThat(engine.activeTickets(board.id())).containsExactly(first);
      assertThat(store.leases().current(second)).isEmpty();
      assertThat(store.metadata(second).status()).isSameAs(TicketStatus.TODO);
      finish.countDown();
      await().until(() -> engine.activeTickets(board.id()).isEmpty());
      engine.poll();
      await().until(() -> store.input().current(second).isPresent());
    } finally {
      finish.countDown();
      engine.beginDrain();
      engine.awaitIdle();
    }
  }

  @Test
  void detachedImplementationReservesOnlyItsBoardSlotUntilReleased() throws Exception {
    settings.saveAppSettings(settings.loadAppDefaults().toBuilder()
        .writeParallelism(Optional.of(3)).build());
    settings.saveBoardSettings(board, settings.boardOverrides(board).toBuilder()
        .singleImplementation(true).build());
    final TicketGitRepoStorage store = tickets.forBoard(board);
    final TicketDbo first = store.tickets().saveTicket(create(store, TicketPriority.HIGH)
        .toBuilder().status(TicketStatus.RUNNING).ready(false)
        .ticketSubState(Optional.of(TicketStatus.RUNNING.substate().IMPLEMENTING)).build());
    final TicketLeaseDbo lease = store.leases().claim(first.metadata(), UUID.randomUUID(),
        Instant.now()).orElseThrow();
    final UUID exchange = UUID.randomUUID();
    store.leases().reserve(lease, new TicketLeaseDbo.AgentRun(exchange,
        first.version(), 60000, Optional.empty(), Optional.empty()));
    final TicketId waiting = implementationTicket(store);
    final TicketId design = create(store, TicketPriority.LOW).id();
    when(harness.start(any())).thenReturn(completed(QUESTION));
    final BoardTicketEngine engine = drainingEngine();
    try {
      engine.poll();
      await().until(() -> store.input().current(design).isPresent());
      assertThat(store.metadata(waiting).status()).isSameAs(TicketStatus.TODO);
      assertThat(store.leases().current(waiting)).isEmpty();
      store.leases().recorded(lease, exchange);
      store.leases().release(lease);
      engine.poll();
      await().until(() -> store.input().current(waiting).isPresent());
      assertThat(store.prompts().history(first.id())).isEmpty();
    } finally {
      engine.beginDrain();
      engine.awaitIdle();
    }
  }

  @Test
  void sharesWriteSlotsAcrossDesignAndImplementationAsTheLimitChanges() throws Exception {
    final TicketDraft draft = new TicketDraft("Write", "", TicketPriority.HIGH, true,
        ENGINE, ENGINE).toBuilder().skipDesign(true).build();
    settings.saveAppSettings(settings.loadAppDefaults().toBuilder()
        .writeParallelism(Optional.of(1)).readOnlyParallelism(Optional.of(5)).build());
    final TicketGitRepoStorage store = tickets.forBoard(board);
    final TicketDbo design = create(store, TicketPriority.EMERGENCY);
    final TicketDbo waiting = create(store, TicketPriority.LOW);
    final TicketDbo first = store.tickets().createTicket(draft);
    final TicketGitRepoStorage other = tickets.forBoard(secondBoard());
    final TicketDbo second = other.tickets().createTicket(draft);
    final StartupChecks startup = mock(StartupChecks.class);
    when(startup.ready()).thenReturn(true);
    final BoardTicketWorkflow hold = spy(workflow);
    final CountDownLatch release = new CountDownLatch(1);
    doAnswer(call -> {
      release.await(5, TimeUnit.SECONDS);
      return null;
    }).when(hold).run(any(), any());
    final BoardTicketEngine engine = new BoardTicketEngine(startup, settings, queue,
        hold, admission);
    try {
      engine.poll();
      assertThat(store.leases().current(design.id())).isPresent();
      assertThat(store.leases().current(waiting.id())).isEmpty();
      engine.poll();
      assertThat(store.leases().current(first.id())).isEmpty();
      assertThat(other.leases().current(second.id())).isEmpty();
      settings.saveAppSettings(settings.loadAppDefaults().toBuilder()
          .writeParallelism(Optional.of(2)).build());
      final WorkSettingsService work = new WorkSettingsService(runtime,
          new YamlSettingsStore(RepositoryYaml.builder().build()), admission);
      final Instant heartbeat = store.leases().current(design.id()).orElseThrow().heartbeat();
      work.save(new WorkSettingsDbo(true, true, "Maintenance"));
      engine.poll();
      assertThat(store.leases().current(design.id()).orElseThrow().heartbeat()).isAfter(heartbeat);
      assertThat(store.leases().current(first.id())).isEmpty();
      assertThat(other.leases().current(second.id())).isEmpty();
      work.save(new WorkSettingsDbo(false, true, ""));
      engine.poll();
      assertThat(store.leases().current(first.id())).isPresent();
      assertThat(other.leases().current(second.id())).isEmpty();
      settings.saveAppSettings(settings.loadAppDefaults().toBuilder()
          .writeParallelism(Optional.of(3)).build());
      engine.poll();
      assertThat(other.leases().current(second.id())).isPresent();
      assertThat(store.leases().current(waiting.id())).isEmpty();
    } finally {
      release.countDown();
      engine.beginDrain();
      engine.awaitIdle();
    }
  }

  @Test
  @Timeout(15)
  void offersIdleTimeOnlyAfterWorkersExitAndBeforeRestartPreparation() throws Exception {
    settings.saveAppSettings(settings.loadAppDefaults().toBuilder()
        .writeParallelism(Optional.of(2)).build());
    final TicketGitRepoStorage store = tickets.forBoard(board);
    final TicketId base = create(store, TicketPriority.HIGH).id();
    dependent(store, "Blocked", false, base);
    final ControlledHarness agent = new ControlledHarness(ENGINE);
    final ControlledHarness.Run reply = agent.expectRun();
    when(harness.start(any())).thenAnswer(call -> agent.start(call.getArgument(0)));
    final StartupChecks startup = mock(StartupChecks.class);
    when(startup.ready()).thenReturn(true);
    final DreamWorker dreams = mock(DreamWorker.class);
    final BoardTicketEngine engine = new BoardTicketEngine(startup, settings, queue, workflow,
        admission, Optional.of(dreams), Optional.empty());
    try {
      engine.poll();
      assertThat(engine.activeTickets(board.id())).containsExactly(base);
      engine.poll();
      verify(dreams, never()).idle(any());
      reply.reply(QUESTION);
      await().pollDelay(Duration.ZERO).until(() -> admission.status().workers() == 0);
      assertThat(agent.calls()).hasSize(1);
      engine.poll();
      verify(dreams).idle(any());
      engine.prepare();
      engine.poll();
      verify(dreams, times(1)).idle(any());
      assertThat(store.input().current(base)).isPresent();
    } finally {
      reply.cancel();
      engine.stop();
    }
  }

  @Test
  @Timeout(15)
  void stopsOnlyTheSelectedTurnAndKeepsItPausedUntilExplicitResume() throws Exception {
    final TicketGitRepoStorage store = tickets.forBoard(board);
    final TicketId id = create(store, TicketPriority.HIGH).id();
    final ControlledHarness agent = new ControlledHarness(ENGINE);
    final ControlledHarness.Run first = agent.expectRun();
    final ControlledHarness.Run second = agent.expectRun();
    when(harness.start(any())).thenAnswer(call -> agent.start(call.getArgument(0)));
    final BoardTicketEngine engine = drainingEngine();
    try {
      engine.poll();
      await().until(() -> pauses.controls(board.id()).containsKey(id));
      final UUID exchange = pauses.controls(board.id()).get(id).exchange();
      assertThatThrownBy(() -> pauses.request("other", id, exchange))
          .isInstanceOf(TicketOptimisticLockingException.class);
      assertThat(first.cancellationRequested()).isFalse();
      pauses.request(board.id(), id, exchange);
      assertThat(first.cancellationRequested()).isTrue();
      assertThat(pauses.controls(board.id()).get(id).stopping()).isTrue();
      assertThat(engine.activeTickets(board.id())).contains(id);
      assertThat(store.pausedExchange(id)).isEmpty();
      first.fail(new AgentException("Stopped"));
      await().until(() -> admission.status().workers() == 0);
      final TicketGitRepoStorage reopened = new TicketGitRepoStorage(store.checkout(),
          new IdGenerator(), Clock.systemUTC(), () -> settings.loadTicketDefaults(board));
      assertThat(reopened.pausedExchange(id)).contains(exchange);
      assertThat(reopened.blocker(id)).isEmpty();
      assertThat(reopened.timeLog().history(id).getLast().phase())
          .isEqualTo(TicketTimeDbo.Phase.PAUSED);
      assertThat(queue.scan(settings.loadScheduling(), Instant.now().plus(Duration.ofDays(1)),
          key -> false)).isEmpty();
      final long version = store.metadata(id).version();
      store.resumePaused(id, version, exchange);
      assertThatThrownBy(() -> store.resumePaused(id, version, exchange))
          .isInstanceOf(TicketOptimisticLockingException.class);
      engine.poll();
      await().until(() -> pauses.controls(board.id()).containsKey(id));
      assertThatThrownBy(() -> pauses.request(board.id(), id, exchange))
          .isInstanceOf(TicketOptimisticLockingException.class);
      assertThat(second.cancellationRequested()).isFalse();
      second.reply(QUESTION);
      await().until(() -> admission.status().workers() == 0);
      assertThat(store.input().current(id)).isPresent();
      assertThat(store.prompts().history(id)).hasSize(2);
    } finally {
      engine.stop();
    }
  }

  @Test
  @Timeout(30)
  void preservesAStopDuringManagedImplementationHandover() throws Exception {
    final TicketGitRepoStorage store = tickets.forBoard(board);
    final TicketId id = implementationTicket(store);
    final StartupChecks startup = mock(StartupChecks.class);
    when(startup.ready()).thenReturn(true);
    final AgentFixture service = new AgentFixture(home.resolve("service"), harness);
    final AgentClient client = service.connect(admission, settings);
    final ControlledHarness.Run run = new ControlledHarness(ENGINE).expectRun();
    when(harness.start(any())).thenReturn(run);
    final BoardTicketEngine original = new BoardTicketEngine(startup, settings, queue, workflow,
        admission, Optional.empty(), Optional.of(client));
    try {
      original.poll();
      await().until(() -> pauses.controls(board.id()).containsKey(id));
      final UUID exchange = pauses.controls(board.id()).get(id).exchange();
      pauses.request(board.id(), id, exchange);
      assertThat(run.cancellationRequested()).isTrue();
      final WorkDrain drain = new WorkDrain(Optional.of(original), admission, runs, List.of());
      drain.prepare();
      drain.checkpoint();
      run.fail(new AgentException("Stopped"));
      final RestartAdmission replacement = new RestartAdmission();
      final AgentClient active = service.connect(replacement, settings);
      final BoardTicketEngine resumed = new BoardTicketEngine(startup, settings, queue, workflow,
          replacement, Optional.empty(), Optional.of(active));
      try {
        resumed.poll();
        await().until(() -> store.leases().current(id).isEmpty());
        assertThat(active.outstanding()).isEmpty();
        assertThat(store.pausedExchange(id)).contains(exchange);
        assertThat(store.blocker(id)).isEmpty();
        resumed.poll();
        verify(harness).start(any());
      } finally {
        resumed.stop();
      }
    } finally {
      original.stop();
    }
  }

  private BoardTicketEngine drainingEngine() {
    final StartupChecks startup = mock(StartupChecks.class);
    when(startup.ready()).thenReturn(true);
    return new BoardTicketEngine(startup, settings, queue, workflow, admission);
  }

  @ParameterizedTest
  @ValueSource(booleans = {true, false})
  @Timeout(60)
  void queuesDependenciesForTheReplacementWithOneSlot(boolean upgrade) throws Exception {
    final TicketGitRepoStorage store = tickets.forBoard(board);
    final TicketId base = create(store, TicketPriority.HIGH).id();
    final TicketId child = dependent(store, "Needs base", true, base);
    final TicketId blocked = dependent(store, "Needs child", false, child);
    final TicketId independent = create(store, TicketPriority.LOW).id();
    when(merges.testing(any(), eq(BASE), eq(BASE), eq(HEAD))).thenReturn(Membership.RETAINED);
    when(harness.start(any())).thenReturn(completed(DESIGN), completed(EMPTY), completed(MERGED),
        completed(QUESTION), completed(QUESTION));
    final BoardTicketEngine engine = drainingEngine();
    try {
      final WorkDrain drain = new WorkDrain(Optional.of(engine), admission, runs, List.of());
      if (upgrade) {
        admission.reserveUpgrade().orElseThrow();
        drain.prepareStop();
      } else {
        drain.prepare();
      }
      drain.checkpoint();
      verify(harness, never()).start(any());
      final RestartAdmission replacement = new RestartAdmission();
      final StartupChecks startup = mock(StartupChecks.class);
      when(startup.ready()).thenReturn(true);
      final BoardTicketEngine resumed = new BoardTicketEngine(startup, settings, queue, workflow,
          replacement);
      try {
        await("prerequisite reaches manual test").atMost(Duration.ofSeconds(25)).until(() -> {
          resumed.poll();
          assertThat(replacement.status().workers()).isLessThanOrEqualTo(1);
          return store.metadata(base).status() == TicketStatus.TEST;
        });
        await("both eligible tickets run").atMost(Duration.ofSeconds(25)).until(() -> {
          resumed.poll();
          assertThat(replacement.status().workers()).isLessThanOrEqualTo(1);
          return store.input().current(child).isPresent()
              && store.input().current(independent).isPresent();
        });
      } finally {
        resumed.beginDrain();
        resumed.awaitIdle();
      }
      assertThat(store.metadata(base).status()).isEqualTo(TicketStatus.TEST);
      assertThat(store.input().current(child)).isPresent();
      assertThat(store.input().current(independent)).isPresent();
      assertThat(store.metadata(blocked).status()).isEqualTo(TicketStatus.TODO);
      assertThat(store.metadata(blocked).ready()).isTrue();
      assertThat(admission.status().workers()).isZero();
      verify(harness, times(5)).start(any());
    } finally {
      engine.stop();
    }
  }

  @ParameterizedTest
  @ValueSource(booleans = {true, false})
  @Timeout(20)
  void handsOverBothBoardsWithoutStartingQueuedWorkOrContinuations(boolean upgrade)
      throws Exception {
    final TicketGitRepoStorage other = tickets.forBoard(secondBoard());
    final TicketGitRepoStorage store = tickets.forBoard(board);
    settings.saveAppSettings(settings.loadAppDefaults().toBuilder()
        .writeParallelism(Optional.of(2)).build());
    final TicketId current = create(other, TicketPriority.HIGH).id();
    final TicketId design = create(store, TicketPriority.HIGH).id();
    final CountDownLatch started = new CountDownLatch(2);
    final CompletableFuture<HarnessResult> finishCurrent = new CompletableFuture<>();
    final CompletableFuture<HarnessResult> finishDesign = new CompletableFuture<>();
    when(harness.start(any())).thenAnswer(call -> {
      final HarnessRequest request = call.getArgument(0);
      if (request.access() == Access.READ_ONLY) {
        final HarnessRun run = mock(HarnessRun.class);
        when(run.completion()).thenReturn(request.prompt().contains(current.value())
            ? finishCurrent : finishDesign);
        started.countDown();
        return run;
      }
      return completed(QUESTION);
    });
    final BoardTicketEngine engine = drainingEngine();
    final WorkDrain drain = new WorkDrain(Optional.of(engine), admission, runs, List.of());
    try (final ExecutorService waiter = Executors.newVirtualThreadPerTaskExecutor()) {
      try {
        engine.poll();
        assertThat(started.await(5, TimeUnit.SECONDS)).isTrue();
        final TicketId deferred = create(other, TicketPriority.EMERGENCY).id();
        final TicketId waiting = implementationTicket(store);
        if (upgrade) {
          admission.reserveUpgrade().orElseThrow();
        }
        final Future<?> prepared = waiter.submit(() -> {
          if (upgrade) {
            drain.prepareStop();
          } else {
            drain.prepare();
          }
          return null;
        });
        await().until(() -> admission.status().phase() == RestartAdmission.Phase.TICKETS);
        assertThat(admission.status().handover()).isEqualTo(!upgrade);
        assertThat(admission.status().workers()).isEqualTo(2);
        final TicketId late = create(store, TicketPriority.EMERGENCY).id();
        final Instant heartbeat = other.leases().current(current).orElseThrow().heartbeat();
        engine.poll();
        assertThat(other.leases().current(current).orElseThrow().heartbeat()).isAfter(heartbeat);
        assertThat(store.leases().current(waiting)).isEmpty();
        finishDesign.complete(new HarnessResult(DESIGN, Optional.empty(), Optional.empty()));
        await().until(() -> store.leases().current(design).isEmpty());
        engine.poll();
        assertThat(store.metadata(design).ready()).isTrue();
        assertThat(store.input().current(waiting)).isEmpty();
        assertThat(prepared.isDone()).isFalse();
        finishCurrent.complete(new HarnessResult(DESIGN, Optional.empty(), Optional.empty()));
        prepared.get(5, TimeUnit.SECONDS);
        assertThat(other.metadata(current).ready()).isTrue();
        assertThat(other.metadata(deferred).status()).isEqualTo(TicketStatus.TODO);
        assertThat(store.metadata(late).status()).isEqualTo(TicketStatus.TODO);
        verify(harness, times(2)).start(any());
        drain.checkpoint();
      } finally {
        finishCurrent.cancel(false);
        finishDesign.cancel(false);
        engine.stop();
      }
    }
  }

  @ParameterizedTest
  @ValueSource(booleans = {true, false})
  @Timeout(15)
  void queuedWorkNeverBypassesPauseOrStandaloneShutdown(boolean managed) throws Exception {
    final TicketGitRepoStorage store = tickets.forBoard(board);
    final TicketId queued = create(store, TicketPriority.EMERGENCY).id();
    final BoardTicketEngine engine = drainingEngine();
    final WorkDrain drain = new WorkDrain(Optional.of(engine), admission, runs, List.of());
    try {
      if (managed) {
        new WorkSettingsService(runtime,
            new YamlSettingsStore(RepositoryYaml.builder().build()), admission)
            .save(new WorkSettingsDbo(true, true, "Maintenance"));
        drain.prepare();
        assertThat(admission.status().paused()).isTrue();
        drain.checkpoint();
      } else {
        drain.drain();
      }
      assertThat(store.metadata(queued).ready()).isTrue();
      assertThat(admission.reconciliation()).isEmpty();
      verify(harness, never()).start(any());
    } finally {
      engine.stop();
    }
  }

  @Test
  @Timeout(20)
  @Tag("native-runtime")
  void preparationLeavesQueuedWorkForTheReplacementAgentService() throws Exception {
    final TicketGitRepoStorage store = tickets.forBoard(board);
    final TicketId id = create(store, TicketPriority.HIGH).id();
    final StartupChecks startup = mock(StartupChecks.class);
    when(startup.ready()).thenReturn(true);
    final AgentFixture service = new AgentFixture(home.resolve("service"), harness);
    final AgentClient client = service.connect(admission, settings);
    when(harness.start(any())).thenReturn(completed(DESIGN), completed(QUESTION));
    final BoardTicketEngine engine = new BoardTicketEngine(startup, settings, queue, workflow,
        admission, Optional.empty(), Optional.of(client));
    try {
      new WorkDrain(Optional.of(engine), admission, runs, List.of()).prepare();
      engine.poll();
      assertThat(store.metadata(id).ready()).isTrue();
      assertThat(client.outstanding()).isEmpty();
      verify(harness, never()).start(any());
    } finally {
      engine.stop();
    }
  }

  @Test
  @Tag("native-runtime")
  void implementationFinishingInTheGapAdvancesOnceWithItsOriginalUsageAndReport()
      throws Exception {
    final TicketGitRepoStorage store = tickets.forBoard(board);
    final TicketId id = implementationTicket(store);
    final StartupChecks startup = mock(StartupChecks.class);
    when(startup.ready()).thenReturn(true);
    final AgentFixture service = new AgentFixture(home.resolve("service"), harness);
    final AgentClient client = service.connect(admission, settings);
    final CompletableFuture<HarnessResult> reply = new CompletableFuture<>();
    final HarnessRun run = mock(HarnessRun.class);
    final TokenUsage usage = new TokenUsage(420, OptionalLong.of(29), 89);
    final RunTiming timing = new RunTiming(500, 32, 10, OptionalLong.of(200), OptionalLong.empty());
    when(run.timing()).thenReturn(Optional.of(timing));
    when(run.completion()).thenReturn(reply);
    when(harness.start(any())).thenReturn(run, completed(MERGED));
    final BoardTicketEngine original = new BoardTicketEngine(startup, settings, queue, workflow,
        admission, Optional.empty(), Optional.of(client));
    final WorkDrain drain = new WorkDrain(Optional.of(original), admission, runs, List.of());
    try {
      original.poll();
      await().until(() -> client.outstanding().size() == 1);
      final UUID exchange = client.outstanding().getFirst().id();
      drain.prepare();
      drain.checkpoint();
      reply.complete(new HarnessResult(EMPTY, Optional.of(ENGINE), Optional.of(usage)));
      final RestartAdmission replacement = new RestartAdmission();
      final AgentClient active = service.connect(replacement, settings);
      final BoardTicketEngine resumed = new BoardTicketEngine(startup, settings, queue, workflow,
          replacement, Optional.empty(), Optional.of(active));
      try {
        resumed.poll();
        new WorkDrain(Optional.of(resumed), replacement, runs, List.of()).prepareStop();
        final TicketPromptResponseDbo saved = store.promptResponses().find(id, exchange)
            .orElseThrow();
        assertThat(saved.tokenUse()).contains(usage);
        assertThat(saved.timing()).contains(timing);
        assertThat(store.prompts().history(id)).extracting(item -> item.request().type())
            .containsExactly(PromptType.IMPLEMENTATION, PromptType.MERGE);
        assertThat(store.metadata(id).status()).isEqualTo(TicketStatus.TEST);
        assertThat(store.tested(id, 1).orElseThrow().reportExchange()).contains(exchange);
        assertThat(active.outstanding()).isEmpty();
        verify(harness, times(2)).start(any());
        verify(hooks).run(any(), eq(TicketHook.BEGIN_IMPLEMENTATION), anyLong(), any(), any());
        verify(git).verifyImplementation(any(), any());
        verify(git, never()).pending(any());
        verify(run, never()).cancel();
      } finally {
        resumed.stop();
      }
    } finally {
      reply.cancel(false);
      original.stop();
    }
  }

  @Test
  @Tag("native-runtime")
  void handoverAdoptsBothBoardsBeforeSchedulingAndCollectsAnEarlyReply() throws Exception {
    settings.saveAppSettings(settings.loadAppDefaults().toBuilder()
        .writeParallelism(Optional.of(2)).build());
    final TicketGitRepoStorage first = tickets.forBoard(board);
    final TicketGitRepoStorage second = tickets.forBoard(secondBoard());
    final TicketId one = create(first, TicketPriority.MEDIUM).id();
    final TicketId two = create(second, TicketPriority.MEDIUM).id();
    final StartupChecks startup = mock(StartupChecks.class);
    when(startup.ready()).thenReturn(true);
    final AgentFixture service = new AgentFixture(home.resolve("service"), harness);
    final AgentClient client = service.connect(admission, settings);
    final CompletableFuture<HarnessResult> reply = new CompletableFuture<>();
    final HarnessRun run = mock(HarnessRun.class);
    when(run.completion()).thenReturn(reply);
    when(run.progress()).thenReturn(OptionalInt.of(55));
    when(harness.start(any())).thenReturn(run);
    final BoardTicketEngine original = new BoardTicketEngine(startup, settings, queue, workflow,
        admission, Optional.empty(), Optional.of(client));
    final RestartAdmission replacement = new RestartAdmission();
    final WorkDrain drain = new WorkDrain(Optional.of(original), admission, runs, List.of());
    try {
      original.poll();
      await().until(() -> client.outstanding().size() == 2);
      final UUID exchange = first.leases().current(one).orElseThrow().agent().orElseThrow()
          .exchange();
      final TicketLeaseDbo stale = first.leases().current(one).orElseThrow();
      drain.prepare();
      drain.checkpoint();
      assertThat(reply).isNotDone();
      final TicketId waiting = create(first, TicketPriority.EMERGENCY).id();
      final AgentClient next = service.connect(replacement, settings);
      final BoardTicketEngine resumed = new BoardTicketEngine(startup, settings, queue, workflow,
          replacement, Optional.empty(), Optional.of(next));
      try {
        resumed.poll();
        assertThat(first.leases().current(waiting)).isEmpty();
        assertThat(resumed.activeTickets("one")).containsExactly(one);
        assertThat(resumed.activeTickets("two")).containsExactly(two);
        await().until(() -> progress.forBoard("two").containsKey(two.value()));
        assertThat(progress.forBoard("two").get(two.value()).percent()).isEqualTo(55);
        assertThatThrownBy(() -> first.leases().check(stale))
            .isInstanceOf(TicketOptimisticLockingException.class);
        final WorkDrain again = new WorkDrain(Optional.of(resumed), replacement, runs, List.of());
        again.prepare();
        reply.complete(new HarnessResult(QUESTION, Optional.of(ENGINE), Optional.empty()));
        again.checkpoint();
        final RestartAdmission rollback = new RestartAdmission();
        final AgentClient active = service.connect(rollback, settings);
        final BoardTicketEngine restored = new BoardTicketEngine(startup, settings, queue, workflow,
            rollback, Optional.empty(), Optional.of(active));
        try {
          restored.poll();
          new WorkDrain(Optional.of(restored), rollback, runs, List.of()).drain();
          assertThat(first.input().current(one)).isPresent();
          assertThat(second.input().current(two)).isPresent();
          assertThat(first.prompts().history(one)).hasSize(1);
          assertThat(first.promptResponses().find(one, exchange)).isPresent();
          assertThat(first.preparations().list(one)).singleElement().satisfies(item -> {
            assertThat(item.id()).isEqualTo(exchange);
            assertThat(item.timing().milliseconds()).containsKeys(Preparation.Phase.FETCH,
                Preparation.Phase.INVOCATION, Preparation.Phase.LAUNCH);
          });
          assertThat(active.outstanding()).isEmpty();
          verify(harness, times(2)).start(any());
          verify(run, never()).cancel();
        } finally {
          restored.stop();
        }
      } finally {
        resumed.stop();
      }
    } finally {
      reply.cancel(false);
      original.stop();
    }
  }

  @ParameterizedTest
  @ValueSource(booleans = {false, true})
  void drainKeepsLeasesAliveUntilHarnessRepliesAreSavedAcrossBoards(boolean managed)
      throws Exception {
    settings.saveAppSettings(settings.loadAppDefaults().toBuilder()
        .writeParallelism(Optional.of(2)).readOnlyParallelism(Optional.of(1)).build());
    final TicketGitRepoStorage first = tickets.forBoard(board);
    final TicketGitRepoStorage second = tickets.forBoard(secondBoard());
    final TicketId one = create(first, TicketPriority.MEDIUM).id();
    final TicketId two = create(second, TicketPriority.MEDIUM).id();
    final CountDownLatch active = new CountDownLatch(2);
    final CompletableFuture<HarnessResult> reply = new CompletableFuture<>();
    final HarnessRun run = mock(HarnessRun.class);
    when(run.completion()).thenReturn(reply);
    when(run.progress()).thenReturn(OptionalInt.of(55));
    final RunTiming timing = new RunTiming(80, 15, 5, OptionalLong.of(42), OptionalLong.empty());
    when(run.timing()).thenReturn(Optional.of(timing));
    when(harness.start(any())).thenAnswer(call -> {
      active.countDown();
      return run;
    });
    final StartupChecks startup = mock(StartupChecks.class);
    when(startup.ready()).thenReturn(true);
    final BoardTicketEngine engine = new BoardTicketEngine(startup, settings, queue,
        workflow, admission);
    final WorkDrain drain = new WorkDrain(Optional.of(engine), admission, runs, List.of());
    try (final ExecutorService waiter = Executors.newVirtualThreadPerTaskExecutor()) {
      try {
        engine.poll();
        assertThat(active.await(5, TimeUnit.SECONDS)).isTrue();
        await().atMost(Duration.ofSeconds(5)).untilAsserted(() ->
            assertThat(progress.forBoard(board.id())).containsOnlyKeys(one.value()));
        assertThat(progress.forBoard(board.id()).get(one.value()))
            .isEqualTo(new TicketProgress.Estimate(PromptType.DESIGN, 55, null,
                first.prompts().history(one).getFirst().request().timestamp().toInstant()
                    .toEpochMilli()));
        final Instant heartbeat = first.leases().current(one).orElseThrow().heartbeat();
        final Future<?> stopped = waiter.submit(() -> {
          if (managed) {
            drain.prepare();
          } else {
            drain.drain();
          }
          return null;
        });
        await().atMost(Duration.ofSeconds(5))
            .until(() -> admission.status().phase() == Phase.TICKETS);
        assertThat(admission.status().workers()).isEqualTo(2);
        final TicketId queued;
        try (final RestartAdmission.Permit write = admission.write().orElseThrow()) {
          queued = create(first, TicketPriority.EMERGENCY).id();
        }
        engine.poll();
        assertThat(first.metadata(queued).ready()).isTrue();
        assertThat(first.leases().current(queued)).isEmpty();
        assertThat(first.leases().current(one).orElseThrow().heartbeat()).isAfter(heartbeat);
        assertThatThrownBy(() -> stopped.get(100, TimeUnit.MILLISECONDS))
            .isInstanceOf(TimeoutException.class);
        reply.complete(new HarnessResult(QUESTION, Optional.of(ENGINE), Optional.empty()));
        stopped.get(5, TimeUnit.SECONDS);
        assertThat(first.input().current(one)).isPresent();
        assertThat(first.prompts().history(one).getFirst().response().orElseThrow().timing())
            .contains(timing);
        assertThat(second.input().current(two)).isPresent();
        assertThat(progress.forBoard(board.id())).isEmpty();
        assertThat(progress.forBoard("two")).isEmpty();
        assertThat(first.leases().current(one)).isEmpty();
        assertThat(second.leases().current(two)).isEmpty();
        verify(run, never()).cancel();
        if (managed) {
          try (final RestartAdmission.Permit write = admission.write().orElseThrow()) {
            engine.poll();
            assertThat(first.leases().current(queued)).isEmpty();
            verify(harness, times(2)).start(any());
          }
          drain.checkpoint();
        }
        assertThat(admission.write()).isEmpty();
        final BoardTicketWorkflow resumed = spy(workflow);
        doAnswer(call -> null).when(resumed).run(any(), any());
        final BoardTicketEngine restarted = new BoardTicketEngine(startup, settings, queue,
            resumed, new RestartAdmission());
        try {
          restarted.poll();
          restarted.beginDrain();
          restarted.awaitIdle();
          verify(resumed).run(any(), argThat(ticket -> ticket.id().equals(queued)));
        } finally {
          restarted.stop();
        }
      } finally {
        reply.cancel(false);
        engine.stop();
      }
    }
  }

  @Test
  void recordsOnlyTheExitStatusFromWrappedHarnessFailures() throws IOException {
    final TicketGitRepoStorage store = tickets.forBoard(board);
    final TicketId id = implementationTicket(store);
    final HarnessRun failed = mock(HarnessRun.class);
    when(failed.completion()).thenReturn(CompletableFuture.failedFuture(
        new AgentExitException(17, "RAW_LOG /home/private password=secret")));
    when(harness.start(any())).thenReturn(failed);
    run(next(""));
    final TicketDiagnosticDbo diagnostic = diagnostic(store, id);
    assertThat(diagnostic.code()).isEqualTo("HARNESS_EXIT_FAILED");
    assertThat(diagnostic.observed()).contains("17");
    assertThat(diagnostic.toString()).doesNotContain("RAW_LOG", "/home", "password", "secret");
    assertThat(store.promptResponses().find(id, diagnostic.id()).orElseThrow().message())
        .isEqualTo(diagnostic.observed());
  }

  @Test
  void drainWaitsForTimedOutHarnessToFinishStoppingAfterTheWorkerReturns() throws Exception {
    final TicketGitRepoStorage store = tickets.forBoard(board);
    final TicketId ticket = create(store, TicketPriority.HIGH).id();
    final CompletableFuture<HarnessResult> stopped = new CompletableFuture<>();
    final HarnessRun run = mock(HarnessRun.class);
    when(run.completion()).thenReturn(stopped);
    final RunTiming timing = new RunTiming(10, 3, 0, OptionalLong.empty(), OptionalLong.empty());
    final List<ActivityInterval> intervals = List.of(
        new ActivityInterval(0, 7, AgentActivity.RESEARCHING, Source.REPORTED),
        new ActivityInterval(7, 10, AgentActivity.RUNNING_TESTS, Source.MEASURED));
    when(run.measurement()).thenReturn(Optional.of(new RunMeasurement(timing, intervals)));
    when(harness.start(any())).thenReturn(run);
    when(harness.runTimeout()).thenReturn(Duration.ofMillis(10));
    run(next(""));
    verify(run).cancel();
    assertThat(diagnostic(store, ticket).code()).isEqualTo("HARNESS_TIMEOUT");
    assertThat(store.display().activities().list(ticket)).extracting(row -> row.interval())
        .containsExactlyInAnyOrderElementsOf(intervals);
    assertThat(store.prompts().history(ticket).getFirst().response().orElseThrow().timing())
        .contains(timing);
    assertThat(store.leases().current(ticket)).isEmpty();
    final WorkDrain drain = new WorkDrain(Optional.empty(), admission, runs, List.of());
    try (final ExecutorService waiter = Executors.newVirtualThreadPerTaskExecutor()) {
      final Future<?> idle = waiter.submit(() -> {
        drain.drain();
        return null;
      });
      try {
        assertThatThrownBy(() -> idle.get(100, TimeUnit.MILLISECONDS))
            .isInstanceOf(TimeoutException.class);
      } finally {
        stopped.cancel(false);
      }
      idle.get(5, TimeUnit.SECONDS);
    }
  }

  @Test
  void automaticallyReworksTheFailedMergeThenVerifiesANewSource() throws IOException {
    final TicketGitRepoStorage store = tickets.forBoard(board);
    final TicketId id = create(store, TicketPriority.HIGH).id();
    final String corrected = "e".repeat(40);
    when(harness.start(any())).thenReturn(completed(DESIGN),
        completed(IMPLEMENT.replace("tenant", "superseded")
            .replace("Unit tests passed.", "Original checks passed.")),
        completed(BUILD_CONFLICT), completed(IMPLEMENT), completed(MERGED));
    when(git.publish(any(), any(), anyString())).thenReturn(SOURCE, corrected);
    run(next(""));
    run(next(""));
    final UUID failed = store.prompts().history(id).getLast().request().id();
    assertThat(store.blocker(id)).isEmpty();
    assertThat(store.metadata(id).ticketSubState())
        .contains(TicketStatus.RUNNING.substate().IMPLEMENTING);
    assertThat(store.metadata(id).ready()).isTrue();
    assertThat(store.metadata(id).responseVersion()).isZero();
    final TicketMergeDbo original = store.merges().find(id, TicketMergeDbo.key(id)).orElseThrow();
    assertThat(original.reworkExchange()).contains(failed);
    assertThat(store.prompts().diagnostic(id, failed).orElseThrow().code())
        .isEqualTo("BUILD_CONFLICT");
    assertThat(original.source()).isEqualTo(SOURCE);
    assertThat(original.inputs().orElseThrow().target()).isEqualTo(BASE);
    assertThat(store.executionExplanation(id, failed))
        .contains("Duplicate field.\n\nChecked build.");
    verify(merges, never()).verify(any(), any(), any(), any());
    verify(merges, never()).publish(any(), any(), any(), any());
    when(sync.refresh(any(), any(), anyString()))
        .thenReturn(new Heads(Optional.of(HEAD)));
    final String verified = "9".repeat(40);
    when(merges.fetch(any(), any(), eq("test"))).thenReturn(HEAD);
    when(merges.verify(any(), any(), any(), any())).thenReturn(verified);
    prepareRework(HEAD);
    run(next(""));
    verify(git).rework(any(), any(), eq(original.inputs().orElseThrow()), eq(HEAD));
    verify(git).verifyImplementation(any(), argThat(checkout ->
        checkout.head().equals(SOURCE) && checkout.reworkTarget().equals(Optional.of(HEAD))));
    final List<TicketPromptExchange> history = store.prompts().history(id);
    assertThat(history).extracting(entry -> entry.request().type()).containsExactly(
        PromptType.DESIGN, PromptType.IMPLEMENTATION, PromptType.MERGE,
        PromptType.IMPLEMENTATION_RESUME, PromptType.MERGE);
    assertThat(store.prompts().find(id, history.get(3).request().id()).orElseThrow().message())
        .contains("Duplicate field.", "Checked build.", SOURCE, HEAD,
            "production code, tests and fixtures even outside conflicted files",
            "Preserve the intent and coverage of existing tests",
            "fix the underlying failure");
    assertThat(store.promptResponses().find(id, failed).orElseThrow().message())
        .isEqualTo(BUILD_CONFLICT);
    assertThat(store.promptResponses().find(id, history.get(4).request().id()).orElseThrow()
        .message()).isEqualTo(MERGED);
    final TicketMergeDbo merge = store.tested(id, 1).orElseThrow();
    assertThat(memories.suggestionsForBoard(board).pending(id)).hasSize(1);
    assertThat(memories.suggestionsForBoard(board).snapshot().lessons().values())
        .singleElement().satisfies(lesson -> assertThat(lesson.origin().source())
            .isEqualTo(corrected));
    assertThat(memories.forBoard(board).getMemories()).isEmpty();
    assertThat(merge.source()).isEqualTo(corrected);
    final JsonNode evidence = mergeOperation(store, id, history.getLast().request().id())
        .required("implementationVerification");
    assertThat(evidence.required("exchange").asText())
        .isEqualTo(history.get(3).request().id().toString());
    assertThat(evidence.required("sourceRef").asText()).isEqualTo(corrected);
    assertThat(evidence.required("summary").asText()).contains("Unit tests passed.")
        .doesNotContain("Original checks passed.");
    assertThat(merge.inputs().orElseThrow().target()).isEqualTo(HEAD);
    verify(merges).verify(any(), any(), eq(merge.inputs().orElseThrow()), eq(List.of()));
    verify(merges).publish(any(), any(), eq(merge.inputs().orElseThrow()), eq(verified));
    assertThat(store.metadata(id).status()).isEqualTo(TicketStatus.TEST);
    assertThat(store.metadata(id).responseVersion()).isOne();
  }

  private void prepareRework(String target) {
    when(git.rework(any(), any(), any(), eq(target))).thenAnswer(call -> {
      final Checkout checkout = call.getArgument(1);
      return new Checkout(checkout.directory(), checkout.branch(), SOURCE, BASE,
          Optional.of(target));
    });
  }

  @Test
  void engineOutageRetriesWithoutARepairCall() throws IOException {
    final TicketGitRepoStorage store = tickets.forBoard(board);
    final TicketId id = implementationTicket(store);
    final HarnessRun failed = mock(HarnessRun.class);
    when(failed.completion()).thenReturn(CompletableFuture.failedFuture(
        new AgentExitException(17, "RAW_LOG secret=private")));
    when(harness.start(any())).thenReturn(failed, completed(QUESTION));
    run(next(""));
    assertThat(diagnostic(store, id).toString()).contains("HARNESS_EXIT_FAILED", "17")
        .doesNotContain("RAW_LOG", "secret=private");
    retryWithoutRepair(store, id);
    verify(harness, times(2)).start(any());
  }

  @ParameterizedTest
  @EnumSource(value = GitFailure.class, names = {"LOCAL_GIT_FAILED", "GIT_TIMEOUT",
      "CHECKOUT_CREATE_FAILED"})
  void checkoutOutageRetriesWithoutARepairCall(GitFailure failure) throws IOException {
    final TicketGitRepoStorage store = tickets.forBoard(board);
    final TicketId id = implementationTicket(store);
    doThrow(failure.failure()).when(git)
        .open(any(), any(), anyString(), anyString(), eq(true), any());
    when(harness.start(any())).thenReturn(completed(QUESTION));
    run(next(""));
    assertThat(diagnostic(store, id).code()).isEqualTo(failure.name());
    retryWithoutRepair(store, id);
    verify(harness).start(any());
  }

  private void retryWithoutRepair(TicketGitRepoStorage store, TicketId id) throws IOException {
    final UUID blocker = store.blocker(id).orElseThrow().reference();
    final long version = store.metadata(id).version();
    assertThatThrownBy(() -> store.repairs().queue(id, version, blocker))
        .isInstanceOf(TicketOptimisticLockingException.class);
    assertThat(store.repairs().history(id)).isEmpty();
    store.retryExecution(id, version, blocker);
    run(next(""));
    assertThat(store.input().current(id)).isPresent();
    assertThat(store.prompts().history(id)).extracting(item -> item.request().type())
        .doesNotContain(PromptType.REPAIR);
    verify(git, never()).verifyRepair(any(), any());
  }

  @Test
  void repairRecreatesAMissingMergeCheckoutAndQueuesNormalVerification() throws IOException {
    final TicketGitRepoStorage store = tickets.forBoard(board);
    final TicketId id = implementationTicket(store);
    doThrow(GitFailure.MERGE_CHECKOUT_FAILED.failure()).doNothing().when(merges)
        .open(any(), any(), any());
    when(harness.start(any())).thenReturn(completed(EMPTY), completed("""
        {"operation":"MERGE","summary":"Prepare the missing merge checkout.","replacements":[]}
        """), completed(MERGED));
    run(next(""));
    Files.createDirectories(runtime.path().resolve("runs/one")
        .resolve(id.value()).resolve("workspace/.git"));
    final UUID blocker = store.blocker(id).orElseThrow().reference();
    store.repairs().queue(id, store.metadata(id).version(), blocker);
    run(next(""));
    verify(merges).repairCheckout(any(), any(), any());
    verify(merges, never()).publish(any(), any(), any(), any());
    assertThat(store.currentRetry(id).orElseThrow().id()).isEqualTo(blocker);
    run(next(""));
    verify(merges).verify(any(), any(), any(), any());
    assertThat(store.metadata(id).status()).isEqualTo(TicketStatus.TEST);
  }

  @Test
  void rejectsRepairOfAnInterviewAndStopsOnUnexpectedAuthority() throws IOException {
    final TicketGitRepoStorage store = tickets.forBoard(board);
    final TicketId id = checkoutFailure(store);
    final UUID failure = store.blocker(id).orElseThrow().reference();
    when(harness.start(any())).thenReturn(completed("""
        {"operation":"BUILD","summary":"Change code instead.",
         "replacements":[{"path":"../other","before":"a","after":"b"}]}
        """), completed(QUESTION));
    store.repairs().queue(id, store.metadata(id).version(), failure);
    run(next(""));
    assertThat(store.repairs().history(id).getFirst().result()).contains("outside");
    verify(git, never()).open(any(), any(), anyString(), anyString(), eq(false), any());
    store.retryExecution(id, store.metadata(id).version(), failure);
    run(next(""));
    final UUID question = store.input().current(id).orElseThrow().id();
    assertThatThrownBy(() -> store.repairs().queue(id, store.metadata(id).version(), question))
        .isInstanceOf(TicketOptimisticLockingException.class);
    assertThatThrownBy(() -> store.repairs().queue(id, store.metadata(id).version(), failure))
        .isInstanceOf(TicketOptimisticLockingException.class);
    assertThat(store.input().current(id).orElseThrow().readyToResume()).isFalse();
    assertThat(eligible()).isEmpty();
  }

  @Test
  void repairChecksTheCheckoutAndResumesOnlyOnce() throws IOException {
    final TicketGitRepoStorage store = tickets.forBoard(board);
    final TicketId id = checkoutFailure(store);
    final UUID blocker = store.blocker(id).orElseThrow().reference();
    final long version = store.metadata(id).version();
    assertThatThrownBy(() -> store.repairs().queue(id, version - 1, blocker))
        .isInstanceOf(TicketOptimisticLockingException.class);
    assertThatThrownBy(() -> store.repairs().queue(id, version, UUID.randomUUID()))
        .isInstanceOf(TicketOptimisticLockingException.class);
    assertThat(store.repairs().history(id)).isEmpty();
    store.repairs().queue(id, version, blocker);
    assertThatThrownBy(() -> store.repairs().queue(id, version, blocker))
        .isInstanceOf(TicketOptimisticLockingException.class);
    assertThatThrownBy(() -> store.retryExecution(id, store.metadata(id).version(), blocker))
        .isInstanceOf(TicketOptimisticLockingException.class);
    final TicketWorkCandidate queued = next("");
    final TicketLeaseDbo lease = workflow.claim(queued, UUID.randomUUID()).orElseThrow();
    assertThat(workflow.claim(queued, UUID.randomUUID())).isEmpty();
    when(harness.start(any())).thenAnswer(call -> {
      final HarnessRequest request = call.getArgument(0);
      assertThat(request.access()).isEqualTo(Access.READ_ONLY);
      assertThat(request.prompt()).contains("BASE_MISSING", blocker.toString(),
          "Region", BASE, "[redacted]").doesNotContain("private-token", "environment-value");
      assertThat(store.repairs().pending(id).orElseThrow().state())
          .isEqualTo(TicketRepairDbo.State.RUNNING);
      assertThat(store.prompts().history(id).getLast().request().type()).isEqualTo(PromptType.REPAIR);
      return completed("""
          {"operation":"CHECKOUT","summary":"Restore the missing base.","replacements":[]}
          """);
    }).thenReturn(completed(EMPTY), completed(MERGED));
    workflow.run(new TicketExecution(board, store, lease), queued.ticket());
    store.leases().release(lease);
    assertThat(workflow.claim(queued, UUID.randomUUID())).isEmpty();
    assertThat(store.repairs().history(id)).singleElement().satisfies(attempt -> {
      assertThat(attempt.state()).isEqualTo(TicketRepairDbo.State.VERIFIED);
      assertThat(attempt.result()).contains("Verified branch", BASE);
      assertThat(store.promptResponses().find(id, attempt.id())).isPresent();
    });
    assertThat(store.currentRetry(id).orElseThrow().id()).isEqualTo(blocker);
    verify(git).restoreBase(any(), any(), anyString());
    verify(git).verifyRepair(any(), any());
    run(next(""));
    assertThat(store.metadata(id).status()).isEqualTo(TicketStatus.TEST);
    assertThat(eligible()).isEmpty();
    verify(harness, times(3)).start(any());
  }

  private TicketId checkoutFailure(TicketGitRepoStorage store) throws IOException {
    final TicketId id = store.tickets().createTicket(new TicketDraft("Region",
        "password=private-token\nCANAI_HOME=environment-value", TicketPriority.HIGH, true,
        ENGINE, ENGINE).toBuilder().skipDesign(true).build()).id();
    doThrow(GitFailure.BASE_MISSING.failure()).when(git)
        .open(any(), any(), anyString(), anyString(), eq(true), any());
    run(next(""));
    Files.createDirectories(runtime.path().resolve("runs/one")
        .resolve(id.value()).resolve("workspace/.git"));
    return id;
  }

  @Test
  void unsuccessfulVerificationRetainsTheBlockerAndFeedsTheNextExplicitAttempt()
      throws IOException {
    final TicketGitRepoStorage store = tickets.forBoard(board);
    final TicketId id = checkoutFailure(store);
    final UUID blocker = store.blocker(id).orElseThrow().reference();
    doAnswer(call -> {
      final Path path = call.getArgument(1);
      Files.createDirectories(path.resolve(".git"));
      return new Checkout(path, call.getArgument(2), BASE, BASE);
    }).when(git).open(any(), any(), anyString(), anyString(), eq(false), any());
    doThrow(GitFailure.BASE_CHANGED.failure()).when(git).verifyRepair(any(), any());
    when(harness.start(any())).thenReturn(completed("""
        {"operation":"CHECKOUT","summary":"Everything fixed.","replacements":[]}
        """), completed("""
        {"operation":"STOP","summary":"password=private-token","replacements":[]}
        """));
    for (int i = 0; i < 2; i++) {
      store.repairs().queue(id, store.metadata(id).version(), blocker);
      run(next(""));
      assertThat(store.blocker(id).orElseThrow().reference()).isEqualTo(blocker);
      assertThat(store.metadata(id).ready()).isFalse();
      assertThat(eligible()).isEmpty();
    }
    final TicketRepairDbo latest = store.repairs().history(id).getLast();
    assertThat(store.prompts().find(id, latest.id()).orElseThrow().message())
        .contains("Prior repair", "Git could not verify").doesNotContain("private-token");
    assertThat(store.promptResponses().find(id, latest.id()).orElseThrow().message())
        .contains("withheld").doesNotContain("private-token");
    verify(harness, times(2)).start(any());
  }

  @Test
  void recoveryOfAnInterruptedRepairNeverInvokesTheHarnessAgain() throws IOException {
    final TicketGitRepoStorage store = tickets.forBoard(board);
    final TicketId id = checkoutFailure(store);
    final UUID blocker = store.blocker(id).orElseThrow().reference();
    store.repairs().queue(id, store.metadata(id).version(), blocker);
    final TicketWorkCandidate queued = next("");
    final TicketLeaseDbo lease = workflow.claim(queued, UUID.randomUUID()).orElseThrow();
    final RenderedPrompt prompt = prompts.forBoard(board).render(PromptType.REPAIR,
        new PromptInput.Repair("Interrupted request"));
    store.repairs().start(lease, store.repairs().pending(id).orElseThrow(), prompt, ENGINE);
    final TicketWorkCandidate recovery = queue.scan(settings.loadScheduling(),
        Instant.now().plusSeconds(600), key -> false).getFirst();
    run(recovery);
    assertThat(store.repairs().history(id).getFirst().result()).contains("interrupted");
    assertThat(store.blocker(id).orElseThrow().reference()).isEqualTo(blocker);
    assertThat(eligible()).isEmpty();
    verify(harness, never()).start(any());
  }

  @ParameterizedTest
  @ValueSource(booleans = {true, false})
  void buildRepairRequiresIndependentSuccessfulCheckBeforeRework(boolean passes)
      throws Exception {
    final TicketGitRepoStorage store = tickets.forBoard(board);
    final TicketId id = implementationTicket(store);
    final String repair = """
        {"operation":"BUILD","summary":"Use the current field name.",
         "replacements":[{"path":"src/Region.java","before":"oldName","after":"region"}]}
        """;
    when(harness.start(any())).thenReturn(completed(EMPTY), completed(BUILD_CONFLICT),
        completed(EMPTY), completed(BUILD_CONFLICT), completed(repair), completed(EMPTY),
        completed(MERGED));
    prepareRework(BASE);
    run(next(""));
    run(next(""));
    final UUID blocker = store.blocker(id).orElseThrow().reference();
    final Path directory = runtime.path().resolve("runs/one")
        .resolve(id.value()).resolve("workspace");
    Files.createDirectories(directory.resolve(".git"));
    final Path file = Files.createDirectories(directory.resolve("src")).resolve("Region.java");
    Files.writeString(file, "String oldName;");
    doReturn(new Checkout(directory, TicketBranchName.forTicket(store.metadata(id)), SOURCE, BASE))
        .when(git).open(any(), any(), anyString(), anyString(), eq(false), any());
    when(git.repairIndex(directory)).thenReturn(HEAD);
    doReturn(new Hook(true, "trusted-check")).when(hooks).verifier(any());
    doAnswer(call -> {
      assertThat(file).hasContent("String region;");
      if (!passes) {
        throw new RepairStopped("Build verification failed. Choose Rework.");
      }
      return null;
    }).when(hooks).verifyRepair(any(), any(), any(), eq(directory));
    assertThatThrownBy(() -> store.repairs().queue(id, store.metadata(id).version(), blocker))
        .isInstanceOf(IllegalArgumentException.class).hasMessageContaining("Verify build repair");
    assertThat(store.repairs().history(id)).isEmpty();
    store.repairs().queue(id, store.metadata(id).version(), blocker, () -> true);
    run(next(""));
    final TicketRepairDbo attempt = store.repairs().history(id).getFirst();
    assertThat(store.prompts().find(id, attempt.id()).orElseThrow().message())
        .contains("Duplicate field.", "BUILD_CONFLICT");
    assertThat(file).hasContent("String region;");
    verify(hooks).verifyRepair(any(), any(), any(), eq(directory));
    verify(merges, never()).publish(any(), any(), any(), any());
    if (passes) {
      assertThat(attempt.state()).isEqualTo(TicketRepairDbo.State.VERIFIED);
      assertThat(store.metadata(id).ticketSubState())
          .contains(TicketStatus.RUNNING.substate().IMPLEMENTING);
      run(next(""));
      assertThat(store.metadata(id).status()).isEqualTo(TicketStatus.TEST);
    } else {
      assertThat(attempt.state()).isEqualTo(TicketRepairDbo.State.FAILED);
      assertThat(store.blocker(id).orElseThrow().reference()).isEqualTo(blocker);
      assertThat(eligible()).isEmpty();
    }
  }

  @Test
  void secondBuildConflictParksWithManualRecoveryAfterCompetingClaims() throws IOException {
    final TicketGitRepoStorage store = tickets.forBoard(board);
    final TicketId id = implementationTicket(store);
    final String second = BUILD_CONFLICT.replace("Duplicate field.", "Stale test fixture.");
    when(harness.start(any())).thenReturn(completed(EMPTY), completed(BUILD_CONFLICT),
        completed(EMPTY), completed(second));
    when(git.publish(any(), any(), anyString())).thenReturn(SOURCE, "d".repeat(40));
    prepareRework(BASE);
    run(next(""));
    final UUID first = store.prompts().history(id).getLast().request().id();
    final TicketWorkCandidate scheduled = next("");
    final TicketWorkCandidate duplicate = next("");
    final TicketLeaseDbo lease = workflow.claim(scheduled, UUID.randomUUID()).orElseThrow();
    assertThat(workflow.claim(duplicate, UUID.randomUUID())).isEmpty();
    workflow.run(new TicketExecution(board, store, lease), scheduled.ticket());
    final UUID failed = store.blocker(id).orElseThrow().reference();
    final long version = store.metadata(id).version();
    final MergeRework rework = new MergeRework(store);
    assertThat(rework.available(store.metadata(id), failed)).isFalse();
    store.leases().release(lease);
    assertThat(workflow.claim(duplicate, UUID.randomUUID())).isEmpty();
    assertThat(queue.scan(settings.loadScheduling(), Instant.now().plusSeconds(600), key -> false))
        .isEmpty();
    assertThat(store.metadata(id).ready()).isFalse();
    assertThat(store.metadata(id).ticketSubState())
        .contains(TicketStatus.RUNNING.substate().MERGING);
    assertThat(store.executionExplanation(id, first))
        .contains("Duplicate field.\n\nChecked build.");
    assertThat(store.executionExplanation(id, failed))
        .contains("Stale test fixture.\n\nChecked build.");
    assertThat(store.prompts().history(id)).extracting(item -> item.request().type())
        .containsExactly(PromptType.IMPLEMENTATION, PromptType.MERGE,
            PromptType.IMPLEMENTATION_RESUME, PromptType.MERGE);
    verify(git).rework(any(), any(), any(), any());
    verify(merges, never()).publish(any(), any(), any(), any());
    assertThat(rework.available(store.metadata(id), failed)).isTrue();
    assertThatThrownBy(() -> rework.queue(id, version, first))
        .isInstanceOf(TicketOptimisticLockingException.class);
    assertThatThrownBy(() -> rework.queue(id, version - 1, failed))
        .isInstanceOf(TicketOptimisticLockingException.class);
    rework.queue(id, version, failed);
    assertThatThrownBy(() -> rework.queue(id, version, failed))
        .isInstanceOf(TicketOptimisticLockingException.class);
    assertThat(store.merges().find(id, TicketMergeDbo.key(id)).orElseThrow().reworkExchange())
        .contains(failed);
    assertThat(store.merges().find(id, TicketMergeDbo.automaticReworkKey(id)).orElseThrow()
        .reworkExchange()).contains(first);
  }

  @Test
  void reworkCannotReuseEarlierRepliesWhenTheClockStandsStill() throws IOException {
    final TicketGitRepoStorage store = new TicketGitRepoStorage(tickets.forBoard(board).checkout(),
        new IdGenerator(), Clock.fixed(Instant.now(), ZoneOffset.UTC),
        () -> settings.loadTicketDefaults(board));
    final TicketId id = implementationTicket(store);
    tickets.refresh(board);
    when(harness.start(any())).thenReturn(completed(EMPTY), completed(BUILD_CONFLICT),
        completed(EMPTY), completed(MERGED));
    when(git.publish(any(), any(), anyString())).thenReturn(SOURCE, "d".repeat(40));
    prepareRework(BASE);
    for (int step = 0; step < 2; step++) {
      final TicketWorkCandidate candidate = next("");
      run(new TicketWorkCandidate(board, store, candidate.ticket(), candidate.tier(),
          candidate.cutoff(), candidate.heartbeat()));
    }
    assertThat(store.prompts().history(id)).extracting(item -> item.request().type())
        .containsExactly(PromptType.IMPLEMENTATION, PromptType.MERGE,
            PromptType.IMPLEMENTATION_RESUME, PromptType.MERGE);
    assertThat(store.metadata(id).status()).isEqualTo(TicketStatus.TEST);
  }

  @Test
  void confirmedReworkCannotReuseAnEarlierMergeOnAFixedClock() throws IOException {
    final TicketGitRepoStorage store = new TicketGitRepoStorage(tickets.forBoard(board).checkout(),
        new IdGenerator(), Clock.fixed(Instant.now(), ZoneOffset.UTC),
        () -> settings.loadTicketDefaults(board));
    final TicketId id = aiTicket(store);
    final UUID goal = store.goals().add(id, 0, "Reviewer", "Verify region").id();
    final String corrected = "d".repeat(40);
    when(harness.start(any())).thenAnswer(call -> failedReview(call.getArgument(0), goal, SOURCE))
        .thenReturn(completed(BUILD_CONFLICT))
        .thenAnswer(call -> failedReview(call.getArgument(0), goal, corrected))
        .thenReturn(completed(mergedGoals("")));
    when(git.publish(any(), any(), anyString())).thenReturn(SOURCE, corrected);
    prepareRework(BASE);
    for (final String source : List.of(SOURCE, corrected)) {
      runFixedClock(store);
      final AiTestReview review = new AiTestReview(store.metadata(id).version(),
          store.children(id).revision(), store.blocker(id).orElseThrow().reference(),
          source, "Tester", "Review manually");
      store.confirmManualTest(id, review, true);
      assertThat(store.blocker(id)).isEmpty();
      runFixedClock(store);
    }
    assertThat(store.prompts().history(id)).extracting(item -> item.request().type())
        .containsExactly(PromptType.IMPLEMENTATION, PromptType.MERGE,
            PromptType.IMPLEMENTATION_RESUME, PromptType.MERGE);
    assertThat(store.aiTests().decisions(id)).hasSize(2);
    assertThat(store.metadata(id).status()).isEqualTo(TicketStatus.TEST);
  }

  private void runFixedClock(TicketGitRepoStorage store) throws IOException {
    tickets.refresh(board);
    final TicketWorkCandidate candidate = next("");
    run(new TicketWorkCandidate(board, store, candidate.ticket(), candidate.tier(),
        candidate.cutoff(), candidate.heartbeat()));
  }

  @Test
  void recoversASavedConflictOnceAndRetainsTheLimitAcrossCheckoutRefresh() throws IOException {
    final TicketGitRepoStorage store = tickets.forBoard(board);
    final TicketDbo ticket = create(store, TicketPriority.HIGH);
    final TicketId id = ticket.id();
    final MergeRefs refs = new MergeRefs(TicketBranchName.forTicket(ticket.metadata()), SOURCE,
        "test", BASE, Optional.empty());
    final TicketDbo merging = store.beginIntegration(ticket.toBuilder().status(TicketStatus.RUNNING)
        .ticketSubState(Optional.of(TicketStatus.RUNNING.substate().MERGING)).build(),
        new TicketMergeDbo(id, TicketMergeDbo.key(id), SOURCE, Optional.of(refs),
            Optional.empty()));
    final TicketLeaseDbo interrupted = store.leases()
        .claim(merging.metadata(), UUID.randomUUID(), Instant.now()).orElseThrow();
    final RenderedPrompt prompt = prompts.forBoard(board).render(PromptType.MERGE,
        new PromptInput.Saved(id));
    final TicketPromptRequestDbo request = store.startWork(id, merging.version(), ENGINE, prompt);
    new TicketExecution(board, store, interrupted).record(new TicketPromptResponseDbo(id,
        request.id(), true, BUILD_CONFLICT, request.timestamp(), Optional.empty(), Optional.empty(),
        Optional.empty()));

    final TicketWorkCandidate recovered = queue.scan(settings.loadScheduling(),
        Instant.now().plusSeconds(600), key -> false).getFirst();
    final TicketLeaseDbo owner = workflow.claim(recovered, UUID.randomUUID()).orElseThrow();
    assertThatThrownBy(() -> new MergeRework(store).recordConflict(interrupted, request.id(),
        "Stale worker")).isInstanceOf(TicketOptimisticLockingException.class);
    workflow.run(new TicketExecution(board, store, owner), recovered.ticket());
    verify(harness, never()).start(any());
    assertThat(store.metadata(id).ready()).isTrue();
    assertThat(store.prompts().history(id)).hasSize(1);
    assertThatThrownBy(() -> new MergeRework(store).recordConflict(owner, request.id(),
        "Duplicate")).isInstanceOf(TicketOptimisticLockingException.class);
    store.leases().release(owner);

    final TicketGitRepoStorage restarted = new BoardTicketManager(boards, memories,
        new IdGenerator(), settings, new TicketDocuments(), mock(ModelPricingService.class),
        mock(OperationalAlerts.class), ignored -> {})
        .forBoard(board);
    final TicketMergeDbo receipt = restarted.merges()
        .find(id, TicketMergeDbo.automaticReworkKey(id)).orElseThrow();
    assertThat(receipt.reworkExchange()).contains(request.id());
    assertThat(receipt.inputs()).contains(refs);
    restarted.restartAttempt(id, restarted.metadata(id).version());
    assertThat(restarted.merges().find(id, TicketMergeDbo.key(id)).orElseThrow().reworkExchange())
        .isEmpty();
    tickets.refresh(board);
    when(harness.start(any())).thenReturn(completed(EMPTY), completed(BUILD_CONFLICT));
    run(next(""));
    assertThat(store.blocker(id).orElseThrow().kind())
        .isEqualTo(TicketBlocker.Kind.EXECUTION_ERROR);
    assertThat(store.merges().find(id, TicketMergeDbo.automaticReworkKey(id))).contains(receipt);
    assertThat(store.metadata(id).ready()).isFalse();
  }

  @Test
  void ordinaryMergeFailureParksAndOnlyAnExplicitConflictOnResumeQueuesRework()
      throws IOException {
    final TicketGitRepoStorage store = tickets.forBoard(board);
    final TicketId id = implementationTicket(store);
    final String failure = """
        {"outcome":"failed","reason":"Build failed outside the conflict set.","progress":""}
        """;
    when(harness.start(any())).thenReturn(completed(EMPTY), completed(failure),
        completed(BUILD_CONFLICT));
    run(next(""));
    final UUID parked = store.blocker(id).orElseThrow().reference();
    assertThat(new MergeRework(store).available(store.metadata(id), parked)).isFalse();
    assertThat(store.merges().find(id, TicketMergeDbo.automaticReworkKey(id))).isEmpty();
    store.retryExecution(id, store.metadata(id).version(), parked);
    run(next(""));
    assertThat(store.prompts().history(id).getLast().request().type())
        .isEqualTo(PromptType.MERGE_RESUME);
    assertThat(store.metadata(id).ticketSubState())
        .contains(TicketStatus.RUNNING.substate().IMPLEMENTING);
    assertThat(store.metadata(id).ready()).isTrue();
  }

  @Test
  void buildConflictAfterManualTestingRequiresHumanRecovery() throws IOException {
    final TicketGitRepoStorage store = tickets.forBoard(board);
    final TicketId id = implementationTicket(store);
    final UUID goal = store.goals().add(id, 1, "Tester", "Verify region").id();
    final TicketDbo testing = verified(store, id, HEAD);
    store.testResponses().record(id, goal, 1, "Tester", TestResult.FAILED, "Wrong region");
    TestResolution.FIX.queue(store, id, testing.version(), 1);
    when(harness.start(any())).thenReturn(completed(EMPTY), completed(BUILD_CONFLICT));
    run(next(""));
    final UUID failed = store.blocker(id).orElseThrow().reference();
    assertThat(store.metadata(id).responseVersion()).isOne();
    assertThat(store.metadata(id).ready()).isFalse();
    assertThat(new MergeRework(store).available(store.metadata(id), failed)).isFalse();
    assertThat(store.merges().find(id, TicketMergeDbo.automaticReworkKey(id))).isEmpty();
    verify(merges, never()).publish(any(), any(), any(), any());
  }

  @Test
  void parksFailedVerificationAndOnlyAdvancesAfterAMergeRetry() throws IOException {
    final TicketGitRepoStorage store = tickets.forBoard(board);
    final TicketId id = create(store, TicketPriority.MEDIUM).id();
    final UUID thread = UUID.randomUUID();
    when(harness.start(any())).thenReturn(completed(DESIGN), completed(IMPLEMENT),
        completed(MERGED, Optional.of(thread)), completed(MERGED));
    when(merges.verify(any(), any(), any(), any()))
        .thenThrow(new GitCheckoutException("Dropped previous test history")).thenReturn(HEAD);
    run(next(""));
    run(next(""));
    assertThat(store.metadata(id).ticketSubState())
        .contains(TicketStatus.RUNNING.substate().MERGING);
    assertThat(store.metadata(id).responseVersion()).isZero();
    assertThat(memories.suggestionsForBoard(board).pending(id)).isEmpty();
    assertThat(memories.suggestionsForBoard(board).snapshot().lessons()).isEmpty();
    assertThat(new MergeRework(store).available(store.metadata(id),
        store.blocker(id).orElseThrow().reference())).isFalse();
    verify(merges, never()).publish(any(), any(), any(), any());
    final TicketBlocker failed = store.blocker(id).orElseThrow();
    store.retryExecution(id, store.metadata(id).version(), failed.reference());
    run(next(""));
    assertThat(conversations().forBlocker(board, id, failed).flatMap(Origin::threadId))
        .contains(thread);
    assertThat(store.metadata(id).status()).isEqualTo(TicketStatus.TEST);
    assertThat(store.prompts().history(id).getLast().request().type())
        .isEqualTo(PromptType.MERGE_RESUME);
    verify(merges).publish(any(), any(), any(), eq(HEAD));
  }

  @Test
  void automaticallyRetriesACompetingPushWithANewMergeOfTheSameTicket() throws IOException {
    final TicketGitRepoStorage store = tickets.forBoard(board);
    final TicketId id = create(store, TicketPriority.HIGH).id();
    final String competing = "d".repeat(40);
    final String updated = "e".repeat(40);
    final HarnessRun retryRun = mock(HarnessRun.class);
    when(retryRun.completion()).thenReturn(completed(MERGED).completion());
    when(retryRun.progress()).thenReturn(OptionalInt.of(25));
    when(retryRun.process()).thenAnswer(call -> {
      final TicketProgress.Estimate live = progress.forBoard(board.id()).get(id.value());
      assertThat(live.mergeRetry()).isEqualTo("Retrying merge (1 of 3)");
      assertThat(live.percent()).isEqualTo(25);
      return Optional.empty();
    });
    when(harness.start(any())).thenReturn(completed(DESIGN), completed(IMPLEMENT),
        completed(MERGED), retryRun);
    when(merges.fetch(any(), any(), eq("test"))).thenReturn(BASE, competing);
    when(merges.verify(any(), any(), any(), any())).thenReturn(HEAD, updated);
    doThrow(GitFailure.TARGET_CHANGED.mismatch(BASE, competing)).when(merges)
        .publish(any(), any(), any(), eq(HEAD));
    run(next(""));
    run(next(""));
    final TicketGitRepoStorage queued = reopened();
    assertThat(queued.blocker(id)).isEmpty();
    assertThat(queued.currentRetry(id).orElseThrow().automaticMergeRetry()).contains(1);
    assertThat(new MergeRetries(queued).progress(queued.metadata(id)))
        .contains("Retrying merge (1 of 3)");
    run(next(""));
    final TicketMergeDbo merge = store.merges().find(id, TicketMergeDbo.key(id)).orElseThrow();
    final UUID exchange = store.prompts().history(id).get(2).request().id();
    final TicketDiagnosticDbo failure = reopened().prompts().diagnostic(id, exchange).orElseThrow();
    assertThat(failure.stage()).isEqualTo(TicketStatus.RUNNING.substate().MERGING);
    assertThat(failure.code()).isEqualTo("TARGET_CHANGED");
    assertThat(failure.sourceRevision()).contains(SOURCE);
    assertThat(failure.targetRevision()).contains(BASE);
    assertThat(failure.expectedRevision()).contains(BASE);
    assertThat(failure.observedRevision()).contains(competing);
    assertThat(failure.resultRevision()).contains(HEAD);
    assertThat(failure.uncertainty()).contains("No push");
    assertThat(merge.inputs().orElseThrow().target()).isEqualTo(competing);
    assertThat(merge.source()).isEqualTo(SOURCE);
    final TicketPromptExchange.Request retry = store.prompts().history(id).getLast().request();
    assertThat(retry.type()).isEqualTo(PromptType.MERGE_RESUME);
    assertThat(store.prompts().find(id, retry.id()).orElseThrow().message())
        .contains(SOURCE, competing, "When testing has advanced");
    final JsonNode first = mergeOperation(queued, id, exchange);
    final JsonNode retried = mergeOperation(store, id, retry.id());
    assertThat(first.required("targetRef").asText()).isEqualTo(BASE);
    assertThat(retried.required("targetRef").asText()).isEqualTo(competing);
    assertThat(retried.required("implementationVerification"))
        .isEqualTo(first.required("implementationVerification"));
    assertThat(retried.at("/implementationVerification/summary").asText())
        .isEqualTo("Saved the region. Unit tests passed.");
    verify(git).publish(any(), any(), anyString());
    verify(merges).verify(any(), argThat(path -> path.endsWith("merge-" + competing)),
        eq(merge.inputs().orElseThrow()), any());
    verify(merges).publish(any(), any(), eq(merge.inputs().orElseThrow()), eq(updated));
    assertThat(store.metadata(id).status()).isEqualTo(TicketStatus.TEST);
    assertThat(new MergeRetries(store).progress(store.metadata(id))).isEmpty();
    assertThat(progress.forBoard(board.id())).isEmpty();
    verify(retryRun).process();
  }

  @Test
  void stopsAfterThreeAutomaticRetriesAndAllowsManualRetry() throws IOException {
    final TicketGitRepoStorage store = tickets.forBoard(board);
    final TicketId id = implementationTicket(store);
    final String second = "2".repeat(40);
    final String third = "3".repeat(40);
    final String fourth = "4".repeat(40);
    final String fifth = "5".repeat(40);
    when(harness.start(any())).thenReturn(completed(EMPTY), completed(MERGED));
    when(merges.fetch(any(), any(), eq("test"))).thenReturn(BASE, second, third, fourth, fifth);
    doThrow(GitFailure.TARGET_CHANGED.mismatch(BASE, second))
        .doThrow(GitFailure.TARGET_CHANGED.mismatch(second, third))
        .doThrow(GitFailure.TARGET_CHANGED.mismatch(third, fourth))
        .doThrow(GitFailure.TARGET_CHANGED.mismatch(fourth, fifth))
        .doNothing().when(merges).publish(any(), any(), any(), any());
    for (int number = 1; number <= 3; number++) {
      run(next(""));
      final TicketGitRepoStorage saved = reopened();
      assertThat(saved.blocker(id)).isEmpty();
      assertThat(saved.currentRetry(id).orElseThrow().automaticMergeRetry()).contains(number);
    }
    run(next(""));
    assertThat(store.currentRetry(id)).isEmpty();
    assertThat(store.metadata(id).ready()).isFalse();
    assertThat(store.metadata(id).responseVersion()).isZero();
    assertThat(queue.scan(settings.loadScheduling(), Instant.now(), key -> false)).isEmpty();
    final TicketDiagnosticDbo last = diagnostic(store, id);
    assertThat(last.expectedRevision()).contains(fourth);
    assertThat(last.observedRevision()).contains(fifth);
    assertThat(store.executionExplanation(id, last.id()).orElseThrow())
        .contains("All 3 automatic merge retries used");
    assertThat(new TicketDiagnostics(store).explain(store.metadata(id),
        store.blocker(id).orElseThrow()).orElseThrow().shareText())
        .contains("three automatic merge retries", "Choose Retry", fourth, fifth);
    verify(merges, times(4)).verify(any(), any(), any(), any());
    store.retryExecution(id, store.metadata(id).version(), last.id());
    run(next(""));
    assertThat(store.metadata(id).status()).isEqualTo(TicketStatus.TEST);
    verify(git).publish(any(), any(), anyString());
  }

  @Test
  void competingUpdateDuringPushStillNeedsInput() throws IOException {
    final TicketGitRepoStorage store = tickets.forBoard(board);
    final TicketId id = implementationTicket(store);
    when(harness.start(any())).thenReturn(completed(EMPTY), completed(MERGED));
    doThrow(GitFailure.TARGET_CHANGED_DURING_PUSH.mismatch(BASE, "d".repeat(40)))
        .when(merges).publish(any(), any(), any(), any());
    run(next(""));
    assertThat(diagnostic(store, id).code()).isEqualTo("TARGET_CHANGED_DURING_PUSH");
    assertThat(store.currentRetry(id)).isEmpty();
    assertThat(store.metadata(id).ready()).isFalse();
  }

  @Test
  void explainsWorkflowApprovalWithoutCopyingRemoteOutputAndRetriesAfterApproval()
      throws IOException {
    final TicketGitRepoStorage store = tickets.forBoard(board);
    final TicketId id = implementationTicket(store);
    when(harness.start(any())).thenReturn(completed(EMPTY), completed(MERGED));
    doThrow(new GitHubRepositoryAccessException("Authorization: Bearer private /home/user ENV=abc",
        GitHubRepositoryAccessException.Reason.WORKFLOWS))
        .doNothing().when(merges).publish(any(), any(), any(), eq(HEAD));
    run(next(""));
    final TicketGitRepoStorage saved = reopened();
    final TicketDiagnosticDbo denied = diagnostic(saved, id);
    assertThat(denied.uncertainty()).contains("No push attempted");
    final String shared = new TicketDiagnostics(saved).explain(saved.metadata(id),
        saved.blocker(id).orElseThrow()).orElseThrow().shareText();
    assertThat(shared).contains("Workflows write", "approve", "Retry", "verified",
        "Publication is unconfirmed", BASE, SOURCE, HEAD);
    assertThat(shared + denied + saved.executionExplanation(id, denied.id()).orElseThrow())
        .doesNotContain("Authorization", "private", "home/user", "ENV=abc");
    store.retryExecution(id, store.metadata(id).version(), denied.id());
    run(next(""));
    assertThat(store.metadata(id).status()).isEqualTo(TicketStatus.TEST);
    verify(harness, times(2)).start(any());
  }

  @Test
  @Tag("native-filesystem")
  void retriesExactPublicationAcrossRestartsAndHandsOffKnowledgeAndHooksOnce() throws IOException {
    final TicketGitRepoStorage store = tickets.forBoard(board);
    final TicketId id = implementationTicket(store);
    when(harness.start(any())).thenReturn(completed(IMPLEMENT), completed(MERGED));
    doReturn(TicketStageHooks.Outcome.SUCCEEDED).when(hooks)
        .run(any(), eq(TicketHook.BEGIN_MANUAL_TEST), anyLong(), any(), any());
    doThrow(GitFailure.PUSH_FAILED.mismatch(HEAD, BASE))
        .doThrow(GitFailure.PUBLICATION_UNCONFIRMED.mismatch(HEAD, null))
        .doNothing().when(merges).publish(any(), any(), any(), eq(HEAD));
    run(next(""));
    final TicketDiagnosticDbo first = diagnostic(store, id);
    final TicketMergeDbo checkpoint = store.merges().find(id, TicketMergeDbo.key(id)).orElseThrow();
    assertThat(checkpoint.verified()).contains(HEAD);
    store.retryExecution(id, store.metadata(id).version(), first.id());
    run(next(""));
    final TicketGitRepoStorage opened = reopened();
    final TicketDiagnosticDbo second = diagnostic(opened, id);
    assertThat(second.code()).isEqualTo("PUBLICATION_UNCONFIRMED");
    assertThat(second.id()).isNotEqualTo(first.id());
    assertThat(opened.publications().exchange(id, second.id())).isEqualTo(first.id());
    assertThat(opened.merges().find(id, TicketMergeDbo.key(id))).contains(checkpoint);
    assertThat(opened.prompts().diagnostic(id, first.id())).contains(first);
    assertThat(opened.prompts().history(id)).hasSize(2);
    assertThat(opened.metadata(id).ready()).isFalse();
    assertThat(opened.metadata(id).responseVersion()).isZero();
    assertThat(memories.suggestionsForBoard(board).pending(id)).isEmpty();
    opened.retryExecution(id, opened.metadata(id).version(), second.id());
    run(new TicketWorkCandidate(board, opened, opened.metadata(id), Tier.NEEDS_INPUT,
        Instant.now(), Instant.MAX));
    final TicketGitRepoStorage saved = reopened();
    assertThat(saved.prompts().diagnostic(id, first.id())).contains(first);
    assertThat(saved.prompts().diagnostic(id, second.id())).contains(second);
    assertThat(saved.metadata(id).status()).isSameAs(TicketStatus.TEST);
    assertThat(saved.metadata(id).responseVersion()).isOne();
    assertThat(saved.tested(id, 1).orElseThrow().verified()).contains(HEAD);
    assertThat(saved.prompts().history(id)).hasSize(2);
    assertThat(memories.suggestionsForBoard(board).pending(id)).hasSize(1);
    assertThat(memories.suggestionsForBoard(board).snapshot().lessons()).hasSize(1);
    verify(harness, times(2)).start(any());
    verify(merges).open(any(), any(), any());
    verify(merges).verify(any(), any(), any(), any());
    verify(merges, times(3)).fetch(any(), any(), eq("test"));
    verify(merges, times(3)).publish(any(), any(), eq(checkpoint.inputs().orElseThrow()), eq(HEAD));
    verify(hooks).run(any(), eq(TicketHook.BEGIN_MANUAL_TEST), anyLong(), any(), any());
    verify(deployments).merged(board, "test", HEAD);
    verify(successes).record(board, "test", HEAD);
  }

  @ParameterizedTest
  @ValueSource(booleans = {false, true})
  void confirmsPriorPublicationWithoutWritingOrInvokingAi(boolean descendant) throws IOException {
    final TicketGitRepoStorage store = tickets.forBoard(board);
    final TicketId id = implementationTicket(store);
    final String tip = descendant ? "d".repeat(40) : HEAD;
    when(merges.fetch(any(), any(), eq("test"))).thenReturn(BASE, tip);
    when(merges.includes(any(), eq(tip), eq(HEAD))).thenReturn(true);
    when(harness.start(any())).thenReturn(completed(EMPTY), completed(MERGED));
    doThrow(GitFailure.PUBLICATION_UNCONFIRMED.mismatch(HEAD, null))
        .when(merges).publish(any(), any(), any(), eq(HEAD));
    run(next(""));
    store.retryExecution(id, store.metadata(id).version(), diagnostic(store, id).id());
    run(next(""));
    verify(merges).confirm(any(), any(), any(), eq(HEAD));
    verify(merges).publish(any(), any(), any(), eq(HEAD));
    verify(harness, times(2)).start(any());
    assertThat(store.metadata(id).status()).isSameAs(TicketStatus.TEST);
    assertThat(store.metadata(id).responseVersion()).isOne();
  }

  @Test
  void countsARaceDuringDirectRetryAgainstTheAutomaticMergeLimit() throws IOException {
    final TicketGitRepoStorage store = tickets.forBoard(board);
    final TicketId id = implementationTicket(store);
    final String tip = "d".repeat(40);
    final String later = "e".repeat(40);
    when(merges.fetch(any(), any(), eq("test"))).thenReturn(BASE, BASE, tip);
    when(harness.start(any())).thenReturn(completed(EMPTY), completed(MERGED));
    doThrow(GitFailure.PUSH_FAILED.mismatch(HEAD, BASE))
        .doThrow(GitFailure.TARGET_CHANGED.mismatch(BASE, tip))
        .doThrow(GitFailure.TARGET_CHANGED.mismatch(tip, later))
        .when(merges).publish(any(), any(), any(), eq(HEAD));
    run(next(""));
    store.retryExecution(id, store.metadata(id).version(), diagnostic(store, id).id());
    run(next(""));
    assertThat(store.blocker(id)).isEmpty();
    assertThat(reopened().currentRetry(id).orElseThrow().automaticMergeRetry()).contains(1);
    verify(harness, times(2)).start(any());
    run(next(""));
    assertThat(store.currentRetry(id).orElseThrow().automaticMergeRetry()).contains(2);
    verify(harness, times(3)).start(any());
  }

  @Test
  void preparesAndVerifiesAgainWhenTestingAdvancedAfterRejection() throws IOException {
    final TicketGitRepoStorage store = tickets.forBoard(board);
    final TicketId id = implementationTicket(store);
    final String tip = "d".repeat(40);
    final String updated = "e".repeat(40);
    when(merges.fetch(any(), any(), eq("test"))).thenReturn(BASE, tip);
    when(merges.verify(any(), any(), any(), any())).thenReturn(HEAD, updated);
    when(harness.start(any())).thenReturn(completed(EMPTY), completed(MERGED), completed(MERGED));
    doThrow(GitFailure.PUSH_FAILED.mismatch(HEAD, BASE))
        .when(merges).publish(any(), any(), any(), eq(HEAD));
    run(next(""));
    store.retryExecution(id, store.metadata(id).version(), diagnostic(store, id).id());
    run(next(""));
    verify(harness, times(3)).start(any());
    verify(merges).publish(any(), any(), any(), eq(HEAD));
    verify(merges).publish(any(), any(), argThat(refs -> refs.target().equals(tip)), eq(updated));
    assertThat(store.tested(id, 1).orElseThrow().verified()).contains(updated);
    assertThat(store.prompts().history(id).getLast().request().type())
        .isEqualTo(PromptType.MERGE_RESUME);
  }

  @ParameterizedTest
  @ValueSource(strings = {"missing", "unverified", "changed"})
  void refusesDirectPublicationWithoutTheOriginalCheckpoint(String state) throws IOException {
    final TicketGitRepoStorage store = tickets.forBoard(board);
    final TicketId id = implementationTicket(store);
    when(harness.start(any())).thenReturn(completed(EMPTY), completed(MERGED));
    doThrow(GitFailure.PUSH_FAILED.mismatch(HEAD, BASE))
        .when(merges).publish(any(), any(), any(), eq(HEAD));
    run(next(""));
    store.retryExecution(id, store.metadata(id).version(), diagnostic(store, id).id());
    if (state.equals("missing")) {
      store.merges().delete(id, TicketMergeDbo.key(id));
    } else {
      store.merges().edit(id, TicketMergeDbo.key(id), saved -> saved.toBuilder()
          .verified(state.equals("changed") ? Optional.of("d".repeat(40)) : Optional.empty())
          .build());
    }
    run(next(""));
    assertThat(diagnostic(store, id).code()).isIn("CHECKPOINT_MISSING", "CHECKPOINT_CHANGED");
    assertThat(store.metadata(id).responseVersion()).isZero();
    verify(merges).publish(any(), any(), any(), any());
    verify(merges, never()).confirm(any(), any(), any(), any());
    verify(harness, times(2)).start(any());
  }

  @Test
  void retainsVerificationPushAndConfirmationFailuresAcrossRetries() throws IOException {
    final TicketGitRepoStorage store = tickets.forBoard(board);
    final TicketId id = implementationTicket(store);
    when(harness.start(any())).thenReturn(completed(EMPTY), completed(MERGED));
    when(merges.verify(any(), any(), any(), any()))
        .thenThrow(new GitCheckoutException("stderr /home/private")).thenReturn(HEAD);
    doThrow(GitFailure.PUSH_FAILED.mismatch(HEAD, BASE))
        .doThrow(GitFailure.PUBLICATION_UNCONFIRMED.mismatch(HEAD, SOURCE))
        .when(merges).publish(any(), any(), any(), eq(HEAD));
    run(next(""));
    final TicketDiagnosticDbo verification = diagnostic(store, id);
    store.retryExecution(id, store.metadata(id).version(), verification.id());
    run(next(""));
    final TicketDiagnosticDbo push = diagnostic(store, id);
    store.retryExecution(id, store.metadata(id).version(), push.id());
    run(next(""));
    final TicketGitRepoStorage opened = reopened();
    final TicketDiagnosticDbo confirmation = diagnostic(opened, id);
    assertThat(opened.prompts().diagnostic(id, verification.id())).contains(verification);
    assertThat(opened.prompts().diagnostic(id, push.id())).contains(push);
    assertThat(verification.code()).isEqualTo("VERIFICATION_FAILED");
    assertThat(verification.resultRevision()).isEmpty();
    assertThat(verification.toString()).doesNotContain("stderr", "/home/private");
    assertThat(push.code()).isEqualTo("PUSH_FAILED");
    assertThat(push.completed()).contains("Push attempted");
    assertThat(confirmation.code()).isEqualTo("PUBLICATION_UNCONFIRMED");
    assertThat(confirmation.completed()).contains("Push reported success");
    assertThat(confirmation.uncertainty()).contains("unconfirmed");
    assertThat(confirmation.expectedRevision()).contains(HEAD);
    assertThat(confirmation.observedRevision()).contains(SOURCE);
    assertThat(opened.blocker(id).orElseThrow().kind())
        .isEqualTo(TicketBlocker.Kind.EXECUTION_ERROR);
    assertThat(new MergeRework(opened).available(opened.metadata(id), confirmation.id())).isFalse();
  }

  @Test
  void recordsCheckoutStartupAndReplyFailuresWithoutCopyingUntrustedText() throws IOException {
    final TicketGitRepoStorage store = tickets.forBoard(board);
    final TicketId id = implementationTicket(store);
    final UUID invalidThread = UUID.randomUUID();
    final UUID agentThread = UUID.randomUUID();
    final String secret = "Authorization: Bearer privateKey /home/private RAW_LOG ENV=fixture";
    doThrow(new GitCheckoutException(secret + " C:\\Users\\Private"))
        .doReturn(new Checkout(home.resolve("source"), "ticket", BASE, BASE))
        .when(git).open(any(), any(), anyString(), anyString(), anyBoolean(), any());
    when(harness.start(any())).thenThrow(new AgentException(secret))
        .thenReturn(completed("""
            {"outcome":"implemented","summary":5,"lessons":[],"%s":true}
            """.formatted(secret), Optional.of(invalidThread)), completed("""
            {"outcome":"failed","reason":"%s","progress":"%s"}
            """.formatted(secret, secret), Optional.of(agentThread)));
    run(next(""));
    verify(harness, never()).start(any());
    final TicketDiagnosticDbo checkout = diagnostic(store, id);
    assertThat(checkout.code()).isEqualTo("CHECKOUT_FAILED");
    assertThat(checkout.targetRevision()).contains(BASE);
    assertThat(checkout.completed()).contains("Harness not started");
    store.retryExecution(id, store.metadata(id).version(), checkout.id());
    run(next(""));
    final TicketDiagnosticDbo launch = diagnostic(store, id);
    assertThat(launch.code()).isEqualTo("HARNESS_START_FAILED");
    store.retryExecution(id, store.metadata(id).version(), launch.id());
    run(next(""));
    final TicketDiagnosticDbo invalid = diagnostic(store, id);
    assertThat(invalid.contract()).contains("implementation-v9");
    assertThat(invalid.observed()).contains("Missing proposedProductKnowledge", "Unexpected field",
        "summary failed type");
    assertThat(invalid.expected()).contains("implemented", "lessons", "summary (string)");
    store.retryInvalidReply(id, store.metadata(id).version(), invalid.id());
    run(next(""));
    final TicketDiagnosticDbo agent = diagnostic(store, id);
    assertThat(agent.code()).isEqualTo("AGENT_FAILED");
    final TicketConversationLookup lookup = conversations();
    for (final TicketDiagnosticDbo item : List.of(checkout, launch)) {
      final TicketBlocker blocker = new TicketBlocker(Kind.EXECUTION_ERROR, item.id());
      assertThat(lookup.forBlocker(board, id, blocker).orElseThrow().threadId()).isEmpty();
    }
    assertThat(lookup.forBlocker(board, id, new TicketBlocker(Kind.INVALID_REPLY, invalid.id()))
        .flatMap(Origin::threadId)).contains(invalidThread);
    assertThat(lookup.forBlocker(board, id, new TicketBlocker(Kind.EXECUTION_ERROR, agent.id()))
        .flatMap(Origin::threadId)).contains(agentThread);
    assertThat(lookup.forBlocker(board, id, new TicketBlocker(Kind.INVALID_REPLY, agent.id())))
        .isEmpty();
    verify(harness, times(3)).start(argThat(request -> request.thread().isEmpty()));
    final TicketGitRepoStorage opened = reopened();
    for (final TicketDiagnosticDbo item : List.of(checkout, launch, invalid, agent)) {
      assertThat(opened.prompts().diagnostic(id, item.id())).contains(item);
      final Path directory = store.checkout().resolve(CanaiDirectory.NAME).resolve("tickets")
          .resolve(id.value()).resolve("prompts").resolve(item.id().toString());
      assertThat(at(directory.resolve("diagnostic.yml")).read()).doesNotContain(
          "Authorization", "Bearer", "privateKey", "/home", "Users", "RAW_LOG", "ENV=", "fixture");
    }
  }

  private TicketGitRepoStorage reopened() throws IOException {
    return newManager().forBoard(board);
  }

  private TicketConversationLookup conversations() {
    return new TicketConversationLookup(newManager(),
        new TicketSessionStore(runtime, RepositoryYaml.builder().build()), prompts);
  }

  private BoardTicketManager newManager() {
    return new BoardTicketManager(boards, memories, new IdGenerator(), settings,
        new TicketDocuments(), mock(ModelPricingService.class), mock(OperationalAlerts.class),
        ignored -> {});
  }

  private static TicketDiagnosticDbo diagnostic(TicketGitRepoStorage store, TicketId id) {
    final UUID exchange = store.blocker(id).orElseThrow().reference();
    return store.prompts().diagnostic(id, exchange).orElseThrow();
  }

  @ParameterizedTest
  @ValueSource(booleans = {true, false})
  void retriesAnUncertainPushBeforeCreatingAWithdrawal(boolean published) throws IOException {
    final TicketGitRepoStorage store = tickets.forBoard(board);
    final TicketId id = implementationTicket(store);
    when(harness.start(any())).thenReturn(completed(QUESTION));
    run(next(""));
    final MergeRefs refs = new MergeRefs("canai/" + id.value(), SOURCE, "test", BASE,
        Optional.empty());
    store.merges().create(id, () -> new TicketMergeDbo(id, TicketMergeDbo.key(id), SOURCE,
        Optional.of(refs), Optional.of(HEAD)));
    store.cancellations().request(id, store.metadata(id).version(),
        store.input().current(id).orElseThrow().id(), "Reviewer");
    when(merges.fetch(any(), any(), eq("test")))
        .thenThrow(new GitCheckoutException("Offline")).thenReturn(DEPLOYMENT);
    when(merges.includes(any(), eq(DEPLOYMENT), eq(HEAD))).thenReturn(published);
    run(next(""));
    final UUID failed = store.cancellations().current(id).orElseThrow().exchange().orElseThrow();
    assertThat(store.metadata(id).status()).isEqualTo(TicketStatus.RUNNING);
    verify(cleanupWorkspaces, never()).discard(any(), any());
    store.cancellations().retry(id, store.metadata(id).version(), failed);
    run(next(""));
    final TicketGitRepoStorage saved = reopened();
    assertThat(saved.metadata(id).status()).isEqualTo(TicketStatus.DONE);
    verify(harness).start(any());
    if (!published) {
      assertThat(saved.cancellations().current(id).orElseThrow().withdrawal()).isEmpty();
      assertThat(saved.tickets().listActive()).isEmpty();
      return;
    }
    final TicketId withdrawal = saved.cancellations().current(id).orElseThrow()
        .withdrawal().orElseThrow();
    assertThat(saved.tickets().listActive()).singleElement()
        .satisfies(ticket -> assertThat(ticket.id()).isEqualTo(withdrawal));
    assertThat(saved.merges().find(withdrawal, TicketMergeDbo.key(withdrawal)).orElseThrow()
        .source()).isEqualTo(HEAD);
  }

  @Test
  void retainsFailedCleanupDiagnosticsAcrossRetryAndArchive() throws IOException {
    final TicketGitRepoStorage store = tickets.forBoard(board);
    final TicketId id = implementationTicket(store);
    final UUID invalidThread = UUID.randomUUID();
    final UUID failedThread = UUID.randomUUID();
    when(harness.start(any())).thenReturn(completed(QUESTION));
    run(next(""));
    store.cancellations().request(id, store.metadata(id).version(),
        store.input().current(id).orElseThrow().id(), "Reviewer");
    final UUID invalid = legacyFailure(store, id, invalidThread, State.INVALID_REPLY);
    store.cancellations().retry(id, store.metadata(id).version(), invalid);
    final UUID failed = legacyFailure(store, id, failedThread, State.FAILED);
    store.cancellations().retry(id, store.metadata(id).version(), failed);
    run(next(""));
    final TicketGitRepoStorage opened = reopened();
    assertThat(opened.metadata(id).status()).isEqualTo(TicketStatus.DONE);
    final TicketDiagnosticDbo first = opened.prompts().diagnostic(id, invalid).orElseThrow();
    assertThat(opened.retry(id, invalid).orElseThrow().operation()).isEqualTo(PromptType.CANCEL);
    assertThat(opened.retry(id, failed).orElseThrow().operation()).isEqualTo(PromptType.CANCEL);
    assertThat(first.contract()).contains("cancel-v1");
    assertThat(first.code()).isEqualTo("REPLY_JSON_INVALID");
    assertThat(first.toString()).doesNotContain("raw trace", "/home/private");
    assertThat(opened.prompts().diagnostic(id, failed).orElseThrow().code())
        .isEqualTo("CLEANUP_FAILED");
    final TicketConversationLookup lookup = conversations();
    assertThat(lookup.forBlocker(board, id, new TicketBlocker(Kind.INVALID_REPLY, invalid))
        .flatMap(Origin::threadId)).contains(invalidThread);
    assertThat(lookup.forBlocker(board, id, new TicketBlocker(Kind.EXECUTION_ERROR, failed))
        .flatMap(Origin::threadId)).contains(failedThread);
    verify(harness).start(any());
  }

  private UUID legacyFailure(TicketGitRepoStorage store, TicketId id, UUID thread, State state)
      throws IOException {
    final RenderedPrompt prompt = prompts.forBoard(board).render(PromptType.CANCEL,
        new PromptInput.Saved(id, PromptWork.empty()));
    final TicketPromptRequestDbo request = store.cancellations().claim(
        store.cancellations().current(id).orElseThrow(), ENGINE, prompt).orElseThrow();
    new TicketSessionStore(runtime, RepositoryYaml.builder().build()).record(board.id(), request,
        new HarnessResult("raw trace /home/private", Optional.empty(), Optional.empty(),
            Optional.of(thread)));
    final boolean invalid = state == State.INVALID_REPLY;
    final TicketDiagnosticDbo.Origin origin = invalid
        ? TicketDiagnosticDbo.Origin.VALIDATION : TicketDiagnosticDbo.Origin.AGENT;
    final TicketDiagnosticDbo diagnostic = AttemptDiagnostics.cleanup(request)
        .failure(origin, invalid ? "REPLY_JSON_INVALID" : "CLEANUP_FAILED", "Cleanup")
        .contract(Optional.of("cancel-v1"))
        .expected("Cleanup").observed("Unconfirmed").build();
    store.promptResponses().record(TicketHarnessRunner.failed(request, "raw trace /home/private")
        .toBuilder().successfullyCalled(true).sessionId(Optional.of(thread.toString())).build());
    store.cancellations().fail(request, state, "Cleanup failed", Optional.of(diagnostic));
    return request.id();
  }

  @Test
  void resumesAnInterviewWithLatestTestingHeadAndKeepsTheImplementation() throws IOException {
    final TicketGitRepoStorage store = tickets.forBoard(board);
    final TicketId id = create(store, TicketPriority.HIGH).id();
    when(harness.start(any())).thenReturn(completed(DESIGN), completed(IMPLEMENT),
        completed(QUESTION), completed(MERGED));
    run(next(""));
    run(next(""));
    final TicketInputDbo input = store.input().current(id).orElseThrow();
    assertThat(input.step()).contains(TicketStatus.RUNNING.substate().MERGING);
    when(merges.fetch(any(), any(), eq("test"))).thenReturn(HEAD);
    store.input().answer(id, input.ticketVersion(), input.id(), "Keep both");
    run(next(""));
    assertThat(store.metadata(id).status()).isEqualTo(TicketStatus.TEST);
    verify(git).publish(any(), any(), any());
    verify(merges, times(2)).fetch(any(), any(), eq("test"));
    final UUID last = store.prompts().history(id).getLast().request().id();
    assertThat(store.prompts().find(id, last).orElseThrow().message())
        .contains("Keep both", HEAD, SOURCE);
  }

  @ParameterizedTest
  @EnumSource(ManualTestReadiness.class)
  void releaseWarnsWithoutBlockingAndPreservesManualResults(ManualTestReadiness state)
      throws IOException {
    final TicketGitRepoStorage store = tickets.forBoard(board);
    final TicketId id = create(store, TicketPriority.HIGH).id();
    final Optional<UUID> goal = state == ManualTestReadiness.NO_GOALS ? Optional.empty()
        : Optional.of(store.goals().add(id, 1, "Tester", "Verify region").id());
    final TicketDbo testing = verified(store, id, HEAD);
    if (state == ManualTestReadiness.PASSED || state == ManualTestReadiness.FAILED) {
      store.testResponses().record(id, goal.orElseThrow(), 1, "Tester",
          state == ManualTestReadiness.PASSED ? TestResult.PASSED : TestResult.FAILED, "Checked");
    }
    final ReleaseReview review = new ReleaseReview(store);
    final TicketDbo release = release(store);
    final List<String> warnings = switch (state) {
      case NO_GOALS, PASSED -> List.of();
      case FAILED -> List.of("Manual testing failed.");
      case INCOMPLETE -> List.of("Manual testing is incomplete.");
    };
    assertThat(review.pending().warnings()).extracting(ReleaseReview.Issue::reason)
        .isEqualTo(warnings);
    assertThat(testing.ready()).isFalse();
    assertThat(review.pending().blockers()).isEmpty();
    start(store, release);
    when(merges.verify(any(), any(), any(), any()))
        .thenThrow(new GitCheckoutException("Deployment unavailable")).thenReturn(HEAD);
    run(next(""));
    store.releases().retryPreparation(release.id(), store.metadata(release.id()).version(), "");
    run(next(""));
    final long version = store.metadata(release.id()).version();
    final ReleaseReview.Result result = review.active(store.metadata(release.id()),
        store.releases().members(release.id())).orElseThrow();
    assertThat(result.blockers()).isEmpty();
    assertThat(result.warnings()).extracting(ReleaseReview.Issue::reason).isEqualTo(warnings);
    store.releases().decide(release.id(), version, true, BASE);
    run(next(""));
    verify(merges).report(any(), any(), any(), eq(true), anyString(), anyString());
    assertThat(store.metadata(id).status()).isEqualTo(TicketStatus.DONE);
    assertThat(ManualTestReadiness.check(store, store.metadata(id))).isEqualTo(state);
  }

  @ParameterizedTest
  @ValueSource(booleans = {true, false})
  void candidateRegressionTestsCombinedSourceAndFreezesRejectedEvidence(boolean aiOnly)
      throws IOException {
    final TicketGitRepoStorage store = tickets.forBoard(board);
    final TicketId first = store.tickets().createTicket(new TicketDraft("Search", "",
        TicketPriority.HIGH, true, ENGINE, ENGINE).toBuilder().aiTests(true).build()).id();
    final TicketId later = create(store, TicketPriority.HIGH).id();
    final TicketId empty = create(store, TicketPriority.MEDIUM).id();
    final UUID original = store.goals().add(first, 0, "Tester", "Find an order").id();
    store.goals().add(first, 1, "Tester", "Check totals");
    store.goals().add(later, 0, "Tester", "Find an order");
    store.goals().add(later, 1, "Tester", "Check permissions");
    for (final TicketId member : List.of(first, later, empty)) {
      verified(store, member, HEAD);
    }
    store.comments().add(first, "Tester", "Search history");
    store.attachments().add(first, "Tester", "search.txt", "text/plain",
        new ByteArrayInputStream(new byte[]{42}));
    store.testResponses().record(first, original, 1, "Tester", TestResult.PASSED, "Before");
    aiOnlyTesting(aiOnly);
    final TicketDbo release = release(store);
    final TicketId id = release.id();
    start(store, release);
    assertThatThrownBy(() -> start(store, release(store)))
        .isInstanceOf(TicketOptimisticLockingException.class);
    run(next(""));
    final CandidateTests tests = store.candidateTests();
    final CandidateBoard initial = tests.view(id);
    assertThat(store.attachments().list(id)).singleElement()
        .satisfies(file -> assertThat(file.originalFilename()).isEqualTo(first + "-search.txt"));
    assertThatThrownBy(() -> store.comments().add(first, "Tester", "Stale comment"))
        .isInstanceOf(TicketOptimisticLockingException.class);
    final long version = initial.ticket().version();
    assertThat(initial.column("To test")).hasSize(3);
    assertThat(initial.noGoals()).isOne();
    assertThat(initial.select(Optional.empty(), Mode.ALL, Scope.AI)).hasSize(2);
    assertThat(initial.select(Optional.empty(), Mode.ALL, Scope.MANUAL)).hasSize(2);
    assertThat(initial.select(Optional.of(first), Mode.ALL, Scope.ALL)).hasSize(2);
    assertThat(initial.release().targetBranch()).isEqualTo("canai-rc/" + id);
    final ObjectMapper json = new ObjectMapper();
    final CandidateRegression regression = new CandidateRegression(boards, merges,
        new HarnessRegistry(List.of(harness)), runs, runtime, json, mock(BoardProjectTrust.class));
    when(harness.start(any())).thenAnswer(call -> {
      final HarnessRequest request = call.getArgument(0);
      assertThat(request.prompt()).contains(BASE, first.value(), later.value());
      final List<Map<String, String>> reply = new ArrayList<>();
      for (final CandidateGoalDbo check : initial.select(Optional.empty(), Mode.ALL, Scope.ALL)) {
        assertThat(request.prompt()).contains(check.id().toString());
        final String verdict = check.goal().equals(original) ? "FAILED"
            : check.text().equals("Check permissions") ? "UNABLE_TO_TEST" : "PASSED";
        reply.add(Map.of("id", check.id().toString(), "verdict", verdict, "evidence",
            verdict.equals("FAILED") ? "Later change hides search" : "Checked " + check.text()));
      }
      return completed(json.writeValueAsString(reply));
    });
    regression.test(board, tests, id, version, 0, Optional.empty(), Mode.UNTESTED, Scope.ALL);
    verify(harness).start(any());
    final CandidateBoard tested = tests.view(id);
    assertThat(tested.passed()).isZero();
    assertThat(tested.failed()).isOne();
    assertThat(tested.eligible()).isEqualTo(2);
    assertThat(tested.select(Optional.empty(), Mode.FAILED, Scope.ALL))
        .extracting(CandidateGoalDbo::goal).containsExactly(original);
    assertThat(tested.select(Optional.empty(), Mode.UNTESTED, Scope.ALL)).hasSize(1);
    tests.human(id, version, 5, Optional.of(empty), Optional.empty(),
        CandidateEventDbo.Kind.PASS, "Smoke tested");
    tests.human(id, version, 6, Optional.of(first), Optional.of(original),
        CandidateEventDbo.Kind.FAIL, "Missing rows");
    tests.human(id, version, 7, Optional.of(later), Optional.empty(),
        CandidateEventDbo.Kind.BLOCKED, "Credentials unavailable");
    tests.human(id, version, 9, Optional.empty(), Optional.empty(),
        CandidateEventDbo.Kind.ACCEPT_AI, "Reviewed");
    assertThat(tests.view(id).passed()).isOne();
    assertThat(tests.view(id).select(Optional.empty(), Mode.ALL, Scope.ALL)).hasSize(4);
    assertThatThrownBy(() -> store.releases().decide(id, version, true, BASE, "", 5, "Stale"))
        .isInstanceOf(TicketOptimisticLockingException.class);
    assertThatThrownBy(() -> tests.run(id, version, 10, "Interrupted", snapshot -> {
      throw new AgentException("Interrupted");
    })).isInstanceOf(AgentException.class);
    regression.test(board, tests, id, version, 12, Optional.empty(), Mode.ALL, Scope.ALL);
    final CandidateBoard retested = tests.view(id);
    assertThat(retested.events()).hasSize(17);
    assertThat(retested.eligible()).isOne();
    assertThat(retested.column("Tested OK")).extracting(CandidateBoard.Card::id)
        .containsExactly(empty);
    store.releases().decide(id, version, false, BASE, "", 17, "Fix search first");
    run(next(""));
    verify(merges).report(any(), any(), any(), eq(false), eq("rejected_rc_" + id + ".md"),
        org.mockito.ArgumentMatchers.contains("Fix search first"));
    assertThat(store.releases().active()).isEmpty();
    assertThat(store.releases().history(first)).singleElement()
        .satisfies(entry -> assertThat(entry.label()).isEqualTo("Rejected candidate"));
    final String frozen = new CandidateReport(tests.view(id)).markdown();
    assertThat(frozen).contains("Missing rows", "Smoke tested", "UNABLE_TO_TEST", "ACCEPT_AI",
        "Later change hides search", "Test failed", "Credentials unavailable", BASE);
    aiOnlyTesting(false);
    store.testResponses().record(first, original, 1, "Tester", TestResult.FAILED, "After");
    final TicketDbo next = release(store);
    start(store, next);
    assertThat(tests.view(next.id()).column("To test")).hasSize(3);
    assertThat(new CandidateReport(tests.view(id)).markdown()).isEqualTo(frozen);
    assertThatThrownBy(() -> tests.human(id, version, 18, Optional.of(first), Optional.empty(),
        CandidateEventDbo.Kind.PASS, "Late")).isInstanceOf(TicketOptimisticLockingException.class);
  }

  @ParameterizedTest
  @ValueSource(booleans = {true, false})
  void changedLegacyReadinessAfterAcceptanceDoesNotPreventTagging(boolean aiOnly)
      throws IOException {
    aiOnlyTesting(aiOnly);
    final TicketGitRepoStorage store = tickets.forBoard(board);
    final TicketId id = create(store, TicketPriority.HIGH).id();
    final TicketDbo testing = verified(store, id, HEAD);
    final TicketDbo ready = store.tickets().saveTicket(testing.toBuilder().ready(true).build());
    final TicketDbo release = release(store);
    start(store, release);
    run(next(""));
    store.releases().decide(release.id(), store.metadata(release.id()).version(), true, BASE);
    assertThatThrownBy(() -> store.tickets().saveTicket(ready.toBuilder().ready(false).build()))
        .isInstanceOf(TicketOptimisticLockingException.class);
    run(next(""));
    verify(merges).report(any(), any(), any(), eq(true), anyString(), anyString());
    assertThat(store.metadata(id).status()).isEqualTo(TicketStatus.DONE);
  }

  @Test
  void unfinishedCorrectionAfterAcceptancePreventsTagging() throws IOException {
    final TicketGitRepoStorage store = tickets.forBoard(board);
    final TicketId id = create(store, TicketPriority.HIGH).id();
    final TicketDbo testing = verified(store, id, HEAD);
    final TicketDbo release = release(store);
    start(store, release);
    run(next(""));
    store.releases().decide(release.id(), store.metadata(release.id()).version(), true, BASE);
    externalChange(store, testing.toBuilder().status(TicketStatus.RUNNING)
        .ticketSubState(Optional.of(TicketStatus.RUNNING.substate().IMPLEMENTING)).build());
    run(next(""));
    verify(merges, never()).report(any(), any(), any(), eq(true), anyString(), anyString());
    assertThat(store.metadata(release.id()).ticketSubState())
        .contains(TicketStatus.RUNNING.substate().AWAITING_ACCEPTANCE);
    assertThat(store.metadata(id).status()).isEqualTo(TicketStatus.RUNNING);
  }

  @Test
  void rechecksWorkAndCapturedIterationBeforeTagging() throws IOException {
    final TicketGitRepoStorage store = tickets.forBoard(board);
    final TicketId id = create(store, TicketPriority.HIGH).id();
    final TicketDbo testing = verified(store, id, HEAD);
    final TicketDbo ready = store.tickets().saveTicket(testing.toBuilder().ready(true).build());
    final TicketDbo release = release(store);
    start(store, release);
    run(next(""));
    final long version = store.metadata(release.id()).version();
    final TicketDbo running = externalChange(store, ready.toBuilder()
        .status(TicketStatus.RUNNING).ready(false)
        .ticketSubState(Optional.of(TicketStatus.RUNNING.substate().IMPLEMENTING)).build());
    assertThatThrownBy(() -> store.releases().decide(release.id(), version, true, BASE))
        .hasMessageContaining("running");
    externalChange(store, running.toBuilder().status(TicketStatus.TEST).responseVersion(2)
        .ticketSubState(Optional.empty()).ready(true).build());
    assertThatThrownBy(() -> store.releases().decide(release.id(), version, true, BASE))
        .hasMessageContaining("different revision");
    verify(merges, never()).report(any(), any(), any(), eq(true), anyString(), anyString());
  }

  @Test
  void preparesTheSnapshotAndArchivesOnlyItsTicketsWhileTestingContinues() throws IOException {
    final TicketGitRepoStorage store = tickets.forBoard(board);
    final TicketId id = create(store, TicketPriority.HIGH).id();
    final UUID goal = store.goals().add(id, 1, "Tester", "Verify the region").id();
    when(harness.start(any())).thenReturn(completed(DESIGN), completed(IMPLEMENT),
        completed(MERGED));
    run(next(""));
    run(next(""));
    final TicketDbo release = release(store);
    store.testResponses().record(id, goal, 1, "Tester", TestResult.PASSED, "OK");
    start(store, release);
    run(next(""));
    verify(merges).candidate(any(), any(), any());
    verify(merges, never()).report(any(), any(), any(), eq(true), anyString(), anyString());
    verify(hooks, never()).run(any(), eq(TicketHook.BEGIN_RELEASE_CANDIDATE), anyLong(),
        any(), any());
    final TicketDbo candidate = store.tickets().find(release.id()).orElseThrow();
    assertThat(candidate.ticketSubState())
        .contains(TicketStatus.RUNNING.substate().AWAITING_ACCEPTANCE);
    assertThat(candidate.releaseCandidate().orElseThrow().commitId()).isEqualTo(BASE);
    final TicketDbo late = create(store, TicketPriority.MEDIUM);
    when(harness.start(any())).thenReturn(completed(DESIGN), completed(IMPLEMENT),
        completed(MERGED));
    run(next(""));
    run(next(""));
    assertThat(store.metadata(late.id()).status()).isEqualTo(TicketStatus.TEST);
    assertThatThrownBy(() -> store.releases().decide(candidate.id(), candidate.version(), true,
        HEAD)).isInstanceOf(TicketOptimisticLockingException.class);
    assertThatThrownBy(() -> store.testResponses().record(id, goal, 1, "Tester",
        TestResult.FAILED, "Wrong region")).isInstanceOf(TicketOptimisticLockingException.class);
    store.candidateTests().human(candidate.id(), candidate.version(), 0, Optional.of(id),
        Optional.of(goal), CandidateEventDbo.Kind.FAIL, "Wrong region");
    assertThat(store.candidateTests().view(candidate.id()).failed()).isOne();
    store.releases().decide(candidate.id(), candidate.version(), true, BASE, "", 1, "Reviewed");
    run(next(""));
    final InOrder publication = inOrder(merges, hooks);
    publication.verify(merges).report(any(), any(), any(), eq(true),
        eq("canai_release_note_v1.md"), org.mockito.ArgumentMatchers.contains("Wrong region"));
    publication.verify(hooks).run(any(), eq(TicketHook.BEGIN_RELEASE_CANDIDATE), anyLong(),
        any(), any());
    assertThat(store.releases().active()).isEmpty();
    assertThat(store.releases().history(id)).singleElement()
        .satisfies(entry -> assertThat(entry.label()).isEqualTo("Released v1"));
    assertThat(store.metadata(candidate.id()).status()).isEqualTo(TicketStatus.DONE);
    assertThat(store.metadata(id).status()).isEqualTo(TicketStatus.DONE);
    assertThat(store.testResponses().find(id, goal, 1)).hasValueSatisfying(response -> {
      assertThat(response.result()).isEqualTo(TestResult.PASSED);
      assertThat(response.comment()).isEqualTo("OK");
    });
    assertThat(memories.suggestionsForBoard(board).pending(id)).hasSize(1);
    assertThat(store.metadata(late.id()).status()).isEqualTo(TicketStatus.TEST);
  }

  @Test
  void failedManualTestCanBeCorrectedThenRevertedIncludingBothIterations() throws IOException {
    legacyPublishingContracts();
    final TicketGitRepoStorage store = tickets.forBoard(board);
    final TicketId id = create(store, TicketPriority.HIGH).id();
    final UUID goal = store.goals().add(id, 1, "Tester", "Verify region").id();
    final String corrected = "d".repeat(40);
    final String fix = "e".repeat(40);
    final AtomicReference<String> source = new AtomicReference<>(BASE);
    doAnswer(call -> new Checkout(Files.createDirectories(call.getArgument(1)),
        call.getArgument(2), source.get(), BASE)).when(git)
        .open(any(), any(), any(), any(), anyBoolean(), any());
    when(git.publish(any(), any(), anyString())).thenAnswer(call -> source.get());
    when(merges.includes(any(), eq(fix), eq(HEAD))).thenReturn(true);
    when(merges.fetch(any(), any(), eq("test"))).thenReturn(BASE, HEAD, corrected);
    when(merges.integrated(any(), any())).thenReturn(HEAD, corrected);
    when(merges.verifyRevert(any(), any(), any(), any(), any())).thenReturn("f".repeat(40));
    when(harness.start(any())).thenReturn(completed(DESIGN)).thenAnswer(call -> {
      final HarnessRequest request = call.getArgument(0);
      final UUID exchange = UUID.fromString(request.runDirectory().getFileName().toString());
      source.set(SOURCE);
      assertThat(refresh(exchange)).startsWith("READY");
      assertThat(publish(exchange, SOURCE, BASE, List.of())).isEqualTo("PUBLISHED " + HEAD);
      return completed(published(SUPPORTED, HEAD));
    }).thenReturn(completed(QUESTION)).thenAnswer(call -> {
      final HarnessRequest request = call.getArgument(0);
      assertThat(request.prompt()).contains("Wrong region", "North", "testingCommit");
      final UUID exchange = UUID.fromString(request.runDirectory().getFileName().toString());
      source.set(fix);
      assertThat(refresh(exchange)).startsWith("READY");
      assertThat(publish(exchange, fix, HEAD, List.of())).isEqualTo("PUBLISHED " + corrected);
      return completed(published(SUPPORTED, corrected));
    }).thenReturn(completed("""
            {"outcome":"reverted","summary":"Removed changes.","commits":[]}
            """));
    run(next(""));
    run(next(""));
    final MemorySuggestionService reviews = memories.suggestionsForBoard(board);
    final UUID decision = reviews.pending(id).getFirst().suggestion().id();
    final KnowledgeSnapshot first = reviews.snapshot();
    reviews.reject(decision);
    store.testResponses().record(id, goal, 1, "Tester", TestResult.FAILED, "Wrong region");
    TestResolution.FIX.queue(store, id, store.metadata(id).version(), 1);
    assertThat(new ReleaseReview(store).pending().blockers().getFirst().reason())
        .contains("running");
    run(next(""));
    assertThat(new ReleaseReview(store).pending().blockers().getFirst().reason())
        .contains("Needs input");
    final TicketInputDbo input = store.input().current(id).orElseThrow();
    store.input().answer(id, input.ticketVersion(), input.id(), "North");
    run(next(""));
    assertThat(store.metadata(id).responseVersion()).isEqualTo(2);
    assertThat(reviews.pending(id)).isEmpty();
    assertThat(reviews.history()).singleElement()
        .satisfies(review -> assertThat(review.id()).isEqualTo(decision));
    assertThat(reviews.snapshot().lessons()).isEqualTo(first.lessons());
    assertThat(new ReleaseReview(store).pending().warnings().getFirst().reason())
        .contains("incomplete");
    store.testResponses().record(id, goal, 2, "Tester", TestResult.FAILED, "Still wrong");
    assertThatThrownBy(() ->
        TestResolution.REVERT.queue(store, id, store.metadata(id).version(), 1))
        .isInstanceOf(TicketOptimisticLockingException.class);
    TestResolution.REVERT.queue(store, id, store.metadata(id).version(), 2);
    run(next(""));
    verify(merges).publishRevert(any(), any(), any(), any(), eq(List.of(corrected, HEAD)));
    assertThat(store.metadata(id).status()).isEqualTo(TicketStatus.DONE);
    assertThat(new ReleaseReview(store).pending().blockers()).isEmpty();
    final TicketId dependent = dependent(store, "Requires region", true, id);
    assertThat(eligible()).isEmpty();
    assertThat(dependencies.snapshot(board, store).check(store.metadata(dependent)).reason())
        .contains(id.value(), "change reverted");
  }

  @Test
  void aFailedCandidateCannotBeAcceptedAndCanBeAbandoned() throws IOException {
    final TicketGitRepoStorage store = tickets.forBoard(board);
    final TicketDbo release = release(store);
    start(store, release);
    when(merges.verify(any(), any(), any(), any()))
        .thenThrow(new GitCheckoutException("Wrong revision"));
    run(next(""));
    final TicketDbo failed = store.tickets().find(release.id()).orElseThrow();
    assertThat(failed.ticketSubState())
        .contains(TicketStatus.RUNNING.substate().PREPARATION_FAILED);
    assertThat(RecoveryFailure.current(store, failed.metadata()).orElseThrow().kind())
        .isEqualTo(RecoveryFailure.Kind.PREPARATION);
    assertThatThrownBy(() -> store.releases().decide(failed.id(), failed.version(), true, BASE))
        .isInstanceOf(TicketOptimisticLockingException.class);
    store.releases().decide(failed.id(), failed.version(), false, "");
    assertThat(store.releases().active()).isEmpty();
    verify(merges, never()).candidate(any(), any(), any());
  }

  @Test
  void aFailedTagRequiresAnotherDecisionAndDoesNotRedeploy() throws IOException {
    final TicketGitRepoStorage store = tickets.forBoard(board);
    final TicketDbo release = release(store);
    start(store, release);
    run(next(""));
    assertThat(RecoveryFailure.current(store, store.metadata(release.id()))).isEmpty();
    store.releases().decide(release.id(), store.metadata(release.id()).version(), true, BASE);
    doThrow(new GitCheckoutException("Moved candidate")).when(merges)
        .report(any(), any(), any(), eq(true), anyString(), anyString());
    run(next(""));
    assertThat(store.metadata(release.id()).ticketSubState())
        .contains(TicketStatus.RUNNING.substate().AWAITING_ACCEPTANCE);
    assertThat(RecoveryFailure.current(store, store.metadata(release.id())).orElseThrow().kind())
        .isEqualTo(RecoveryFailure.Kind.APPROVAL);
    verify(merges).candidate(any(), any(), any());
    assertThatThrownBy(() -> store.releases().decide(release.id(),
        store.metadata(release.id()).version(), false, BASE))
        .isInstanceOf(TicketOptimisticLockingException.class);
    verify(hooks, never()).run(any(), eq(TicketHook.BEGIN_RELEASE_CANDIDATE), anyLong(),
        any(), any());
    org.mockito.Mockito.doNothing().when(merges)
        .report(any(), any(), any(), eq(true), anyString(), anyString());
    store.releases().decide(release.id(), store.metadata(release.id()).version(), true, BASE);
    run(next(""));
    assertThat(store.releases().active()).isEmpty();
  }

  @Test
  void seeDoesNotBlockOrResumeTheReferencedConversation() throws IOException {
    final TicketGitRepoStorage store = tickets.forBoard(board);
    final TicketId failed = dependent(store, "Obsolete instructions", true);
    when(harness.start(any())).thenReturn(completed("invalid"));
    run(next(""));
    store.archiveInvalidReply(failed, store.metadata(failed).version(),
        store.blocker(failed).orElseThrow().reference());
    final TicketId unfinished = dependent(store, "Unfinished prerequisite", true, failed);
    final TicketId fresh = dependent(store, "New instructions", true);
    store.references().replace(fresh, List.of(), List.of(unfinished, failed));
    assertThat(eligible()).containsExactly(fresh);
    when(harness.start(any())).thenAnswer(call -> {
      final HarnessRequest request = call.getArgument(0);
      assertThat(request.thread()).isEmpty();
      assertThat(request.prompt()).contains("New instructions")
          .doesNotContain(failed.value(), unfinished.value(), "Obsolete instructions",
              "Unfinished prerequisite");
      return completed(QUESTION);
    });
    run(next(""));
    assertThat(store.input().current(fresh)).isPresent();
    assertThat(store.metadata(failed).status()).isEqualTo(TicketStatus.DONE);
  }

  @Test
  void ordersAChainParallelSiblingsAndTheirJoinByVerifiedChanges() throws IOException {
    final TicketGitRepoStorage store = tickets.forBoard(board);
    final TicketId a = dependent(store, "CA-261218-7E4A8B", false);
    final TicketId b = dependent(store, "CA-261218-ULYEVP", true, a);
    final TicketId sibling = dependent(store, "Sibling", false, a);
    final TicketId join = dependent(store, "Join", false, b, sibling);
    final TicketId unrelated = dependent(store, "Independent", true);
    assertThat(eligible()).containsExactlyInAnyOrder(a, unrelated);
    verify(git, never()).open(any(), any(), any(), any(), anyBoolean(), any());
    verify(harness, never()).start(any());

    final String foundation = "1".repeat(40);
    final String left = "2".repeat(40);
    final String right = "3".repeat(40);
    final TicketDbo tested = verified(store, a, foundation);
    when(merges.testing(any(), eq(BASE), eq(SOURCE), eq(foundation)))
        .thenReturn(Membership.RETAINED);
    assertThat(eligible()).containsExactlyInAnyOrder(b, sibling, unrelated);
    verify(merges, times(1)).testing(any(), eq(BASE), eq(SOURCE), eq(foundation));
    store.tickets().saveTicket(tested.toBuilder().status(TicketStatus.DONE).build());
    tickets.refresh(board);
    final TicketWorkCandidate candidate = queue.scan(settings.loadScheduling(), Instant.now(),
        key -> false).stream().filter(row -> row.ticket().id().equals(b)).findFirst().orElseThrow();
    when(harness.start(any())).thenReturn(completed(QUESTION));
    run(candidate);
    verify(git).open(any(), any(), eq(TicketBranchName.forTicket(candidate.ticket())), eq(BASE),
        eq(true), any());
    assertThat(store.input().current(b)).isPresent();
    assertThat(eligible()).containsExactlyInAnyOrder(sibling, unrelated);
    verified(store, sibling, right);
    when(merges.testing(any(), eq(BASE), eq(SOURCE), eq(right)))
        .thenReturn(Membership.RETAINED);
    assertThat(eligible()).containsExactly(unrelated);
    verified(store, b, left);
    when(merges.testing(any(), eq(BASE), eq(SOURCE), eq(left)))
        .thenReturn(Membership.RETAINED);
    assertThat(eligible()).containsExactlyInAnyOrder(join, unrelated);

    when(merges.testing(any(), eq(BASE), eq(SOURCE), eq(foundation)))
        .thenReturn(Membership.MISSING);
    assertThat(eligible()).containsExactly(unrelated);
    assertThat(dependencies.snapshot(board, store).check(store.metadata(join)).reason())
        .contains(a.value(), "missing the verified commit");
    verify(harness, times(1)).start(any());
  }

  @Test
  void displayUsesTheLastRemoteProofWhileWorkersRevalidate() throws IOException {
    final TicketGitRepoStorage store = tickets.forBoard(board);
    final TicketId base = dependent(store, "Base", true);
    final TicketId child = dependent(store, "Child", true, base);
    verified(store, base, HEAD);
    when(merges.testing(any(), eq(BASE), eq(SOURCE), eq(HEAD)))
        .thenReturn(Membership.RETAINED);
    final TicketGitRepoStorage view = store.display();
    assertThat(dependencies.display(board, view).forCard(view.metadata(child)).allowed()).isFalse();
    verify(merges, never()).testing(any(), any(), any(), any());
    dependencies.verifyForDisplay(board, store);
    when(merges.testing(any(), eq(BASE), eq(SOURCE), eq(HEAD)))
        .thenReturn(Membership.MISSING);
    assertThat(dependencies.display(board, view).forCard(view.metadata(child)).allowed()).isTrue();
    assertThat(dependencies.snapshot(board, store).check(store.metadata(child)).allowed()).isFalse();
    dependencies.verifyForDisplay(board, store);
    assertThat(dependencies.display(board, view).forCard(view.metadata(child)).reason())
        .contains("missing the verified commit");
  }

  @Test
  void displayUsesPublishedRefreshHistoryWithoutCheckingGitOnEachRead() throws IOException {
    final TicketGitRepoStorage store = tickets.forBoard(board);
    final TicketId base = dependent(store, "Foundation", false);
    final TicketDbo ticket = staleCheckout(store, base);
    final TicketRefreshDbo attempt = store.refreshes().reserve(ticket.metadata(), true,
        base + "=" + HEAD, BASE);
    final TicketGitRepoStorage started = store.display();
    dependencies.verifyForDisplay(board, store);
    assertThat(dependencies.display(board, started).forCard(ticket.metadata()).reason())
        .contains("Unfinished refresh");
    store.refreshes().fail(attempt, Outcome.CONFLICT);
    final TicketGitRepoStorage failed = store.display();
    assertThat(started.refreshes().history(ticket.id())).containsExactly(attempt);
    assertThat(failed.refreshes().history(ticket.id())).extracting(TicketRefreshDbo::outcome)
        .containsExactly(Outcome.CONFLICT);
    assertThat(dependencies.display(board, failed).forCard(ticket.metadata()).reason())
        .contains("Checking the ticket checkout");
    dependencies.verifyForDisplay(board, store);
    final DependencyGate.Decision decision = dependencies.display(board, failed)
        .forCard(ticket.metadata());
    assertThat(decision.reason()).contains("Resolve conflicting changes");
    assertThat(decision.automatic()).isFalse();
    verify(git).pins(any(), any(), any(), any());
    verify(merges).inspect(any(), any(), eq(SOURCE), eq(HEAD));
  }

  @Test
  @Tag("native-filesystem")
  void missingAndArchivedFailuresBothExplainWhyReadyWorkIsBlocked() throws IOException {
    final TicketGitRepoStorage store = tickets.forBoard(board);
    final TicketId failed = dependent(store, "Failure", true);
    final TicketId missing = dependent(store, "Missing", true);
    final TicketId child = dependent(store, "Join", true, failed, missing);
    Files.move(store.checkout().resolve(CanaiDirectory.NAME).resolve("tickets")
        .resolve(missing.value()), home.resolve("removed"));
    tickets.refresh(board);
    when(harness.start(any())).thenReturn(completed("invalid"));
    run(next(""));
    store.archiveInvalidReply(failed, store.metadata(failed).version(),
        store.blocker(failed).orElseThrow().reference());
    assertThat(eligible()).isEmpty();
    final DependencyGate.Decision decision = dependencies.snapshot(board, store)
        .forCard(store.metadata(child));
    assertThat(decision.blockers()).extracting(DependencyGate.Blocker::id)
        .containsExactlyInAnyOrder(failed, missing);
    assertThat(decision.blockers()).extracting(DependencyGate.Blocker::reason)
        .anyMatch(reason -> reason.contains("archived after failure"))
        .anyMatch(reason -> reason.contains("missing"));
    assertThat(store.metadata(child).ready()).isTrue();
  }

  @Test
  void higherPrioritySkipDesignRechecksManualFailureAfterClaimBeforeOpening() throws IOException {
    final TicketGitRepoStorage store = tickets.forBoard(board);
    final TicketId base = dependent(store, "Base", false);
    final TicketId child = dependent(store, "Urgent", true, base);
    store.tickets().saveTicket(store.tickets().find(child).orElseThrow().toBuilder()
        .priority(TicketPriority.EMERGENCY).build());
    final TicketId unrelated = dependent(store, "Independent", true);
    assertThat(eligible()).containsExactlyInAnyOrder(base, unrelated);
    verified(store, base, HEAD);
    when(merges.testing(any(), eq(BASE), eq(SOURCE), eq(HEAD)))
        .thenReturn(Membership.RETAINED);
    final TicketWorkCandidate urgent = next("");
    assertThat(urgent.ticket().id()).isEqualTo(child);
    final TicketLeaseDbo lease = workflow.claim(urgent, UUID.randomUUID()).orElseThrow();
    final UUID goal = store.goals().add(base, 0, "Reviewer", "Works").id();
    store.testResponses().record(base, goal, 1, "Reviewer", TestResult.FAILED, "Broken");
    workflow.run(new TicketExecution(board, store, lease), urgent.ticket());
    store.leases().release(lease);
    assertThat(store.metadata(child).ready()).isTrue();
    assertThat(store.metadata(child).status()).isEqualTo(TicketStatus.TODO);
    assertThat(eligible()).containsExactly(unrelated);
    verify(git, never()).open(any(), any(), any(), any(), anyBoolean(), any());
    verify(harness, never()).start(any());
  }

  @Test
  void rechecksBeforeLeaseAndResumeAndPreservesAnswersOnStalePins() throws IOException {
    final TicketGitRepoStorage store = tickets.forBoard(board);
    final TicketId a = dependent(store, "Foundation", false);
    final TicketId b = dependent(store, "Design", false, a);
    final TicketDbo tested = verified(store, a, HEAD);
    when(merges.testing(any(), eq(BASE), eq(SOURCE), eq(HEAD)))
        .thenReturn(Membership.RETAINED);
    final TicketWorkCandidate scanned = next("");
    final UUID goal = store.goals().add(a, 0, "human", "Works").id();
    store.testResponses().record(a, goal, 1, "human", TestResult.FAILED, "Broken");
    assertThat(workflow.claim(scanned, UUID.randomUUID())).isEmpty();
    assertThat(store.leases().current(b)).isEmpty();
    assertThat(dependencies.snapshot(board, store).check(store.metadata(b)).reason())
        .contains("manual test failed");
    store.testResponses().record(a, goal, 1, "human", TestResult.PASSED, "OK");
    final TicketDbo running = store.tickets().saveTicket(store.tickets().find(b).orElseThrow()
        .toBuilder().status(TicketStatus.RUNNING).ready(false)
        .ticketSubState(Optional.of(TicketStatus.RUNNING.substate().DESIGNING)).build());
    final TicketInputDbo round = store.input().request(b, running.version(), "Which?");
    store.input().answer(b, running.version(), round.id(), "This one.");
    final TicketWorkCandidate ready = next("");
    when(git.pins(any(), any(), any(), any())).thenReturn(
        List.of(new GitTicketWorkspace.Pin(home, DEPLOYMENT)));
    when(merges.inspect(any(), any(), eq(SOURCE), eq(HEAD))).thenReturn(Membership.OUTDATED);
    run(ready);
    assertThat(store.input().current(b).orElseThrow().readyToResume()).isTrue();
    assertThat(dependencies.snapshot(board, store).check(store.metadata(b)).stale()).isTrue();
    verify(git, never()).open(any(), any(), any(), any(), anyBoolean(), any());
    verify(harness, never()).start(any());
    doAnswer(call -> {
      assertThat(store.refreshes().history(b)).extracting(TicketRefreshDbo::outcome)
          .containsExactly(Outcome.STARTED);
      when(git.pins(any(), any(), any(), any())).thenReturn(List.of());
      call.<Runnable>getArgument(4).run();
      return null;
    }).when(git).refresh(any(), any(), any(), argThat(request -> request.design()
        && request.testing().equals(BASE)), any());
    assertThat(eligible()).isEmpty();
    assertThat(store.refreshes().history(b)).singleElement().satisfies(attempt -> {
      assertThat(attempt.automatic()).isTrue();
      assertThat(attempt.outcome()).isEqualTo(Outcome.RESTARTED);
    });
    assertThat(store.input().transcript(b)).hasSize(1);
    assertThat(store.input().transcript(b).getFirst().questions().getFirst().answer())
        .contains("This one.");
    assertThat(store.metadata(b).version()).isGreaterThan(running.version());
    assertThat(eligible()).containsExactly(b);
    store.testResponses().record(a, goal, 1, "human", TestResult.FAILED, "Broken");
    TestResolution.REVERT.queue(store, a, tested.version(), 1);
    assertThat(eligible()).containsExactly(a);
    assertThat(dependencies.snapshot(board, store).check(store.metadata(b)).reason())
        .contains("revert in progress");
  }

  @Test
  void concurrentScansReserveOnlyOnceAcrossRestartUntilARequiredRevisionChanges()
      throws Exception {
    final TicketGitRepoStorage store = tickets.forBoard(board);
    final TicketId base = dependent(store, "Foundation", false);
    final TicketDbo ticket = staleCheckout(store, base);
    final TicketId id = ticket.id();
    doThrow(new GitCheckoutException("Injected failure"))
        .when(git).refresh(any(), any(), any(), any(), any());
    try (final ExecutorService workers = Executors.newFixedThreadPool(2)) {
      final Future<List<TicketId>> first = workers.submit(this::eligible);
      final Future<List<TicketId>> second = workers.submit(this::eligible);
      assertThat(first.get(10, TimeUnit.SECONDS)).isEmpty();
      assertThat(second.get(10, TimeUnit.SECONDS)).isEmpty();
    }
    assertThat(store.metadata(id)).isEqualTo(ticket.metadata());
    assertThat(store.refreshes().history(id)).extracting(TicketRefreshDbo::outcome)
        .containsExactly(Outcome.FAILED);
    final String unrelated = "1".repeat(40);
    when(sync.refresh(any(), any(), anyString()))
        .thenReturn(new Heads(Optional.of(unrelated)));
    when(merges.testing(any(), eq(unrelated), eq(SOURCE), eq(HEAD)))
        .thenReturn(Membership.RETAINED);
    final TicketGitRepoStorage reopened = new TicketGitRepoStorage(store.checkout(),
        new IdGenerator(), Clock.systemUTC(), () -> settings.loadTicketDefaults(board));
    assertThat(dependencies.snapshot(board, reopened).check(reopened.metadata(id)).reason())
        .contains("already attempted");
    assertThatThrownBy(() -> dependencies.refreshAutomatically(board, reopened, id,
        ticket.version()))
        .isInstanceOf(TicketOptimisticLockingException.class);
    assertThat(eligible()).isEmpty();
    verify(git).refresh(any(), any(), any(), any(), any());

    final UUID oldRevision = dependencies.snapshot(board, store).forCard(ticket.metadata())
        .refreshRevision().orElseThrow();
    final String correction = "2".repeat(40);
    verified(store, base, correction);
    when(merges.testing(any(), eq(unrelated), eq(SOURCE), eq(correction)))
        .thenReturn(Membership.RETAINED);
    when(merges.inspect(any(), any(), eq(SOURCE), eq(correction))).thenReturn(Membership.OUTDATED);
    assertThat(eligible()).isEmpty();
    assertThat(eligible()).isEmpty();
    verify(git, times(2)).refresh(any(), any(), any(), any(), any());
    assertThat(store.refreshes().history(id)).extracting(TicketRefreshDbo::requirements)
        .containsExactly(base + "=" + HEAD, base + "=" + correction);

    doAnswer(call -> {
      when(git.pins(any(), any(), any(), any())).thenReturn(List.of());
      call.<Runnable>getArgument(4).run();
      return null;
    }).when(git).refresh(any(), any(), any(), any(), any());
    assertThatThrownBy(() -> dependencies.refresh(board, store, id, ticket.version(), oldRevision))
        .isInstanceOf(TicketOptimisticLockingException.class);
    dependencies.refresh(board, store, id, ticket.version(),
        dependencies.snapshot(board, store).forCard(ticket.metadata()).refreshRevision()
            .orElseThrow());
    assertThat(store.refreshes().history(id).getLast().automatic()).isFalse();
    assertThat(store.refreshes().history(id).getLast().outcome()).isEqualTo(Outcome.RESTARTED);
    assertThat(eligible()).containsExactly(id);
  }

  @Test
  void unsafeOrInconclusiveCheckoutsDoNotConsumeAnAttempt() throws IOException {
    final TicketGitRepoStorage store = tickets.forBoard(board);
    final TicketDbo ticket = staleCheckout(store, dependent(store, "Foundation", false));
    final TicketId id = ticket.id();
    assertThat(queue.scan(settings.loadScheduling(), Instant.now(), key -> true)).isEmpty();
    final TicketLeaseDbo lease = store.leases().claim(ticket.metadata(), UUID.randomUUID(),
        Instant.EPOCH).orElseThrow();
    assertThat(eligible()).isEmpty();
    assertThat(dependencies.snapshot(board, store).forCard(ticket.metadata()).needsInput())
        .isFalse();
    final UUID revision = dependencies.snapshot(board, store).check(ticket.metadata())
        .refreshRevision().orElseThrow();
    assertThatThrownBy(() -> dependencies.refresh(board, store, id, ticket.version(), revision))
        .isInstanceOf(TicketOptimisticLockingException.class);
    store.leases().release(lease);
    final TicketInputDbo input = store.input().request(id, ticket.version(), "Choose?");
    assertThat(eligible()).isEmpty();
    assertThat(dependencies.snapshot(board, store).forCard(ticket.metadata()).reason())
        .contains("interview");
    store.input().answer(id, input.ticketVersion(), input.id(), "Yes");
    when(git.refreshBlocker(any())).thenReturn(Optional.of("Commit outstanding changes."));
    assertThat(eligible()).isEmpty();
    assertThat(dependencies.snapshot(board, store).forCard(ticket.metadata()).reason())
        .contains("Commit outstanding");
    when(git.refreshBlocker(any())).thenReturn(Optional.empty());
    when(merges.inspect(any(), any(), eq(SOURCE), eq(HEAD))).thenReturn(Membership.MISSING);
    assertThat(eligible()).isEmpty();
    assertThat(dependencies.snapshot(board, store).forCard(ticket.metadata()).reason())
        .contains("missing the verified commit");
    when(merges.inspect(any(), any(), eq(SOURCE), eq(HEAD)))
        .thenThrow(new GitCheckoutException("Unavailable objects"));
    assertThat(eligible()).isEmpty();
    assertThat(dependencies.snapshot(board, store).forCard(ticket.metadata()).reason())
        .contains("inconclusive");
    assertThat(store.refreshes().history(id)).isEmpty();
    verify(git, never()).refresh(any(), any(), any(), any(), any());
  }

  @Test
  void missingCommitInVerifiedMergeBlocksPublicationDespiteOutdatedPins() throws IOException {
    final TicketGitRepoStorage store = tickets.forBoard(board);
    final TicketDbo ticket = staleCheckout(store, dependent(store, "Foundation", false));
    final TicketId id = ticket.id();
    final String result = "3".repeat(40);
    final MergeRefs refs = new MergeRefs(TicketBranchName.forTicket(ticket.metadata()),
        SOURCE, "test", BASE, Optional.empty());
    final TicketDbo merging = store.beginIntegration(ticket.toBuilder()
        .ticketSubState(Optional.of(TicketStatus.RUNNING.substate().MERGING)).build(),
        new TicketMergeDbo(id, TicketMergeDbo.key(id), SOURCE, Optional.of(refs),
            Optional.of(result)));
    final GitTicketWorkspace.Pin verified =
        new GitTicketWorkspace.Pin(boards.sourceCheckoutDirectory(board), result);
    when(merges.inspect(any(), eq(verified), any(), any()))
        .thenReturn(Membership.MISSING);
    assertThat(dependencies.snapshot(board, store).forCard(merging.metadata()).reason())
        .contains("missing the verified commit");
    assertThat(eligible()).isEmpty();
    verify(git, never()).refresh(any(), any(), any(), any(), any());
    when(merges.inspect(any(), any(), eq(SOURCE), eq(HEAD))).thenReturn(Membership.RETAINED);
    assertThat(eligible()).containsExactly(id);
  }

  @Test
  void interruptedRefreshBlocksEvenAfterGitAdvancedUntilManualRecovery() throws IOException {
    final TicketGitRepoStorage store = tickets.forBoard(board);
    final TicketId base = dependent(store, "Foundation", false);
    final TicketDbo ticket = staleCheckout(store, base);
    final TicketId id = ticket.id();
    final TicketRefreshDbo pending = store.refreshes().reserve(ticket.metadata(), true,
        base + "=" + HEAD, BASE);
    when(git.pins(any(), any(), any(), any())).thenReturn(List.of());
    assertThat(eligible()).isEmpty();
    assertThat(dependencies.snapshot(board, store).forCard(ticket.metadata()).reason())
        .contains("Unfinished refresh");
    doAnswer(call -> {
      call.<Runnable>getArgument(4).run();
      return null;
    }).when(git).refresh(any(), any(), any(), any(), any());
    dependencies.refresh(board, store, id, ticket.version(),
        dependencies.snapshot(board, store).forCard(ticket.metadata()).refreshRevision()
            .orElseThrow());
    verify(git).recoverRefresh(any(), any(), any(),
        argThat(item -> item.id().equals(pending.id())));
    assertThat(store.refreshes().history(id)).extracting(TicketRefreshDbo::outcome)
        .containsExactly(Outcome.INTERRUPTED, Outcome.RESTARTED);
    assertThat(eligible()).containsExactly(id);
  }

  private static final String FOUNDATION = "1".repeat(40);
  private static final String INTERMEDIATE = "2".repeat(40);

  private TicketId matrixDependency(TicketGitRepoStorage store) {
    final TicketId base = dependent(store, "CA-261220-4FPPLD", true);
    final TicketId parent = dependent(store, "Intervening prerequisite", true, base);
    verified(store, base, FOUNDATION);
    verified(store, parent, INTERMEDIATE);
    when(merges.testing(any(), any(), any(), any())).thenReturn(Membership.RETAINED);
    when(merges.inspect(any(), any(), any(), any())).thenReturn(Membership.RETAINED);
    return parent;
  }

  @Test
  void bxhw8hRelocationReachesManualTestWithoutReview() throws IOException {
    final TicketGitRepoStorage store = tickets.forBoard(board);
    final TicketId id = dependent(store, "CA-261220-BXHW8H", true, matrixDependency(store));
    final String change = "Moved DeviceTokenRejected into RequestDeclined.kt.";
    when(harness.start(any())).thenReturn(completed(EMPTY.replace("Checked.", change)),
        completed(MERGED));
    run(next(""));
    verify(merges).verify(any(), any(), any(), eq(List.of()));
    verify(merges).publish(any(), any(), any(), eq(HEAD));
    assertThat(store.metadata(id).status()).isEqualTo(TicketStatus.TEST);
    assertThat(store.tested(id, 1).orElseThrow().source()).isEqualTo(SOURCE);
    assertThat(store.prompts().history(id)).extracting(item -> item.request().type())
        .containsExactly(PromptType.IMPLEMENTATION, PromptType.MERGE);
    assertThat(store.reviews().history(id)).isEmpty();
  }

  @Test
  void ule5heResumesTheSavedImplementationAgainstAdvancedTesting() throws IOException {
    final TicketGitRepoStorage store = tickets.forBoard(board);
    TicketId parent = matrixDependency(store);
    for (int index = 3; index <= 5; index++) {
      parent = dependent(store, "Matrix prerequisite " + index, true, parent);
      verified(store, parent, Integer.toString(index).repeat(40));
    }
    final TicketId id = dependent(store, "CA-261220-ULE5HE", true, parent);
    final String source = "a746fb6" + "0".repeat(33);
    final String summary = "Removed obsolete Matrix runtime. Tests passed.";
    when(git.publish(any(), any(), anyString())).thenReturn(source);
    when(harness.start(any())).thenReturn(completed(EMPTY.replace("Checked.", summary)),
        completed(MERGED));
    // Stop at the old gate, after implementation publication and before selecting a target.
    when(merges.inspect(any(), argThat(pin -> source.equals(pin.revision())), any(),
        eq(FOUNDATION))).thenReturn(Membership.UNAVAILABLE);
    run(next(""));
    final TicketMergeDbo saved = store.merges().find(id, TicketMergeDbo.key(id)).orElseThrow();
    assertThat(saved.source()).isEqualTo(source);
    assertThat(saved.inputs()).isEmpty();
    assertThat(store.metadata(id).ticketSubState())
        .contains(TicketStatus.RUNNING.substate().MERGING);
    assertThat(eligible()).isEmpty();
    assertThat(dependencies.snapshot(board, store).check(store.metadata(id)).reason())
        .contains("history unavailable");
    assertThat(store.prompts().history(id)).hasSize(1);
    final UUID exchange = store.prompts().history(id).getFirst().request().id();
    assertThat(saved.reportExchange()).contains(exchange);
    final Path workspace = TicketWorkspace.directory(runtime, board, id);
    final Path preserved = Files.writeString(workspace.resolve("work.txt"), "completed");

    final String advanced = "1359be2" + "0".repeat(33);
    when(sync.refresh(any(), any(), anyString()))
        .thenReturn(new Heads(Optional.of(advanced)));
    when(git.pins(any(), any(), any(), any())).thenReturn(List.of(
        GitTicketWorkspace.Pin.testing(home, BASE), new GitTicketWorkspace.Pin(home, source)));
    doReturn(Membership.RETAINED).when(merges).inspect(any(), any(), any(), any());
    dependencies.discardProofs();
    dependencies.verifyForDisplay(board, store);
    assertThat(dependencies.display(board, store.display()).forCard(store.metadata(id)).allowed())
        .isTrue();
    final TicketWorkCandidate candidate = next("");
    final TicketLeaseDbo lease = workflow.claim(candidate, UUID.randomUUID()).orElseThrow();
    workflow.run(new TicketExecution(board, store, lease), candidate.ticket());
    store.leases().release(lease);
    final TicketGitRepoStorage reopened = reopened();
    assertThat(reopened.metadata(id).status()).isEqualTo(TicketStatus.TEST);
    final TicketMergeDbo tested = reopened.tested(id, 1).orElseThrow();
    final MergeRefs refs = tested.inputs().orElseThrow();
    assertThat(refs.source()).isEqualTo(source);
    assertThat(refs.target()).isEqualTo(advanced);
    assertThat(preserved).hasContent("completed");
    assertThat(tested.implementation()).isEqualTo(saved.implementation());
    assertThat(tested.reportExchange()).contains(exchange);
    final List<TicketPromptExchange> history = reopened.prompts().history(id);
    assertThat(history).extracting(item -> item.request().type())
        .containsExactly(PromptType.IMPLEMENTATION, PromptType.MERGE);
    assertThat(mergeOperation(reopened, id, history.getLast().request().id())
        .at("/implementationVerification/summary").asText()).isEqualTo(summary);
    verify(git).publish(any(), any(), anyString());
    verify(git, never()).refresh(any(), any(), any(), any(), any());
    verify(merges).verify(any(), any(), eq(refs), eq(List.of()));
    verify(merges).publish(any(), any(), eq(refs), eq(HEAD));
  }

  @Test
  void resumesAnExistingCorrectionWithFeedbackAndItsOwnMergeDirectory() throws IOException {
    final TicketGitRepoStorage store = tickets.forBoard(board);
    final TicketId parent = matrixDependency(store);
    final TicketId id = dependent(store, "Existing correction", true, parent);
    final long version = store.metadata(id).version();
    final UUID review = UUID.randomUUID();
    final DependencyReviewDbo correction = new DependencyReviewDbo(id, review, version,
        store.timeLog().now(), Choice.CORRECT, parent, SOURCE, INTERMEDIATE, HEAD, BASE,
        "RequestDeclined.kt", "+class RequestDeclined", "Restore rejection handling");
    new ChildRecords<>(store.merges().board(), new TicketDocuments().dependencyReviews())
        .create(id, () -> correction);
    store.merges().create(id, () -> new TicketMergeDbo(id, review, HEAD, Optional.empty(),
        Optional.empty()));
    store.tickets().saveTicket(store.tickets().find(id).orElseThrow().toBuilder()
        .status(TicketStatus.RUNNING).ready(true)
        .ticketSubState(Optional.of(TicketStatus.RUNNING.substate().IMPLEMENTING)).build());
    tickets.refresh(board);
    when(git.open(any(), any(), any(), any(), eq(false), any())).thenAnswer(call ->
        new Checkout(call.getArgument(1), call.getArgument(2), HEAD, BASE));
    when(harness.start(any())).thenReturn(completed(EMPTY), completed(MERGED));
    run(next(""));
    final List<TicketPromptExchange> exchanges = store.prompts().history(id);
    assertThat(exchanges).extracting(item -> item.request().type())
        .containsExactly(PromptType.IMPLEMENTATION_RESUME, PromptType.MERGE);
    final UUID resume = exchanges.getFirst().request().id();
    assertThat(store.prompts().find(id, resume).orElseThrow().message())
        .contains(HEAD, INTERMEDIATE, "Restore rejection handling", "RequestDeclined.kt");
    verify(merges).open(any(), argThat(path -> path.endsWith(
        path.getFileSystem().getPath("correction-" + review, "merge-" + BASE))), any());
    assertThat(store.metadata(id).status()).isEqualTo(TicketStatus.TEST);
    assertThat(store.reviews().history(id)).containsExactly(correction);
    assertThat(store.merges().find(id, review).orElseThrow().source()).isEqualTo(HEAD);
  }

  private TicketDbo staleCheckout(TicketGitRepoStorage store, TicketId base) {
    final TicketId id = dependent(store, "Implementation", true, base);
    verified(store, base, HEAD);
    when(merges.testing(any(), eq(BASE), eq(SOURCE), eq(HEAD)))
        .thenReturn(Membership.RETAINED);
    when(git.pins(any(), any(), any(), any())).thenReturn(
        List.of(new GitTicketWorkspace.Pin(home, DEPLOYMENT)));
    when(merges.inspect(any(), any(), eq(SOURCE), eq(HEAD))).thenReturn(Membership.OUTDATED);
    return store.tickets().saveTicket(store.tickets().find(id).orElseThrow().toBuilder()
        .status(TicketStatus.RUNNING).ready(true)
        .ticketSubState(Optional.of(TicketStatus.RUNNING.substate().IMPLEMENTING)).build());
  }

  private List<TicketId> eligible() throws IOException {
    return queue.scan(settings.loadScheduling(), Instant.now(), key -> false).stream()
        .map(item -> item.ticket().id()).toList();
  }

  private static TicketId dependent(TicketGitRepoStorage store, String title, boolean skip,
      TicketId... links) {
    final TicketDraft draft = new TicketDraft(title, "Work", TicketPriority.MEDIUM, true,
        ENGINE, ENGINE).toBuilder().skipDesign(skip).build();
    return store.register(draft, List.of(), List.of(), List.of(), "Tester", List.of(),
        Optional.empty(), List.of(links)).id();
  }

  private static TicketDbo verified(TicketGitRepoStorage store, TicketId id, String revision) {
    final TicketDbo current = store.tickets().find(id).orElseThrow();
    final MergeRefs refs = new MergeRefs(TicketBranchName.forTicket(current.metadata()), HEAD,
        "test", SOURCE, Optional.empty());
    final TicketDbo merging = store.beginIntegration(current.toBuilder().ready(false)
        .status(TicketStatus.RUNNING)
        .ticketSubState(Optional.of(TicketStatus.RUNNING.substate().MERGING)).build(),
        new TicketMergeDbo(id, TicketMergeDbo.key(id), HEAD, Optional.of(refs),
            Optional.of(revision)));
    return store.beginManualTest(merging);
  }

  private static TicketDbo externalChange(TicketGitRepoStorage store, TicketDbo ticket)
      throws IOException {
    at(store.checkout().resolve(CanaiDirectory.NAME).resolve("tickets")
        .resolve(ticket.id().value()).resolve("ticket.yml")).write(TicketYaml.bytes(ticket.metadata()));
    store.refresh();
    return ticket;
  }

  private void start(TicketGitRepoStorage store, TicketDbo release) throws IOException {
    new ReleaseStart(boards, merges).start(board, store, release.releaseCandidate().orElseThrow(),
        () -> release);
  }

  private static TicketDbo release(TicketGitRepoStorage store) {
    return store.tickets().createTicket(TicketDraft.release(
        new ReleaseCandidate(HEAD, "test", "main", "v1"), store.tickets().newDraftId(),
        Instant.now(), ENGINE, ENGINE));
  }

  private static TicketDbo storeReadyInterview(TicketGitRepoStorage store, TicketPriority priority) {
    final TicketDbo ticket = store.tickets().saveTicket(create(store, priority).toBuilder()
        .status(TicketStatus.RUNNING).ready(false)
        .ticketSubState(Optional.of(TicketStatus.RUNNING.substate().DESIGNING)).build());
    final TicketInputDbo round = store.input().request(ticket.id(), ticket.version(), "Which?");
    store.input().answer(ticket.id(), round.ticketVersion(), round.id(), "This one.");
    return ticket;
  }

  private BoardBaseDbo secondBoard() throws IOException {
    final BoardBaseDbo second = register(boards, "two", "checkout");
    settings.saveBoardSettings(second, settings.loadActualSettings(board).orElseThrow());
    return second;
  }

  private TicketWorkCandidate next(String after) throws IOException {
    return TicketWorkOrder.next(queue.scan(settings.loadScheduling(), Instant.now(), key -> false),
        after).orElseThrow();
  }

  private void run(TicketWorkCandidate candidate) throws IOException {
    final TicketLeaseDbo lease = candidate.store().leases().claim(candidate.ticket(),
        UUID.randomUUID(), candidate.cutoff()).orElseThrow();
    workflow.run(new TicketExecution(candidate.board(), candidate.store(), lease),
        candidate.ticket());
    candidate.store().leases().release(lease);
  }

  private static TicketDbo create(TicketGitRepoStorage store, TicketPriority priority) {
    return store.tickets().createTicket(new TicketDraft("Use a region", "", priority, true,
        ENGINE, ENGINE));
  }

  private static TicketId implementationTicket(TicketGitRepoStorage store) {
    return store.tickets().createTicket(new TicketDraft("Region", "", TicketPriority.HIGH, true,
        ENGINE, ENGINE).toBuilder().skipDesign(true).build()).id();
  }

  private static HarnessRun completed(String reply) {
    return completed(reply, Optional.empty());
  }

  private static HarnessRun completed(String reply, Optional<UUID> thread) {
    return new HarnessRun() {
      @Override
      public CompletionStage<HarnessResult> completion() {
        return CompletableFuture.completedFuture(
            new HarnessResult(reply, Optional.empty(), Optional.empty(), thread));
      }

      @Override
      public void cancel() {
      }
    };
  }
}
