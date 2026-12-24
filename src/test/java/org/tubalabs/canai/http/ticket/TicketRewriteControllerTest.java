package org.tubalabs.canai.http.ticket;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.not;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.spy;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import jakarta.servlet.ServletOutputStream;
import jakarta.servlet.http.HttpServletResponseWrapper;
import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.List;
import java.util.Optional;
import java.util.OptionalInt;
import java.util.OptionalLong;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.mockito.ArgumentCaptor;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.mock.web.DelegatingServletOutputStream;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.context.WebApplicationContext;
import org.tubalabs.canai.app.board.data.BoardMcpAccess;
import org.tubalabs.canai.app.board.data.BoardTicketManager;
import org.tubalabs.canai.app.board.registration.BoardBaseDbo;
import org.tubalabs.canai.app.board.registration.BoardBaseService;
import org.tubalabs.canai.app.prompts.BoardPromptManager;
import org.tubalabs.canai.app.restart.RestartAdmission;
import org.tubalabs.canai.app.restart.RestartAdmission.Operation;
import org.tubalabs.canai.app.restart.RestartAdmission.Permit;
import org.tubalabs.canai.app.settings.BoardSettingsManager;
import org.tubalabs.canai.app.settings.ModelPricingDbo;
import org.tubalabs.canai.app.settings.ModelPricingService;
import org.tubalabs.canai.app.startup.StartupChecks;
import org.tubalabs.canai.app.ticket.execution.TicketProgress;
import org.tubalabs.canai.board.ticket.TicketDbo;
import org.tubalabs.canai.board.ticket.TicketDraft;
import org.tubalabs.canai.board.ticket.TicketId;
import org.tubalabs.canai.board.ticket.TicketPriority;
import org.tubalabs.canai.board.ticket.boardstate.TicketStatus;
import org.tubalabs.canai.board.ticket.persistence.TicketGitRepoStorage;
import org.tubalabs.canai.board.ticket.prompts.TicketPromptExchange;
import org.tubalabs.canai.integration.ai.AgentException;
import org.tubalabs.canai.integration.ai.ControlledHarness;
import org.tubalabs.canai.integration.ai.EngineChoice;
import org.tubalabs.canai.integration.ai.HarnessProgress;
import org.tubalabs.canai.integration.ai.HarnessRequest;
import org.tubalabs.canai.integration.ai.HarnessResult;
import org.tubalabs.canai.integration.ai.HarnessRun;
import org.tubalabs.canai.integration.ai.McpConnection;
import org.tubalabs.canai.integration.ai.TokenUsage;
import org.tubalabs.canai.integration.ai.codex.CodexHarness;
import org.tubalabs.canai.integration.ai.prompts.PromptType;

@Tag("automated-integration")
@SpringBootTest
@AutoConfigureMockMvc
class TicketRewriteControllerTest {
  @MockitoBean
  org.tubalabs.canai.integration.git.GitCheckout git;

  private static final EngineChoice ENGINE = new EngineChoice("codex", null, null);
  private static final TokenUsage USAGE = new TokenUsage(17, OptionalLong.empty(), 9);
  private static final String REPLY = """
      {"title":"Suggested title","text":"Suggested description","categories":["New category"],
       "designEngine":{"harness":"codex","model":null,"effort":null},
       "implementationEngine":{"harness":"codex","model":null,"effort":null},
       "proposedTestableGoals":["Verify the new behavior."]}
      """;

  @TempDir
  static Path runtime;
  @MockitoBean
  StartupChecks startup;
  @MockitoBean
  BoardMcpAccess connections;
  @MockitoSpyBean
  CodexHarness harness;
  @Autowired
  MockMvc mvc;
  private String url;
  private BoardBaseDbo board;
  private TicketGitRepoStorage store;

  @DynamicPropertySource
  static void temporaryRuntime(DynamicPropertyRegistry properties) {
    properties.add("CANAI_RUNTIME_DIR", runtime::toString);
    properties.add("CODEX_HOME", () -> runtime.resolve("codex-home").toString());
  }

