package org.tubalabs.canai.http.ticket;

import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;
import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.not;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.List;
import java.util.Optional;
import java.util.OptionalInt;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.TimeUnit;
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
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.tubalabs.canai.app.board.data.BoardTicketManager;
import org.tubalabs.canai.app.board.registration.BoardBaseDbo;
import org.tubalabs.canai.app.board.registration.BoardBaseService;
import org.tubalabs.canai.app.investigation.InvestigationManager;
import org.tubalabs.canai.app.settings.BoardSettingsManager;
import org.tubalabs.canai.app.startup.StartupChecks;
import org.tubalabs.canai.app.ticket.advice.TicketAdviceService;
import org.tubalabs.canai.app.ticket.conversation.TicketSessionStore;
import org.tubalabs.canai.board.BoardSettingsDbo;
import org.tubalabs.canai.board.investigation.Conversation;
import org.tubalabs.canai.board.investigation.ExchangeDbo.Status;
import org.tubalabs.canai.board.ticket.TicketDbo;
import org.tubalabs.canai.board.ticket.TicketDraft;
import org.tubalabs.canai.board.ticket.TicketId;
import org.tubalabs.canai.board.ticket.TicketMetadata;
import org.tubalabs.canai.board.ticket.TicketPriority;
import org.tubalabs.canai.board.ticket.advice.AdviceSubject;
import org.tubalabs.canai.board.ticket.advice.BlockerMessageDbo;
import org.tubalabs.canai.board.ticket.boardstate.TicketStatus;
import org.tubalabs.canai.board.ticket.input.TicketInputDbo;
import org.tubalabs.canai.board.ticket.input.TicketInputQuestionDbo;
import org.tubalabs.canai.board.ticket.persistence.TicketGitRepoStorage;
import org.tubalabs.canai.board.ticket.prompts.TicketPromptRequestDbo;
import org.tubalabs.canai.board.ticket.prompts.TicketPromptResponseDbo;
import org.tubalabs.canai.http.FormToken;
import org.tubalabs.canai.integration.ai.AgentException;
import org.tubalabs.canai.integration.ai.EngineChoice;
import org.tubalabs.canai.integration.ai.Harness;
import org.tubalabs.canai.integration.ai.HarnessProgress;
import org.tubalabs.canai.integration.ai.HarnessRegistry;
import org.tubalabs.canai.integration.ai.HarnessRequest;
import org.tubalabs.canai.integration.ai.HarnessResult;
import org.tubalabs.canai.integration.ai.HarnessRun;
import org.tubalabs.canai.integration.ai.HarnessThread;
import org.tubalabs.canai.integration.ai.prompts.PromptType;
import org.tubalabs.canai.integration.git.GitCheckout;
import org.tubalabs.canai.tools.CanaiDirectory;

@Tag("automated-integration")
@SpringBootTest
@AutoConfigureMockMvc
@DirtiesContext
class TicketAdviceControllerTest {
  private static final EngineChoice ENGINE = new EngineChoice("fixture", null, null);
  @TempDir
  static Path runtime;
  @MockitoBean
  GitCheckout git;
  @MockitoBean
  StartupChecks startup;
  @MockitoBean
  HarnessRegistry harnesses;
  @Autowired
  MockMvc mvc;
  @Autowired
  TicketAdviceService advice;
  private final MockHttpSession session = new MockHttpSession();
  private final Harness harness = mock(Harness.class);
  private final LinkedBlockingQueue<Pending> requests = new LinkedBlockingQueue<>();
  private BoardBaseDbo board;
  private TicketGitRepoStorage store;
  private TicketDbo ticket;
  private TicketId id;
  private String base;

  @DynamicPropertySource
  static void runtime(DynamicPropertyRegistry properties) {
    properties.add("CANAI_RUNTIME_DIR", runtime::toString);
    properties.add("CODEX_HOME", () -> runtime.resolve("codex-home").toString());
  }

