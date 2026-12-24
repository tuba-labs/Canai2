package org.tubalabs.canai.app.ai;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.awaitility.Awaitility.await;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import java.io.IOException;
import java.nio.file.Path;
import java.time.Duration;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.NoSuchElementException;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.springframework.boot.web.context.WebServerInitializedEvent;
import org.springframework.boot.web.server.WebServer;
import org.tubalabs.canai.app.ai.ResourceLeaseManager.Run;
import org.tubalabs.canai.app.board.data.BoardMcpAccess;
import org.tubalabs.canai.app.board.data.BoardMcpAccess.Origin;
import org.tubalabs.canai.app.board.data.BoardMcpAccess.Scope;
import org.tubalabs.canai.app.board.registration.BoardBaseDbo;
import org.tubalabs.canai.app.board.registration.BoardBaseService;
import org.tubalabs.canai.app.restart.RestartAdmission;
import org.tubalabs.canai.app.settings.BoardSettingsManager;
import org.tubalabs.canai.app.settings.YoloSettingsDbo;
import org.tubalabs.canai.board.BoardSettingsDbo;
import org.tubalabs.canai.board.ticket.TicketId;
import org.tubalabs.canai.board.ticket.prompts.TicketPromptRequestDbo;
import org.tubalabs.canai.http.permissions.AgentPermissions;
import org.tubalabs.canai.http.permissions.PermissionGuide;
import org.tubalabs.canai.integration.ai.AgentException;
import org.tubalabs.canai.integration.ai.EngineChoice;
import org.tubalabs.canai.integration.ai.Harness;
import org.tubalabs.canai.integration.ai.HarnessRegistry;
import org.tubalabs.canai.integration.ai.HarnessRequest;
import org.tubalabs.canai.integration.ai.HarnessRequest.Access;
import org.tubalabs.canai.integration.ai.HarnessResult;
import org.tubalabs.canai.integration.ai.HarnessRun;
import org.tubalabs.canai.integration.ai.McpConnection;
import org.tubalabs.canai.integration.ai.prompts.PromptType;

@Timeout(10)
class ManagedLeaseTest {
  private static final Duration TIMEOUT = Duration.ofMinutes(5);
  private final BoardSettingsManager settings = mock(BoardSettingsManager.class);
  private final ResourceLeaseManager leases = new ResourceLeaseManager(settings);
  private final BoardBaseDbo board = new BoardBaseDbo("team", "Team", "git", null);
  private final BoardBaseService boards = mock(BoardBaseService.class);
  private final RestartAdmission admission = new RestartAdmission();
  private final BoardMcpAccess access = new BoardMcpAccess(boards, leases, admission);
  private final HarnessRunManager runs = new HarnessRunManager(settings, Optional.of(access));
  private final Harness harness = mock(Harness.class);
  private final HarnessRun process = mock(HarnessRun.class);
  private CompletableFuture<HarnessResult> completion;
  private final TicketPromptRequestDbo exchange = new TicketPromptRequestDbo(
      new TicketId("CA-261219-ABC234"), UUID.randomUUID(), PromptType.IMPLEMENTATION,
      "fixture", new EngineChoice("fixture", null, null), OffsetDateTime.now(),
      Optional.of("c".repeat(40)));
  private McpConnection connection;
  private Scope scope;

  @BeforeEach
  void prepare() throws IOException {
    when(settings.loadScheduling()).thenReturn(BoardSettingsDbo.builder()
        .maxResourceLeases(Optional.of(1)).readOnlyParallelism(Optional.of(1)).build());
    when(boards.find(board.id())).thenReturn(Optional.of(board));
    final WebServerInitializedEvent event = mock(WebServerInitializedEvent.class);
    final WebServer server = mock(WebServer.class);
    when(event.getWebServer()).thenReturn(server);
    when(server.getPort()).thenReturn(8081);
    access.listening(event);
    when(harness.supportsBoardMcp()).thenReturn(true);
    when(harness.start(any())).thenAnswer(call -> {
      final HarnessRequest request = call.getArgument(0);
      connection = request.mcp().orElseThrow();
      scope = authorized().orElseThrow();
      return process;
    });
  }