  @BeforeEach
  void openBoard(@Autowired BoardBaseService boards, @Autowired BoardTicketManager tickets)
      throws Exception {
    final String id = UUID.randomUUID().toString();
    final Path dir = Files.createDirectories(runtime.resolve("boards").resolve(id));
    Files.writeString(dir.resolve("settings.yml"),
        "id: " + id + "\nname: Rewrite board\ngitPath: https://example.com/project.git\n");
    Files.createDirectory(dir.resolve("checkout"));
    Files.createDirectory(dir.resolve("board"));
    board = boards.find(id).orElseThrow();
    store = tickets.forBoard(board);
    url = "/r/" + id + "/tickets";
    when(startup.ready()).thenReturn(true);
    when(connections.connect(any(), any())).thenReturn(Optional.of(mock(McpConnection.class)));
    doReturn(true).when(harness).enabled();
    doReturn(List.of()).when(harness).supportedChoices();
  }

  @Test
  void independentRewriteSeesOriginalInput(@Autowired BoardSettingsManager settings)
      throws Exception {
    settings.saveBoardSettings(board, settings.boardOverrides(board).toBuilder()
        .editTicketDrafts(true).build());
    final MvcResult page = mvc.perform(get(url + "/new")).andReturn();
    final String key = ((TicketRegistrationForm) page.getModelAndView().getModel().get("form"))
        .rewriteKey().toString();
    doReturn(completed(REPLY), completed("""
        [{"number":1,"title":"Export","text":"Save filtered rows.","goals":[]}]
        """)).when(harness).start(any());
    mvc.perform(request(url + "/rewrite", page).param("rewriteKey", key)
        .param("description", "Original export notes").param("goals", "Human goal")
        .param("designEngine.harness", "codex"))
        .andExpect(status().isOk()).andExpect(jsonPath("$.title").value("Export"))
        .andExpect(jsonPath("$.categories[0]").value("New category"))
        .andExpect(jsonPath("$.proposedTestableGoals").isEmpty())
        .andExpect(jsonPath("$.warning").doesNotExist());
    final ArgumentCaptor<HarnessRequest> calls = ArgumentCaptor.forClass(HarnessRequest.class);
    verify(harness, times(2)).start(calls.capture());
    final HarnessRequest edit = calls.getAllValues().getLast();
    assertThat(edit.prompt()).contains("Original export notes", "Human goal", "Suggested title",
        "Verify the new behavior.");
    assertThat(edit.thread()).isEmpty();
    assertThat(edit.operation()).isEqualTo(HarnessRequest.Operation.TEXT_ONLY);
    assertThat(edit.mcp()).isEmpty();
  }

  @Test
  void invalidIndependentEditLeavesOriginalSuggestion(@Autowired BoardSettingsManager settings)
      throws Exception {
    settings.saveBoardSettings(board, settings.boardOverrides(board).toBuilder()
        .editTicketDrafts(true).build());
    final MvcResult page = mvc.perform(get(url + "/new")).andReturn();
    final String key = ((TicketRegistrationForm) page.getModelAndView().getModel().get("form"))
        .rewriteKey().toString();
    doReturn(completed(REPLY), completed("""
        [{"number":1,"title":"Changed","text":"Changed","goals":[],"ready":true}]
        """)).when(harness).start(any());
    mvc.perform(request(url + "/rewrite", page).param("rewriteKey", key)
        .param("title", "Rough notes").param("designEngine.harness", "codex"))
        .andExpect(status().isOk()).andExpect(jsonPath("$.title").value("Suggested title"))
        .andExpect(jsonPath("$.warning", containsString("Automatic AI review did not finish")))
        .andExpect(jsonPath("$.warning", containsString("original AI draft is unchanged")));
    verify(harness, times(2)).start(any());
  }