  @BeforeEach
  void setup(@Autowired BoardBaseService boards, @Autowired BoardTicketManager tickets,
      @Autowired BoardSettingsManager settings) throws IOException {
    when(startup.ready()).thenReturn(true);
    when(harnesses.find("fixture")).thenReturn(Optional.of(harness));
    when(harnesses.onlyId()).thenReturn(Optional.of("fixture"));
    when(harnesses.all()).thenReturn(List.of(harness));
    when(harness.id()).thenReturn("fixture");
    when(harness.enabled()).thenReturn(true);
    when(harness.runTimeout()).thenReturn(Duration.ofSeconds(20));
    when(harness.start(any())).thenAnswer(call -> {
      final Pending pending = new Pending(call.getArgument(0), new CompletableFuture<>(),
          Thread.currentThread());
      requests.add(pending);
      return pending;
    });
    final String name = "test-" + UUID.randomUUID();
    final Path root = Files.createDirectories(runtime.resolve("boards").resolve(name));
    Files.createDirectory(root.resolve("checkout"));
    Files.createDirectory(root.resolve("board"));
    Files.writeString(root.resolve("settings.yml"), """
        id: %s
        name: Game
        gitPath: https://github.com/example/game.git
        """.formatted(name));
    board = boards.find(name).orElseThrow();
    settings.saveBoardSettings(board, BoardSettingsDbo.builder().testingBranch(Optional.of("test"))
        .suggestedDesignEngine(Optional.of(ENGINE)).build());
    store = tickets.forBoard(board);
    ticket = store.tickets().saveTicket(store.tickets().createTicket(new TicketDraft("Export",
        "Export game scores", TicketPriority.MEDIUM, false, ENGINE, ENGINE)).toBuilder()
        .status(TicketStatus.RUNNING)
        .ticketSubState(Optional.of(TicketStatus.RUNNING.substate().IMPLEMENTING)).build());
    id = ticket.id();
    base = "/r/" + name + "/tickets/" + id + "/advice/";
  }

  @Test
  void keepsReadOnlyMessagesSeparateAndRestoresMarkdownAndProgress(
      @Autowired InvestigationManager investigations) throws Exception {
    final TicketInputDbo round = store.input().request(id, ticket.version(),
        List.of("Which format?", "Who receives the export?"));
    final List<TicketInputQuestionDbo> questions = store.inputQuestions().list(id, round.id());
    final AdviceSubject subject = new AdviceSubject(id, round.id(),
        Optional.of(questions.getFirst().id()));
    final String url = base + round.id() + "?question=" + questions.getFirst().id();
    final String other = base + round.id() + "?question=" + questions.getLast().id();
    mvc.perform(post(url).param("revision", "empty").param("message", "Why?"))
        .andExpect(status().isForbidden());
    mvc.perform(get(base + round.id())).andExpect(status().isGone());
    ask(url, "empty", "Recommend an answer").andExpect(status().isOk())
        .andExpect(jsonPath("$.running").value(true));
    final Pending first = requests.poll(5, TimeUnit.SECONDS);
    assertThat(first.input().access()).isEqualTo(HarnessRequest.Access.READ_ONLY);
    assertThat(first.input().thread()).isEmpty();
    assertThat(first.input().prompt()).contains("Which format?", "Export game scores",
        "Recommend an answer", "Skip question", "Checking callers")
        .doesNotContain("Who receives the export?", "acquire_resource_lease(");
    await().pollDelay(Duration.ZERO).untilAsserted(() ->
        mvc.perform(get(url)).andExpect(jsonPath("$.percent").value(20)));
    first.input().progress().accept(new HarnessProgress(OptionalInt.of(35), "Checking formats"));
    mvc.perform(get(url)).andExpect(jsonPath("$.percent").value(35))
        .andExpect(jsonPath("$.status").value("Checking formats"));
    ask(url, "empty", "Duplicate").andExpect(status().isConflict());
    mvc.perform(get(other)).andExpect(jsonPath("$.history").isEmpty());
    final UUID thread = UUID.randomUUID();
    first.reply("{\"answer\":\"**CSV** <script>alert(1)</script>\"}", thread);
    final Conversation.Turn saved = finished(subject);
    final Path attempt = store.checkout().resolve(CanaiDirectory.NAME).resolve("advice")
        .resolve(subject.topic().conversation(board.id()).toString()).resolve("messages")
        .resolve(saved.message().id().toString()).resolve("attempts")
        .resolve(saved.attempt().id().toString());
    assertThat(Files.readString(attempt.resolve("prompt.md"))).isEqualTo(first.input().prompt());
    mvc.perform(get(url)).andExpect(jsonPath("$.running").value(false))
        .andExpect(jsonPath("$.history[0].html", containsString("<strong>CSV</strong>")))
        .andExpect(jsonPath("$.history[0].html", containsString("&lt;script&gt;")))
        .andExpect(jsonPath("$.history[0].prompt").doesNotExist());
    ask(url, "empty", "Stale").andExpect(status().isConflict());
    ask(url, saved.message().id() + "-finished", "Why?").andExpect(status().isOk());
    final Pending followUp = requests.poll(5, TimeUnit.SECONDS);
    assertThat(followUp.input().thread()).contains(new HarnessThread(thread, false));
    assertThat(followUp.input().prompt()).contains("Why?").doesNotContain("Recommend an answer");
    followUp.reply("{\"answer\":\"Easy to import.\"}", thread);
    assertThat(finished(subject).answer()).isEqualTo("Easy to import.");
    mvc.perform(get(url)).andExpect(jsonPath("$.history.length()").value(2));
    assertThat(store.inputQuestions().list(id, round.id())).isEqualTo(questions);
    assertThat(store.metadata(id)).isEqualTo(ticket.metadata());
    assertThat(store.prompts().history(id)).isEmpty();
    assertThat(investigations.list(board)).isEmpty();
  }

