package org.tubalabs.canai.app.ticket.advice;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.OptionalInt;
import java.util.OptionalLong;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionStage;
import org.junit.jupiter.api.BeforeEach;
import org.tubalabs.canai.app.ai.HarnessRunManager;
import org.tubalabs.canai.app.board.data.BoardMcpAccess;
import org.tubalabs.canai.app.board.data.BoardTicketManager;
import org.tubalabs.canai.app.board.registration.BoardBaseDbo;
import org.tubalabs.canai.app.board.registration.BoardBaseService;
import org.tubalabs.canai.app.prompts.AppPromptService;
import org.tubalabs.canai.app.prompts.BoardPromptManager;
import org.tubalabs.canai.app.restart.RestartAdmission;
import org.tubalabs.canai.app.runtime.CanaiRuntimeDirectory;
import org.tubalabs.canai.app.settings.BoardConfiguration;
import org.tubalabs.canai.app.settings.BoardSettingsFixture;
import org.tubalabs.canai.app.settings.BoardSettingsManager;
import org.tubalabs.canai.app.ticket.conversation.TicketConversationLookup;
import org.tubalabs.canai.app.ticket.conversation.TicketSessionStore;
import org.tubalabs.canai.app.ticket.execution.DependencyGate;
import org.tubalabs.canai.board.BoardBranches;
import org.tubalabs.canai.board.investigation.Conversation;
import org.tubalabs.canai.board.ticket.TicketDbo;
import org.tubalabs.canai.board.ticket.advice.AdviceTopic;
import org.tubalabs.canai.board.ticket.boardstate.TicketStatus;
import org.tubalabs.canai.board.ticket.input.TicketInputDbo;
import org.tubalabs.canai.board.ticket.persistence.TicketRepositoryFixture;
import org.tubalabs.canai.board.ticket.prompts.TicketPromptRequestDbo;
import org.tubalabs.canai.board.ticket.prompts.TicketPromptResponseDbo;
import org.tubalabs.canai.integration.ai.AIModel;
import org.tubalabs.canai.integration.ai.EngineChoice;
import org.tubalabs.canai.integration.ai.Harness;
import org.tubalabs.canai.integration.ai.HarnessProgress;
import org.tubalabs.canai.integration.ai.HarnessRegistry;
import org.tubalabs.canai.integration.ai.HarnessRequest;
import org.tubalabs.canai.integration.ai.HarnessResult;
import org.tubalabs.canai.integration.ai.HarnessRun;
import org.tubalabs.canai.integration.ai.TokenUsage;
import org.tubalabs.canai.integration.ai.prompts.PromptCatalog;
import org.tubalabs.canai.integration.ai.prompts.PromptDefinition;
import org.tubalabs.canai.integration.ai.prompts.PromptType;
import org.tubalabs.canai.integration.ai.prompts.RenderedPrompt;
import org.tubalabs.canai.integration.ai.prompts.contract.PromptContracts;
import org.tubalabs.canai.integration.ai.prompts.contract.ReplyKind;
import org.tubalabs.canai.tools.RepositoryYaml;

abstract class AdviceFixture extends TicketRepositoryFixture {
  static final EngineChoice CODEX = new EngineChoice("codex", new AIModel("work"), null);
  static final TokenUsage USAGE = new TokenUsage(123, OptionalLong.of(10), 9);
  static final String BASE = "c".repeat(40);
  static final String ANSWER = "{\"answer\":\"Independent recommendation\"}";
  final BoardBaseDbo board = new BoardBaseDbo("game", "Game", "local", null);
  final UUID original = UUID.randomUUID();
  final List<HarnessRequest> sent = new ArrayList<>();
  final List<HarnessProgress> updates = new ArrayList<>();
  final Harness codex = mock(Harness.class);
  final Harness design = mock(Harness.class);
  final BoardMcpAccess access = mock(BoardMcpAccess.class);
  final BoardTicketManager tickets = mock(BoardTicketManager.class);
  final BoardSettingsManager settings = mock(BoardSettingsManager.class);
  final RestartAdmission admission = new RestartAdmission();
  Path source;
  AdviceRunner runner;
  TicketAdviceService advice;
  BoardPromptManager prompts;
  TicketSessionStore sessions;
  TicketConversationLookup origins;
  PromptContracts contracts;