  @Test
  void reviewsAnUntitledDraftAndRegistersOnlyTheChosenFieldsWithItsHistory() throws Exception {
    final MvcResult page = mvc.perform(get(url + "/new")).andExpect(status().isOk())
        .andExpect(content().string(containsString("data-rewrite-url=\"" + url + "/rewrite\"")))
        .andExpect(content().string(containsString("<summary>Technicals</summary>"))).andReturn();
    final UUID key = ((TicketRegistrationForm) page.getModelAndView().getModel().get("form"))
        .rewriteKey();
    final UUID file = UUID.randomUUID();
    doReturn(completed(REPLY)).when(harness).start(any());
    mvc.perform(request(url + "/rewrite", page).param("rewriteKey", key.toString())
            .param("description", "Rough notes").param("goals", "Keep this goal, including commas.")
            .param("attachmentIds", file.toString()).param("attachmentNames", "sample.txt")
            .param("designEngine.harness", "codex").param("designEngine.model", "chosen-model"))
        .andExpect(status().isOk()).andExpect(jsonPath("$.title").value("Suggested title"))
        .andExpect(jsonPath("$.proposedTestableGoals[0]").value("Verify the new behavior."));
    final ArgumentCaptor<HarnessRequest> capture = ArgumentCaptor.forClass(HarnessRequest.class);
    verify(harness).start(capture.capture());
    final HarnessRequest sent = capture.getValue();
    assertThat(sent.prompt()).contains("Rough notes", "Keep this goal, including commas.",
        "${attachment:" + file + "} sample.txt", "rewrite-v2");
    assertThat(sent.choice().mode().modelName()).isEqualTo("chosen-model");
    assertThat(store.tickets().listActive()).isEmpty();
    final String id = sent.runDirectory().getParent().getFileName().toString();
    final MockHttpServletRequestBuilder save = request(url, page)
        .param("rewriteKey", key.toString())
        .param("title", "My final title").param("description", "Suggested description")
        .param("branchSuffix", "rewrite").param("goals", "Keep this goal, including commas.");
    mvc.perform(save).andExpect(status().is3xxRedirection());
    mvc.perform(save).andExpect(status().is3xxRedirection());
    final TicketId ticket = new TicketId(id);
    assertThat(store.tickets().listActive()).hasSize(1);
    final TicketDbo saved = store.tickets().find(ticket).orElseThrow();
    assertThat(saved.title()).isEqualTo("My final title");
    assertThat(saved.text()).isEqualTo("Suggested description");
    assertThat(saved.branchName()).isEqualTo("canai/" + id + "_rewrite");
    assertThat(store.categories().list(ticket)).isEmpty();
    final TicketPromptExchange exchange = store.prompts().history(ticket).getFirst();
    assertThat(store.prompts().find(ticket, exchange.request().id()).orElseThrow().message())
        .isEqualTo(sent.prompt());
    assertThat(exchange.response().orElseThrow().tokenUse()).contains(USAGE);
    assertThat(store.promptResponses().find(ticket, exchange.request().id()).orElseThrow()
        .message()).isEqualTo(REPLY);
  }

  @Test
  void freezesDraftRatesBeforeRegistrationEvenForZeroCost(@Autowired ModelPricingService prices)
      throws Exception {
    final MvcResult page = mvc.perform(get(url + "/new")).andReturn();
    final String key = ((TicketRegistrationForm) page.getModelAndView().getModel().get("form"))
        .rewriteKey().toString();
    prices.save(new ModelPricingDbo("codex", "", "0", "0", "0"));
    doReturn(completed(REPLY)).when(harness).start(any());
    mvc.perform(request(url + "/rewrite", page).param("rewriteKey", key)
        .param("title", "Draft").param("designEngine.harness", "codex"))
        .andExpect(status().isOk());
    prices.save(new ModelPricingDbo("codex", "", "12", "3", "40"));
    final MvcResult saved = mvc.perform(request(url, page).param("rewriteKey", key)
        .param("title", "Final title")).andExpect(status().is3xxRedirection()).andReturn();
    final TicketId id = new TicketId((String) saved.getFlashMap().get("registeredTicketId"));
    final String history = mvc.perform(get(url + "/" + id + "/ai-history"))
        .andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
    assertThat(history).contains("Saved pricing", "$0.00", "26 tokens", "Cached input unknown")
        .doesNotContain("Retrospective", "Pricing unknown", "(incomplete)");
  }