  @Test
  void forksTheOwnedWorkerThenResumesOnlyTheAdviceThread(@Autowired TicketSessionStore sessions)
      throws Exception {
    final EngineChoice codex = new EngineChoice("codex", null, null);
    when(harnesses.find("codex")).thenReturn(Optional.of(harness));
    final UUID original = UUID.randomUUID();
    final String reply = """
        {"outcome":"needs_input","questions":["Which format?"],"progress":"Waiting"}
        """;
    final TicketPromptRequestDbo worker = store.prompts().create(id, PromptType.IMPLEMENTATION,
        codex, "private worker prompt", Optional.empty());
    sessions.record(board.id(), worker, new HarnessResult(reply, Optional.empty(),
        Optional.empty(), Optional.of(original)));
    store.promptResponses().record(new TicketPromptResponseDbo(id, worker.id(), true, reply,
        worker.timestamp(), Optional.empty(), Optional.empty(), Optional.of(original.toString())));
    final String source = "c".repeat(40);
    final TicketInputDbo round = store.input().request(id, ticket.version(),
        List.of("Which format?"), Optional.of(worker.id()), Optional.of(source), Optional.empty());
    final UUID question = store.inputQuestions().list(id, round.id()).getFirst().id();
    final AdviceSubject subject = new AdviceSubject(id, round.id(), Optional.of(question));
    final String url = base + round.id() + "?question=" + question;
    ask(url, "empty", "Recommend one").andExpect(status().isOk());
    final Pending first = requests.poll(5, TimeUnit.SECONDS);
    assertThat(first.input().choice()).isEqualTo(codex);
    assertThat(first.input().thread()).contains(new HarnessThread(original, true));
    assertThat(first.input().access()).isEqualTo(HarnessRequest.Access.READ_ONLY);
    assertThat(first.input().prompt()).contains("Which format?", source, "Recommend one")
        .doesNotContain("private worker prompt");
    final UUID independent = UUID.randomUUID();
    first.reply("{\"answer\":\"CSV\"}", independent);
    final Conversation.Turn saved = finished(subject);
    ask(url, saved.message().id() + "-finished", "Why?").andExpect(status().isOk());
    final Pending followUp = requests.poll(5, TimeUnit.SECONDS);
    assertThat(followUp.input().thread()).contains(new HarnessThread(independent, false));
    assertThat(followUp.input().prompt()).contains("Why?")
        .doesNotContain("Which format?", "Recommend one", "CSV");
    followUp.reply("{\"answer\":\"Easy to share.\"}", independent);
    assertThat(finished(subject).answer()).isEqualTo("Easy to share.");
    assertThat(store.prompts().history(id)).hasSize(1);
    assertThat(store.inputQuestions().find(id, round.id(), question).orElseThrow().answer())
        .isEmpty();
    assertThat(store.metadata(id)).isEqualTo(ticket.metadata());
  }