  @Test
  void handoverTransfersOnlyLocalReadOnlyGrantsForTheSameRegistration() throws Exception {
    final BoardMcpAccess replacement =
        new BoardMcpAccess(boards, leases, new RestartAdmission());
    final String external = "Bearer " + access.issue(board.id());
    try (final McpConnection writer = access.connectWrite(board, Optional.empty(),
        UUID.randomUUID(), TIMEOUT).orElseThrow()) {
      admission.prepare();
      assertThat(writer.endpoint().getPort()).isEqualTo(8081);
      final String bearer = "Bearer " + writer.token();
      assertThat(access.authorize(board.id(), bearer).orElseThrow().origin())
          .isEqualTo(Origin.MANAGED);
      final Scope issued = access.authorize(board.id(), external).orElseThrow();
      assertThat(issued.origin()).isEqualTo(Origin.INDEPENDENT);
      admission.request();
      admission.seal();
      assertThatThrownBy(() -> access.issue(board.id())).isInstanceOf(NoSuchElementException.class);
      replacement.importCredentials(access.exportCredentials());
      assertThat(replacement.authorize(board.id(), bearer)).isEmpty();
      assertThat(replacement.authorize("other", external)).isEmpty();
      final Scope transferred = replacement.authorize(board.id(), external).orElseThrow();
      assertThat(transferred).isEqualTo(issued);
      assertThat(transferred.run()).isEmpty();
      final BoardBaseDbo changed = board.toBuilder().gitPath("new").build();
      when(boards.find(board.id())).thenReturn(Optional.of(changed));
      assertThat(replacement.authorize(board.id(), external)).isEmpty();
    }
  }

  @Test
  void onlyEligibleWriteAttemptsReceiveACapabilityAndCapturedTimeout() throws Exception {
    for (final PromptType type : PromptType.values()) {
      for (final Access mode : new Access[]{Access.READ_ONLY, Access.WORKSPACE_WRITE}) {
        if (type == PromptType.TICKET_CLASSIFICATION) {
          assertThatThrownBy(() -> start(type, mode)).isInstanceOf(AgentException.class);
          continue;
        }
        if (type.yolo()) {
          when(settings.yolo(board)).thenReturn(new YoloSettingsDbo("git", false, true));
          assertThatThrownBy(() -> start(type, mode)).isInstanceOf(AgentException.class);
          continue;
        }
        start(type, mode);
        final boolean eligible = type.usesResourceLeases() && mode == Access.WORKSPACE_WRITE;
        assertThat(scope.revision()).isEqualTo(exchange.contextRevision());
        assertThat(scope.run().isPresent()).isEqualTo(eligible);
        assertThat(scope.timings().isPresent())
            .isEqualTo(eligible && type != PromptType.MICRO_IMPLEMENTATION);
        assertThat(scope.implementation()).isEqualTo(eligible && (type == PromptType.IMPLEMENTATION
            || type == PromptType.IMPLEMENTATION_RESUME || type == PromptType.MICRO_IMPLEMENTATION)
            ? Optional.of(exchange.id()) : Optional.empty());
        assertThat(connection.leaseTimeout()).isEqualTo(eligible
            ? Optional.of(TIMEOUT) : Optional.empty());
        completion.complete(null);
        assertThat(authorized()).isEmpty();
      }
    }
  }

  @Test
  void settingsMatchLiveGrantsForInitialAndResumedWork() throws IOException {
    when(harness.id()).thenReturn("fixture");
    when(harness.name()).thenReturn("Fixture");
    when(harness.enabled()).thenReturn(true);
    final Optional<EngineChoice> engine = Optional.of(exchange.requestedEngine());
    when(settings.loadTicketDefaults(board)).thenReturn(BoardSettingsDbo.builder()
        .suggestedImplementationEngine(engine).suggestedDesignEngine(engine).build());
    final AgentPermissions permissions = new AgentPermissions(settings,
        new HarnessRegistry(List.of(harness)));
    for (final PromptType type : List.of(PromptType.DESIGN, PromptType.IMPLEMENTATION,
        PromptType.IMPLEMENTATION_RESUME, PromptType.MICRO_IMPLEMENTATION, PromptType.MERGE,
        PromptType.MERGE_RESUME, PromptType.REVERT, PromptType.REVERT_RESUME)) {
      final PermissionGuide guide = permissions.describe(type, board);
      start(type, type.access());
      assertThat(guide.leases()).as(type.name()).isEqualTo(scope.run().isPresent());
      assertThat(guide.summary().contains("Testing publication")).as(type.name())
          .isEqualTo(scope.implementation().isPresent());
      completion.complete(null);
      assertThat(authorized()).isEmpty();
    }
    when(harness.supportsBoardMcp()).thenReturn(false);
    final PermissionGuide offline = permissions.describe(PromptType.IMPLEMENTATION_RESUME, board);
    assertThat(offline.leases()).isFalse();
    assertThat(offline.summary()).doesNotContain("Testing publication");
  }