  @Test
  void ignoresLateIndependentEditAfterRegistration(@Autowired BoardSettingsManager settings)
      throws Exception {
    settings.saveBoardSettings(board, settings.boardOverrides(board).toBuilder()
        .editTicketDrafts(true).build());
    final MvcResult page = mvc.perform(get(url + "/new")).andReturn();
    final String key = ((TicketRegistrationForm) page.getModelAndView().getModel().get("form"))
        .rewriteKey().toString();
    final CompletableFuture<Boolean> started = new CompletableFuture<>();
    final ControlledHarness.Run pending = new ControlledHarness.Run();
    doReturn(completed(REPLY)).doAnswer(call -> {
      started.complete(true);
      return pending;
    }).when(harness).start(any());
    try (final ExecutorService threads = Executors.newVirtualThreadPerTaskExecutor()) {
      final Future<MvcResult> rewrite = threads.submit(() -> mvc.perform(
          request(url + "/rewrite", page).param("rewriteKey", key).param("title", "Rough draft"))
          .andReturn());
      final TicketId id;
      try {
        started.get(5, TimeUnit.SECONDS);
        final MvcResult save = mvc.perform(request(url, page).param("rewriteKey", key)
            .param("title", "Chosen title")).andExpect(status().is3xxRedirection()).andReturn();
        id = new TicketId((String) save.getFlashMap().get("registeredTicketId"));
      } finally {
        pending.reply("""
            [{"number":1,"title":"Late","text":"Unwanted","goals":[]}]
            """);
      }
      assertThat(rewrite.get(5, TimeUnit.SECONDS).getResponse().getContentAsString())
          .contains("Suggested title").doesNotContain("Late", "warning");
      assertThat(store.metadata(id).title()).isEqualTo("Chosen title");
      assertThat(store.prompts().history(id)).hasSize(1);
    }
  }

  @Test
  void registersDuringAnOutstandingRewriteAndDeliversTheResponseToTheFinalId(
      @Autowired BoardSettingsManager settings) throws Exception {
    settings.saveBoardSettings(board, settings.boardOverrides(board).toBuilder()
        .editTicketDrafts(true).build());
    final MvcResult page = mvc.perform(get(url + "/new")).andReturn();
    final String key = ((TicketRegistrationForm) page.getModelAndView().getModel().get("form"))
        .rewriteKey().toString();
    final CompletableFuture<HarnessRequest> started = new CompletableFuture<>();
    final CompletableFuture<HarnessResult> response = new CompletableFuture<>();
    final HarnessRun run = mock(HarnessRun.class);
    when(run.completion()).thenReturn(response);
    doAnswer(call -> {
      started.complete(call.getArgument(0));
      return run;
    }).when(harness).start(any());

    try (final ExecutorService threads = Executors.newVirtualThreadPerTaskExecutor()) {
      final Future<MvcResult> rewrite = threads.submit(() -> mvc.perform(
          request(url + "/rewrite", page).param("rewriteKey", key).param("title", "Rough draft"))
          .andReturn());
      final TicketId registered;
      final UUID exchange;
      try {
        final Path directory = started.get(5, TimeUnit.SECONDS).runDirectory();
        final TicketId candidate = new TicketId(directory.getParent().getFileName().toString());
        exchange = UUID.fromString(directory.getFileName().toString());
        store.tickets().createTicket(new TicketDraft("Other ticket", "", TicketPriority.MEDIUM,
            false, ENGINE, ENGINE, "", Optional.of(candidate)));
        final MvcResult saved = threads.submit(() -> mvc.perform(request(url, page)
            .param("rewriteKey", key).param("title", "Final title")).andReturn())
            .get(5, TimeUnit.SECONDS);
        registered = new TicketId((String) saved.getFlashMap().get("registeredTicketId"));
        assertThat(registered).isNotEqualTo(candidate);
        assertThat(store.prompts().history(candidate)).isEmpty();
        assertThat(store.prompts().find(registered, exchange)).isPresent();
        assertThat(store.promptResponses().find(registered, exchange)).isEmpty();
      } finally {
        response.complete(new HarnessResult(REPLY, Optional.empty(), Optional.of(USAGE)));
      }
      final MockHttpServletResponse result = rewrite.get(5, TimeUnit.SECONDS).getResponse();
      assertThat(result.getStatus()).isEqualTo(200);
      assertThat(result.getContentAsString()).contains("Suggested title").doesNotContain("warning");
      verify(harness).start(any());
      assertThat(store.metadata(registered).title()).isEqualTo("Final title");
      assertThat(store.prompts().history(registered)).hasSize(1);
      assertThat(store.promptResponses().find(registered, exchange).orElseThrow().message())
          .isEqualTo(REPLY);
    }
  }