  @Test
  void humanCanResumeWhileAdviceIsRunningWithoutLeakingItToTheNextRound() throws Exception {
    final TicketInputDbo round = store.input().request(id, ticket.version(), List.of("Format?"));
    final UUID question = store.inputQuestions().list(id, round.id()).getFirst().id();
    final AdviceSubject subject = new AdviceSubject(id, round.id(), Optional.of(question));
    final String url = base + round.id() + "?question=" + question;
    ask(url, "empty", "Explain this question").andExpect(status().isOk());
    final Pending request = requests.poll(5, TimeUnit.SECONDS);
    final TicketInputDbo answered = store.input().answer(id, round.ticketVersion(), round.id(),
        "JSON");
    final TicketInputDbo resumed = store.input().resume(id, answered.ticketVersion(), round.id());
    final TicketInputDbo next = store.input().request(id, resumed.ticketVersion(),
        List.of("Format?"));
    final UUID other = store.inputQuestions().list(id, next.id()).getFirst().id();
    final TicketMetadata before = store.metadata(id);
    request.reply("{\"answer\":\"Try CSV\"}", UUID.randomUUID());
    assertThat(finished(subject).answer()).isEqualTo("Try CSV");
    mvc.perform(get(url)).andExpect(status().isGone());
    ask(url, "empty", "Again").andExpect(status().isGone());
    mvc.perform(get(base + next.id() + "?question=" + question)).andExpect(status().isGone());
    mvc.perform(get(base + next.id() + "?question=" + other))
        .andExpect(jsonPath("$.history").isEmpty());
    assertThat(store.metadata(id)).isEqualTo(before);
    assertThat(store.inputQuestions().find(id, round.id(), question).orElseThrow().answer())
        .contains("JSON");
    assertThat(store.inputQuestions().find(id, next.id(), other).orElseThrow().answer()).isEmpty();
    assertThat(requests).isEmpty();
  }

  @Test
  void oldFailureFinishesAgainstItsOriginalExchangeAfterAnotherFailure() throws Exception {
    final UUID first = failure("Unable to compile\nAuthorization: Bearer fixture-password");
    final AdviceSubject subject = new AdviceSubject(id, first, Optional.empty());
    ask(base + first, "empty", "What would Retry do?").andExpect(status().isOk());
    final Pending pending = requests.poll(5, TimeUnit.SECONDS);
    assertThat(pending.input().prompt()).contains("Unable to compile", "Retry", "Cancel ticket")
        .doesNotContain("fixture-password", "private worker prompt");
    assertThat(store.metadata(id)).isEqualTo(ticket.metadata());
    assertThat(store.currentRetry(id)).isEmpty();
    final UUID next = failure("Second error");
    pending.reply("{\"answer\":\"First failure only\"}", UUID.randomUUID());
    assertThat(finished(subject).answer()).isEqualTo("First failure only");
    mvc.perform(get(base + first)).andExpect(status().isGone());
    ask(base + first, "empty", "Again").andExpect(status().isGone());
    mvc.perform(get(base + next)).andExpect(jsonPath("$.history").isEmpty());
    assertThat(store.prompts().history(id)).hasSize(2);
    store.retryExecution(id, ticket.version(), next);
    assertThat(store.metadata(id).ready()).isTrue();
  }