  @Test
  void classificationNeverGetsBoardAccessEvenWithAnMcpCapableHarness() {
    final HarnessRequest request = new HarnessRequest(exchange.requestedEngine(),
        exchange.message(), Path.of("empty"), Path.of("run")).toBuilder()
        .operation(HarnessRequest.Operation.TEXT_ONLY).build();
    final TicketPromptRequestDbo classification = exchange.toBuilder()
        .type(PromptType.TICKET_CLASSIFICATION).contextRevision(Optional.empty()).build();
    assertThatThrownBy(() -> runs.start(harness, request, board, classification, TIMEOUT))
        .isInstanceOf(AgentException.class);
    when(harness.supportsTextOnly()).thenReturn(true);
    when(process.completion()).thenReturn(CompletableFuture.completedFuture(null));
    doAnswer(call -> {
      assertThat(call.getArgument(0, HarnessRequest.class).mcp()).isEmpty();
      return process;
    }).when(harness).start(any());
    assertThat(runs.start(harness, request, board, classification, TIMEOUT)).isSameAs(process);
  }

  @Test
  void designLeavesTheReadOnlySlotAvailableForAnOnDemandRewrite() throws Exception {
    start(PromptType.DESIGN, Access.READ_ONLY);
    final CompletableFuture<HarnessResult> design = completion;
    try (final ExecutorService pool = Executors.newVirtualThreadPerTaskExecutor()) {
      try {
        final Future<HarnessRun> rewrite = pool.submit(() ->
            start(PromptType.TICKET_REWRITE, Access.READ_ONLY));
        assertThat(rewrite.get(2, TimeUnit.SECONDS)).isSameAs(process);
        assertThat(design).isNotDone();
        completion.complete(null);
      } finally {
        design.complete(null);
      }
    }
  }

  @Test
  void cancellationRetainsTheGrantAndCredentialUntilProcessShutdown() throws Exception {
    final HarnessRun active = start(PromptType.MERGE_RESUME, Access.WORKSPACE_WRITE);
    final Run owner = scope.run().orElseThrow();
    final UUID id = owner.acquire().orElseThrow();
    active.cancel();
    assertThat(authorized()).contains(scope);
    try (final ExecutorService pool = Executors.newVirtualThreadPerTaskExecutor();
         final Run other = leases.open("other", UUID.randomUUID(), TIMEOUT, scope.expires())) {
      final Future<Optional<UUID>> queued = pool.submit(other::acquire);
      await().until(() -> !leases.positions("other").isEmpty());
      assertThat(queued.isDone()).isFalse();
      completion.completeExceptionally(new AgentException("cancelled"));
      assertThat(queued.get(2, TimeUnit.SECONDS)).isPresent();
      assertThat(authorized()).isEmpty();
      assertThat(owner.acquire()).isEmpty();
      assertThat(owner.release(id)).isFalse();
    }
  }

  @Test
  void normalExitWhileQueuedWakesAllCallersAndRemovesTheEntry() throws Exception {
    start(PromptType.REVERT, Access.WORKSPACE_WRITE);
    final Run waiting = scope.run().orElseThrow();
    try (final ExecutorService pool = Executors.newVirtualThreadPerTaskExecutor();
         final Run holder = leases.open("other", UUID.randomUUID(), TIMEOUT, scope.expires())) {
      holder.acquire().orElseThrow();
      final Future<Optional<UUID>> queued = pool.submit(waiting::acquire);
      await().until(() -> leases.positions(board.id()).containsKey(exchange.id()));
      final Future<Optional<UUID>> retry = pool.submit(waiting::acquire);
      completion.complete(null);
      assertThat(queued.get(2, TimeUnit.SECONDS)).isEmpty();
      assertThat(retry.get(2, TimeUnit.SECONDS)).isEmpty();
      assertThat(leases.positions(board.id())).isEmpty();
      assertThat(authorized()).isEmpty();
    }
  }

  @Test
  void launchFailureAfterAcquisitionClosesTheCapability() throws Exception {
    doAnswer(call -> {
      final HarnessRequest request = call.getArgument(0);
      connection = request.mcp().orElseThrow();
      scope = authorized().orElseThrow();
      scope.run().orElseThrow().acquire().orElseThrow();
      throw new AgentException("failed");
    }).when(harness).start(any());
    assertThatThrownBy(() -> start(PromptType.IMPLEMENTATION, Access.WORKSPACE_WRITE))
        .isInstanceOf(AgentException.class);
    assertThat(scope.run().orElseThrow().available()).isFalse();
    assertThat(authorized()).isEmpty();
    try (final Run other = leases.open("other", UUID.randomUUID(), TIMEOUT, scope.expires())) {
      assertThat(other.acquire()).isPresent();
    }
  }

  private HarnessRun start(PromptType type, Access mode) {
    completion = new CompletableFuture<>();
    when(process.completion()).thenReturn(completion);
    final HarnessRequest request = new HarnessRequest(exchange.requestedEngine(),
        exchange.message(), Path.of("workspace"), Path.of("run"), mode);
    return runs.start(harness, request, board, exchange.toBuilder().type(type).build(), TIMEOUT);
  }

  private Optional<Scope> authorized() throws IOException {
    return access.authorize(board.id(), "Bearer " + connection.token());
  }
}