  @Test
  void rewritesLiveEditsWithBoardContextAndRecordsEachAttemptBeforeExecution(
      @Autowired BoardPromptManager prompts, @Autowired BoardSettingsManager settings)
      throws Exception {
    settings.saveBoardSettings(board, settings.boardOverrides(board).toBuilder()
        .editTicketDrafts(true).build());
    final TicketDbo ticket = ticket();
    final TicketId id = ticket.id();
    final String path = url + "/" + id.value();
    store.comments().add(id, "tester", "Remember keyboard access.");
    final UUID retained = store.attachments().add(id, "tester", "keep.txt", "text/plain",
        new ByteArrayInputStream(new byte[0])).id();
    store.attachments().add(id, "tester", "removed.txt", "text/plain",
        new ByteArrayInputStream(new byte[0]));
    prompts.forBoard(board).templates()
        .save(PromptType.TICKET_REWRITE, "Board draft\n${fullTicket}");
    final MvcResult page = mvc.perform(get(path)).andExpect(status().isOk()).andReturn();
    final String revision = store.children(id).revision();
    final MockHttpServletRequestBuilder rewrite = request(path + "/rewrite", page)
        .param("version", "1").param("childrenRevision", revision).param("title", "Unsaved title")
        .param("goals", "Unsaved goal").param("retainedAttachments", retained.toString());
    doThrow(new AgentException("private harness details")).when(harness).start(any());
    mvc.perform(rewrite).andExpect(status().isBadGateway())
        .andExpect(content().string(not(containsString("private harness details"))));
    doAnswer(call -> {
      final HarnessRequest sent = call.getArgument(0);
      final UUID exchange = UUID.fromString(sent.runDirectory().getFileName().toString());
      assertThat(store.promptResponses().find(id, exchange)).isEmpty();
      assertThat(store.prompts().find(id, exchange).orElseThrow().message())
          .isEqualTo(sent.prompt()).contains("Board draft")
          .contains("Unsaved title", "Unsaved goal", "Remember keyboard access.", "keep.txt")
          .doesNotContain("Stored title", "removed.txt");
      return completed("{\"wrong\":true}");
    }).when(harness).start(any());
    mvc.perform(rewrite).andExpect(status().isBadGateway())
        .andExpect(content().string(containsString("invalid rewrite")));
    doReturn(completed(REPLY)).when(harness).start(any());
    mvc.perform(rewrite).andExpect(status().isOk())
        .andExpect(jsonPath("$.title").value("Suggested title"))
        .andExpect(jsonPath("$.warning").doesNotExist());
    verify(harness, times(3)).start(any());
    final List<TicketPromptExchange> history = store.prompts().history(id);
    assertThat(history).hasSize(3);
    assertThat(history).extracting(item -> item.request().id()).doesNotHaveDuplicates();
    assertThat(history.getFirst().response().orElseThrow().successfullyCalled()).isFalse();
    assertThat(store.promptResponses().find(id, history.getLast().request().id()).orElseThrow()
        .message()).isEqualTo(REPLY);
    assertThat(store.tickets().find(id)).contains(ticket);
    assertThat(store.children(id).revision()).isEqualTo(revision);
  }

  @Test
  void skipsExecutionForStaleReadOnlyOrUnauthorizedEditors() throws Exception {
    final TicketDbo ticket = ticket();
    final String path = url + "/" + ticket.id().value();
    final MvcResult page = mvc.perform(get(path)).andReturn();
    final String revision = store.children(ticket.id()).revision();
    final MockHttpServletRequestBuilder previous = request(path + "/rewrite", page)
        .param("version", "1").param("title", "Draft").param("childrenRevision", revision);
    mvc.perform(post(path + "/rewrite")).andExpect(status().isForbidden());
    store.goals().add(ticket.id(), 1, "tester", "Concurrent goal");
    mvc.perform(previous).andExpect(status().isConflict());
    store.tickets().saveTicket(ticket.toBuilder().status(TicketStatus.RUNNING).build());
    mvc.perform(get(path))
        .andExpect(content().string(not(containsString("id=\"ticket-rewrite\""))));
    mvc.perform(request(path + "/rewrite", page).param("version", "2").param("title", "Draft")
        .param("childrenRevision", store.children(ticket.id()).revision()))
        .andExpect(status().isConflict());
    verify(harness, never()).start(any());
    assertThat(store.prompts().history(ticket.id())).isEmpty();
  }