  @Test
  void interruptedAndFailedMessagesNeedAnExplicitNewRequest() throws Exception {
    final UUID failure = failure("Build failed");
    final AdviceSubject subject = new AdviceSubject(id, failure, Optional.empty());
    final BlockerMessageDbo interrupted = store.blockerMessages().begin(subject, 1,
        "What happened?", ENGINE, "Previous prompt");
    final String url = base + failure;
    mvc.perform(get(url)).andExpect(jsonPath("$.running").value(false))
        .andExpect(jsonPath("$.history[0].error", containsString("interrupted")));
    assertThat(requests).isEmpty();
    ask(url, interrupted.id() + "-finished", "What now?").andExpect(status().isOk());
    final Pending pending = requests.poll(5, TimeUnit.SECONDS);
    assertThat(pending.input().thread()).isEmpty();
    pending.fail(new AgentException("Private failure details"));
    assertThat(finished(subject).attempt().error()).isPresent();
    mvc.perform(get(url)).andExpect(jsonPath("$.running").value(false))
        .andExpect(jsonPath("$.history[1].error", containsString("Advice failed")))
        .andExpect(content().string(not(containsString("Private"))));
    assertThat(requests).isEmpty();
    assertThat(store.metadata(id)).isEqualTo(ticket.metadata());
    store.retryExecution(id, ticket.version(), failure);
  }

  @Test
  void unavailableAndInvalidRepliesLeaveRecoveryAvailable() throws Exception {
    final UUID key = failure("Build failed");
    final AdviceSubject subject = new AdviceSubject(id, key, Optional.empty());
    when(harness.enabled()).thenReturn(false);
    ask(base + key, "empty", "Help").andExpect(status().isServiceUnavailable())
        .andExpect(content().string(containsString("Design engine")));
    assertThat(store.blockerMessages().history(subject)).isEmpty();
    assertThat(advice.history(board, subject.topic())).isEmpty();
    when(harness.enabled()).thenReturn(true);
    ask(base + key, "empty", "Help").andExpect(status().isOk());
    requests.poll(5, TimeUnit.SECONDS).reply("invalid", UUID.randomUUID());
    assertThat(finished(subject).attempt().error()).isPresent();
    mvc.perform(get(base + key)).andExpect(jsonPath("$.history[0].error",
        containsString("invalid reply")));
    assertThat(store.metadata(id)).isEqualTo(ticket.metadata());
    store.retryExecution(id, ticket.version(), key);
  }

  private ResultActions ask(String path, String revision, String message) throws Exception {
    return mvc.perform(post(path).session(session)
        .param("ticketToken", FormToken.forSession(session))
        .param("message", message).param("revision", revision));
  }

  private UUID failure(String error) {
    final TicketPromptRequestDbo request = store.prompts().create(id, PromptType.IMPLEMENTATION,
        ENGINE, "private worker prompt", Optional.empty());
    store.promptResponses().record(new TicketPromptResponseDbo(id, request.id(), false, error,
        request.timestamp(), Optional.empty(), Optional.empty(), Optional.empty()));
    return request.id();
  }

  private Conversation.Turn finished(AdviceSubject subject) throws IOException {
    final Conversation.Turn turn = advice.history(board, subject.topic()).orElseThrow()
        .latest().orElseThrow();
    assertThat(turn.attempt().status()).isNotEqualTo(Status.RUNNING);
    return turn;
  }

  private record Pending(HarnessRequest input, CompletableFuture<HarnessResult> completion,
                         Thread worker)
      implements HarnessRun {
    @Override
    public OptionalInt progress() {
      return OptionalInt.of(20);
    }

    void reply(String body, UUID thread) throws InterruptedException {
      assertThat(completion.complete(new HarnessResult(body, Optional.empty(), Optional.empty(),
          Optional.of(thread)))).isTrue();
      awaitExit();
    }

    void fail(AgentException failure) throws InterruptedException {
      assertThat(completion.completeExceptionally(failure)).isTrue();
      awaitExit();
    }

    private void awaitExit() throws InterruptedException {
      // BlockerChat runs one virtual thread per turn. It persists the reply after harness exit.
      assertThat(worker.join(Duration.ofSeconds(10))).isTrue();
    }

    @Override
    public void cancel() {
      completion.cancel(false);
    }
  }
}