  @BeforeEach
  void configure() throws IOException {
    source = Files.createDirectory(checkout.resolve("game"));
    Files.writeString(source.resolve("game.js"), "movePlayer();");
    final BoardBaseService boards = mock(BoardBaseService.class);
    when(boards.checkoutDirectory(board)).thenReturn(source);
    when(boards.sourceCheckoutDirectory(board)).thenReturn(source);
    when(tickets.forBoard(any())).thenAnswer(call -> store);
    when(settings.loadScheduling()).thenReturn(DEFAULTS.toBuilder()
        .readOnlyParallelism(Optional.of(2)).build());
    when(settings.loadTicketDefaults(board)).thenReturn(DEFAULTS);
    when(settings.loadBranches(board)).thenReturn(new BoardBranches(Optional.of("test")));
    install(codex, CODEX);
    install(design, ENGINE);
    final HarnessRegistry registry = new HarnessRegistry(List.of(codex, design));
    final CanaiRuntimeDirectory runtime = new CanaiRuntimeDirectory(
        checkout.resolve("local").toString(), "");
    sessions = new TicketSessionStore(runtime, RepositoryYaml.builder().build());
    final PromptCatalog catalog = new PromptCatalog(List.of(
        new PromptDefinition(PromptType.MERGE, ReplyKind.MERGE),
        new PromptDefinition(PromptType.ADVICE, ReplyKind.INVESTIGATION)));
    contracts = new PromptContracts();
    when(boards.boardCheckoutDirectory(board))
        .thenReturn(Files.createDirectory(checkout.resolve("board")));
    final BoardConfiguration configuration = BoardSettingsFixture.configurations(boards)
        .forBoard(board);
    when(settings.configuration(board)).thenReturn(configuration);
    prompts = new BoardPromptManager(
        new AppPromptService(runtime, catalog), tickets, null, settings, catalog, contracts,
        registry);
    runner = new AdviceRunner(boards, settings, prompts, registry,
        new HarnessRunManager(settings, Optional.of(access)), runtime, sessions,
        new AdviceThreads(runtime, RepositoryYaml.builder().build()));
    origins = new TicketConversationLookup(tickets, sessions, prompts);
    advice = new TicketAdviceService(tickets, settings, origins, admission, runner,
        mock(DependencyGate.class));
  }

  private void install(Harness harness, EngineChoice choice) {
    when(harness.id()).thenReturn(choice.harness());
    when(harness.enabled()).thenReturn(true);
    when(harness.runTimeout()).thenReturn(Duration.ofSeconds(5));
    when(harness.start(any())).thenAnswer(call -> {
      final HarnessRequest request = call.getArgument(0);
      sent.add(request);
      request.progress().accept(new HarnessProgress(OptionalInt.of(25), "Reading"));
      final UUID thread = request.thread().filter(saved -> !saved.fork())
          .map(saved -> saved.id()).orElseGet(UUID::randomUUID);
      return result(ANSWER, thread);
    });
  }

  static HarnessRun result(String reply, UUID thread) {
    return new Run(CompletableFuture.completedFuture(new HarnessResult(reply, Optional.empty(),
        Optional.of(USAGE), Optional.of(thread))));
  }

  record Run(CompletableFuture<HarnessResult> result) implements HarnessRun {
    @Override
    public CompletionStage<HarnessResult> completion() {
      return result;
    }

    @Override
    public void cancel() {
      result.cancel(false);
    }
  }

  TicketDbo running() {
    return store.tickets().saveTicket(create().toBuilder().status(TicketStatus.RUNNING)
        .ticketSubState(Optional.of(TicketStatus.RUNNING.substate().MERGING)).build());
  }

  TicketPromptRequestDbo exchange(TicketDbo ticket, String session) {
    return exchange(ticket, session, "Private worker output");
  }

  TicketPromptRequestDbo exchange(TicketDbo ticket, String session, String reply) {
    final TicketPromptRequestDbo request = store.startWork(ticket.id(), ticket.version(), CODEX,
        new RenderedPrompt(PromptType.MERGE, "Private worker prompt",
            contracts.forRequest(ReplyKind.MERGE, List.of(), List.of())));
    if (!session.equals("invalid")) {
      sessions.record(board.id(), request, new HarnessResult(reply, Optional.empty(),
          Optional.of(USAGE), Optional.of(UUID.fromString(session))));
    }
    store.promptResponses().record(new TicketPromptResponseDbo(ticket.id(), request.id(), true,
        reply, request.timestamp(), Optional.empty(), Optional.of(USAGE),
        Optional.of(session)));
    return request;
  }

  List<AdviceTopic> questions(Optional<String> session) {
    final TicketDbo ticket = running();
    final Optional<UUID> origin = session.map(value -> exchange(ticket, value, """
        {"outcome":"needs_input","questions":["Which map?","Which player?"],
         "progress":"Private worker output"}
        """).id());
    final TicketInputDbo round = store.input().request(ticket.id(),
        store.metadata(ticket.id()).version(), List.of("Which map?", "Which player?"), origin,
        origin.map(id -> BASE), Optional.empty());
    return store.inputQuestions().list(ticket.id(), round.id()).stream()
        .map(item -> new AdviceTopic(ticket.id(), round.id(), Optional.of(item.id()))).toList();
  }

  Conversation ask(AdviceTopic topic) throws IOException {
    return advice.ask(board, topic, Optional.empty(), "What do you recommend?", updates::add);
  }
}