  @Test
  void flushesUpdatesBeforeCompletionAndKeepsConcurrentRewritesSeparate(
      @Autowired WebApplicationContext context, @Autowired ObjectMapper json,
      @Autowired TicketProgress progress) throws Exception {
    final TicketId id = ticket().id();
    final String path = url + "/" + id.value();
    final MvcResult page = mvc.perform(get(path)).andReturn();
    final String revision = store.children(id).revision();
    final CompletableFuture<MockHttpServletResponse> flushed = new CompletableFuture<>();
    final MockMvc streaming = MockMvcBuilders.webAppContextSetup(context)
        .addFilter((request, response, chain) -> {
          final MockHttpServletResponse live = (MockHttpServletResponse) response;
          chain.doFilter(request, new HttpServletResponseWrapper(live) {
            @Override
            public ServletOutputStream getOutputStream() {
              return new DelegatingServletOutputStream(live.getOutputStream()) {
                @Override
                public void flush() throws IOException {
                  super.flush();
                  flushed.complete(live);
                }
              };
            }
          });
        }).build();
    final CompletableFuture<HarnessResult> result = new CompletableFuture<>();
    final HarnessRun pending = mock(HarnessRun.class);
    when(pending.completion()).thenReturn(result);
    doAnswer(call -> {
      final HarnessRequest sent = call.getArgument(0);
      final boolean first = sent.prompt().contains("First attempt");
      sent.progress().accept(new HarnessProgress(first ? OptionalInt.of(35) : OptionalInt.empty(),
          first ? "Reviewing notes" : "Checking descriptions"));
      return first ? pending : completed(REPLY);
    }).when(harness).start(any());
    try (final ExecutorService threads = Executors.newVirtualThreadPerTaskExecutor()) {
      final Future<MvcResult> first = threads.submit(() -> streaming.perform(
          request(path + "/rewrite", page).param("version", "1").param("childrenRevision", revision)
              .param("title", "First attempt").accept(MediaType.APPLICATION_NDJSON)).andReturn());
      try {
        final MockHttpServletResponse live = flushed.get(5, TimeUnit.SECONDS);
        assertThat(live.isCommitted()).isTrue();
        assertThat(live.getContentAsString()).contains("Reviewing notes", "\"progress\":35")
            .doesNotContain("Suggested title");
        assertThat(first.isDone()).isFalse();
        assertThat(progress.forBoard(board.id())).isEmpty();
        mvc.perform(request(path + "/rewrite", page).param("version", "1")
                .param("childrenRevision", revision).param("title", "Second attempt")
                .accept(MediaType.APPLICATION_NDJSON))
            .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_NDJSON))
            .andExpect(content().string(containsString("\"progress\":null")))
            .andExpect(content().string(containsString("Checking descriptions")))
            .andExpect(content().string(not(containsString("Reviewing notes"))));
      } finally {
        result.complete(new HarnessResult(REPLY, Optional.empty(), Optional.of(USAGE)));
      }
      final List<String> lines = first.get(5, TimeUnit.SECONDS).getResponse().getContentAsString()
          .lines().toList();
      assertThat(lines).hasSize(2);
      final JsonNode terminal = json.readTree(lines.getLast());
      assertThat(terminal.path("type").asText()).isEqualTo("result");
      assertThat(terminal.path("result")).isEqualTo(json.readTree(REPLY));
    }
    final List<TicketPromptExchange> history = store.prompts().history(id);
    assertThat(history).hasSize(2);
    for (final TicketPromptExchange exchange : history) {
      assertThat(store.promptResponses().find(id, exchange.request().id()).orElseThrow().message())
          .isEqualTo(REPLY);
    }
  }

  @Test
  void endsDraftStreamsWithOneSafeErrorForInvalidRepliesFailuresAndTimeouts() throws Exception {
    final MvcResult page = mvc.perform(get(url + "/new")).andReturn();
    final String key = ((TicketRegistrationForm) page.getModelAndView().getModel().get("form"))
        .rewriteKey().toString();
    final MockHttpServletRequestBuilder draft = request(url + "/rewrite", page)
        .param("rewriteKey", key).param("title", "Try again").accept(MediaType.APPLICATION_NDJSON);
    doAnswer(call -> {
      final HarnessRequest sent = call.getArgument(0);
      sent.progress().accept(new HarnessProgress(OptionalInt.of(50), "Reading notes"));
      return completed("{\"private\":\"bad response\"}");
    }).when(harness).start(any());
    final String invalid = mvc.perform(draft).andReturn().getResponse().getContentAsString();
    assertThat(invalid.lines().toList()).hasSize(2);
    assertThat(invalid).contains("Reading notes", "invalid rewrite")
        .containsOnlyOnce("\"type\":\"error\"").doesNotContain("private", "\"type\":\"result\"");
    doThrow(new AgentException("private details")).when(harness).start(any());
    mvc.perform(draft).andExpect(content().string(containsString("could not complete")))
        .andExpect(content().string(not(containsString("private"))));
    final ControlledHarness.Run slow = spy(new ControlledHarness.Run());
    doReturn(Duration.ZERO).when(harness).runTimeout();
    doReturn(slow).when(harness).start(any());
    final MockHttpServletResponse timeout = mvc.perform(draft).andReturn().getResponse();
    slow.reply(REPLY);
    verify(slow).cancel();
    assertThat(timeout.getContentAsString()).containsOnlyOnce("\"type\":\"error\"")
        .contains("timed out").doesNotContain("\"type\":\"result\"", "Suggested title");
  }

  @Test
  @DirtiesContext
  void renewedSessionRegistersAndEditsDuringBothPendingStages(
      @Autowired RestartAdmission admission) throws Exception {
    final MvcResult page = mvc.perform(get(url + "/new")).andReturn();
    final String old = (String) page.getModelAndView().getModel().get("ticketToken");
    final MockHttpSession session = new MockHttpSession();
    final String token = mvc.perform(get("/restart/session").session(session))
        .andExpect(status().isOk()).andReturn().getResponse().getHeader("X-Canai-Token");
    assertThat(token).isNotBlank().isNotEqualTo(old);
    final Permit worker = admission.worker().orElseThrow();
    admission.request();
    final String key = UUID.randomUUID().toString();
    final MvcResult saved = mvc.perform(post(url).session(session).param("ticketToken", token)
        .param("rewriteKey", key).param("title", "Pending").param("priority", "MEDIUM")
        .param("ready", "true")).andExpect(status().is3xxRedirection()).andReturn();
    final TicketId id = new TicketId((String) saved.getFlashMap().get("registeredTicketId"));
    assertThat(store.metadata(id).ready()).isTrue();
    try (final Permit ai = admission.interactive(Operation.REWRITE)) {
      worker.close();
      mvc.perform(post(url + "/" + id + "/edit").session(session).param("ticketToken", token)
          .param("title", "Edited").param("priority", "MEDIUM").param("version", "1")
          .param("childrenRevision", store.children(id).revision()).param("ready", "true"))
          .andExpect(status().is3xxRedirection());
      assertThat(store.metadata(id).title()).isEqualTo("Edited");
      assertThat(store.leases().current(id)).isEmpty();
    }
    mvc.perform(post(url).session(session).param("ticketToken", token))
        .andExpect(status().isServiceUnavailable());
    assertThat(store.tickets().listActive()).hasSize(1);
  }

  private TicketDbo ticket() {
    return store.tickets().createTicket(
        new TicketDraft("Stored title", "Original", TicketPriority.MEDIUM, false, ENGINE, ENGINE));
  }

  private static HarnessRun completed(String response) {
    final HarnessRun run = mock(HarnessRun.class);
    when(run.completion()).thenReturn(CompletableFuture.completedFuture(
        new HarnessResult(response, Optional.empty(), Optional.of(USAGE))));
    return run;
  }

  private static MockHttpServletRequestBuilder request(String path, MvcResult page) {
    return post(path).session((MockHttpSession) page.getRequest().getSession(false))
        .param("ticketToken", (String) page.getModelAndView().getModel().get("ticketToken"))
        .param("priority", "MEDIUM");
  }
}
