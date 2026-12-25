package org.tubalabs.canai.app.dream;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.fasterxml.jackson.databind.node.ObjectNode;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.Set;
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
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.tubalabs.canai.app.board.data.BoardMemoryManager;
import org.tubalabs.canai.app.board.data.BoardTicketManager;
import org.tubalabs.canai.app.board.registration.BoardBaseDbo;
import org.tubalabs.canai.app.board.registration.BoardBaseService;
import org.tubalabs.canai.app.dream.DreamReviewDbo.Result;
import org.tubalabs.canai.app.dream.DreamReviewDbo.State;
import org.tubalabs.canai.app.settings.BoardSettingsManager;
import org.tubalabs.canai.app.startup.StartupChecks;
import org.tubalabs.canai.board.BoardSettingsDbo;
import org.tubalabs.canai.board.knowledge.DreamFinding;
import org.tubalabs.canai.board.memories.MemoryDbo;
import org.tubalabs.canai.board.memories.MemoryService;
import org.tubalabs.canai.board.ticket.TicketDbo;
import org.tubalabs.canai.board.ticket.TicketDraft;
import org.tubalabs.canai.board.ticket.TicketPriority;
import org.tubalabs.canai.board.ticket.TicketSubtype;
import org.tubalabs.canai.board.ticket.TicketType;
import org.tubalabs.canai.board.ticket.boardstate.TicketStatus;
import org.tubalabs.canai.board.ticket.persistence.TicketGitRepoStorage;
import org.tubalabs.canai.board.ticket.persistence.files.TicketYaml;
import org.tubalabs.canai.http.FormToken;
import org.tubalabs.canai.integration.ai.ControlledHarness;
import org.tubalabs.canai.integration.ai.EngineChoice;
import org.tubalabs.canai.integration.ai.Harness;
import org.tubalabs.canai.integration.ai.HarnessRegistry;
import org.tubalabs.canai.integration.ai.HarnessRequest;
import org.tubalabs.canai.integration.git.DreamEvidence;
import org.tubalabs.canai.integration.git.GitCheckout;

@Tag("automated-integration")
@SpringBootTest
@AutoConfigureMockMvc
class RegressionDecisionsTest {
  private static final EngineChoice ENGINE = new EngineChoice("fixture", null, null);
  private static final String REQUIREMENT = "Keep selected filters when the board refreshes.";
  private static final String EVIDENCE = "Refreshing the board clears the priority filter.";
  @TempDir
  static Path runtime;
  @MockitoBean
  StartupChecks startup;
  @MockitoBean
  GitCheckout checkout;
  @MockitoBean
  DreamEvidence evidence;
  @MockitoBean
  HarnessRegistry harnesses;
  @Autowired
  MockMvc mvc;
  private final MockHttpSession session = new MockHttpSession();
  private final String token = FormToken.forSession(session);
  private final UUID run = UUID.randomUUID();
  private final UUID review = UUID.randomUUID();
  private BoardBaseDbo board;
  private MemoryService products;
  private MemoryDbo product;
  private Path directory;
  private String history;
  private String action;

  @DynamicPropertySource
  static void runtime(DynamicPropertyRegistry properties) {
    properties.add("CANAI_RUNTIME_DIR", runtime::toString);
    properties.add("CODEX_HOME", () -> runtime.resolve("codex-home").toString());
  }

  @BeforeEach
  void setup(@Autowired BoardBaseService boards, @Autowired BoardSettingsManager settings,
      @Autowired DreamReports reports, @Autowired BoardMemoryManager memories) throws IOException {
    when(startup.ready()).thenReturn(true);
    final Harness harness = mock(Harness.class);
    when(harnesses.find("fixture")).thenReturn(Optional.of(harness));
    when(harnesses.all()).thenReturn(List.of(harness));
    when(harnesses.onlyId()).thenReturn(Optional.of("fixture"));
    when(harness.id()).thenReturn("fixture");
    when(harness.enabled()).thenReturn(true);
    when(harness.runTimeout()).thenReturn(Duration.ofSeconds(15));
    final String id = "board-" + run;
    final Path root = Files.createDirectories(runtime.resolve("boards").resolve(id));
    Files.createDirectory(root.resolve("checkout"));
    Files.createDirectory(root.resolve("board"));
    Files.writeString(root.resolve("settings.yml"), """
        id: %s
        name: Project board
        gitPath: https://github.com/owner/project.git
        """.formatted(id));
    board = boards.find(id).orElseThrow();
    settings.saveBoardSettings(board, BoardSettingsDbo.builder()
        .suggestedDesignEngine(Optional.of(ENGINE))
        .suggestedImplementationEngine(Optional.of(ENGINE))
        .suggestedInvestigationEngine(Optional.of(ENGINE)).aiTestsByDefault(true)
        .markReadyByDefault(true).build());
    products = memories.forBoard(board);
    product = products.createProduct("Board filters", List.of("Workflow"), REQUIREMENT);
    directory = reports.directory(board);
    final DreamJournal journal = new DreamJournal(directory);
    final DreamFinding finding = new DreamFinding(DreamFinding.Action.REGRESSION,
        DreamFinding.Kind.PRODUCT, Optional.of(product.entryId()), Optional.empty(),
        "Priority filter resets on refresh", "", "", "src/Board.java", EVIDENCE,
        "Operators can lose track of urgent tickets.");
    final DreamReviewDbo item = new DreamReviewDbo(run, review, finding, State.REGRESSION,
        Optional.empty(), REQUIREMENT, product.revision(), "", "");
    journal.record(new DreamRunDbo(run, Instant.now(), "a".repeat(40), "", "b".repeat(40),
        "", products.current().revision(), "Testing branch", "Checked board filters.", true),
        List.of(), List.of(item));
    journal.finish(run);
    history = "/r/" + id + "/knowledge/";
    action = "/r/" + id + "/dreams/" + run + "/" + review;
  }

  private DreamReviewDbo saved() throws IOException {
    return new DreamJournal(directory).review(run, review);
  }

  private String page() throws Exception {
    final String tab = saved().open() ? "proposals" : "history";
    return mvc.perform(get(history + tab).session(session)).andExpect(status().isOk()).andReturn()
        .getResponse().getContentAsString(StandardCharsets.UTF_8);
  }

  private MockHttpServletRequestBuilder choose(String choice) {
    return post(action).session(session).param("settingsToken", token).param("choice", choice);
  }

  @Test
  void investigationAndInvalidDismissalsLeaveFindingOpen(@Autowired DreamReports reports)
      throws Exception {
    final String html = page();
    assertThat(html).contains("Update knowledge", "Fix regression", "Start investigation",
        "Dismiss finding", "Invalid finding", "Already fixed", "data-prompt")
        .doesNotContain("Acknowledge");
    mvc.perform(choose("REJECT")).andExpect(status().isConflict());
    mvc.perform(choose("DISMISS").header("X-Canai-Form", "1"))
        .andExpect(status().isBadRequest())
        .andExpect(result -> assertThat(result.getResponse().getContentAsString())
            .contains("data-error-for=\"reason\""));
    mvc.perform(choose("DISMISS").param("reason", "OTHER")).andExpect(status().isBadRequest());
    mvc.perform(choose("DISMISS").param("reason", "INVALID_FINDING").param("text", "Other"))
        .andExpect(status().isBadRequest());
    final String draft = mvc.perform(choose("INVESTIGATE"))
        .andExpect(status().is3xxRedirection()).andReturn().getResponse().getRedirectedUrl();
    final String chat = mvc.perform(get(draft).session(session)).andExpect(status().isOk())
        .andReturn().getResponse().getContentAsString(StandardCharsets.UTF_8);
    assertThat(chat).contains("Dreaming · " + saved().finding().summary(), "#review-" + review)
        .containsSubsequence("id=\"regression-context\"", "Approved requirement", REQUIREMENT,
            "Evidence", EVIDENCE, "src/Board.java", "id=\"composer\"")
        .containsPattern("id=\"chat-message\"[^>]*></textarea>");
    assertThat(chat.substring(chat.indexOf("id=\"composer\"")))
        .doesNotContain(REQUIREMENT, EVIDENCE, "src/Board.java");
    assertThat(reports.investigation(board, run, review).snapshot().evidence())
        .contains(REQUIREMENT, EVIDENCE, "src/Board.java");
    assertThat(saved().state()).isEqualTo(State.REGRESSION);
    assertThat(saved().decided()).isEmpty();
    mvc.perform(choose("DISMISS").param("reason", "ALREADY_FIXED"))
        .andExpect(status().is3xxRedirection());
    assertThat(saved().decided()).isPresent();
    assertThat(page()).contains("Dismissed · Already fixed", REQUIREMENT, EVIDENCE)
        .doesNotContain("Start investigation");
    mvc.perform(choose("FIX_REGRESSION")).andExpect(status().isConflict());
  }

  @Test
  void disabledKnowledgeKeepsEvidenceAndBlocksDecisions(@Autowired BoardSettingsManager settings)
      throws Exception {
    settings.knowledgeEnabled(board, false);
    assertThat(page()).contains(EVIDENCE, REQUIREMENT, "Dreaming is paused")
        .doesNotContain("Run Dreaming now", "Review all files", "Start investigation",
            "Dismiss finding", "Fix regression");
    mvc.perform(choose("DISMISS").param("reason", "INVALID_FINDING"))
        .andExpect(status().isConflict());
    assertThat(saved().state()).isEqualTo(State.REGRESSION);
    assertThat(products.find(product.entryId())).contains(product);
  }

  @Test
  void rejectsExtraReasonsAndRecordsInvalidFinding() throws Exception {
    mvc.perform(choose("DISMISS").param("reason", "INVALID_FINDING", "ALREADY_FIXED"))
        .andExpect(status().isBadRequest());
    mvc.perform(choose("DISMISS").param("reason", "INVALID_FINDING"))
        .andExpect(status().is3xxRedirection());
    assertThat(page()).contains("Dismissed · Invalid finding");
  }

  @Test
  void unavailableEngineLeavesAnExplicitFailureAndNoSecondDecision() throws Exception {
    when(harnesses.find("fixture")).thenReturn(Optional.empty());
    mvc.perform(choose("UPDATE_KNOWLEDGE")).andExpect(status().is3xxRedirection());
    assertThat(saved().result()).contains(Result.FAILED);
    assertThat(page()).contains("Update unconfirmed", REQUIREMENT);
    assertThat(products.find(product.entryId())).contains(product);
    assertThat(submitFix()).isEqualTo(409);
  }

  @Test
  void oldAcknowledgementHasNoInventedReason() throws Exception {
    final Path file = directory.resolve("dreaming").resolve(run.toString())
        .resolve("reviews").resolve(review + ".yml");
    final ObjectNode legacy = TicketYaml.fields(saved().transition(State.DISMISSED));
    legacy.remove(List.of("dismissal", "ticket", "result"));
    Files.write(file, TicketYaml.bytes(legacy));
    assertThat(saved().dismissal()).isEmpty();
    assertThat(page()).contains("Investigation acknowledged").doesNotContain("Dismiss finding");
  }

  @Test
  void simultaneousFixesRegisterOneEditableTicket(@Autowired BoardTicketManager tickets)
      throws Exception {
    try (final ExecutorService workers = Executors.newVirtualThreadPerTaskExecutor()) {
      final List<Future<Integer>> responses = workers.invokeAll(List.of(
          () -> submitFix(), () -> submitFix()));
      assertThat(List.of(responses.getFirst().get(), responses.getLast().get()))
          .containsExactlyInAnyOrder(302, 409);
    }
    final DreamReviewDbo decision = saved();
    final TicketGitRepoStorage store = tickets.forBoard(board);
    assertThat(store.tickets().listActive()).hasSize(1);
    final TicketDbo ticket = store.tickets().find(decision.ticket().orElseThrow()).orElseThrow();
    assertThat(ticket.type()).isEqualTo(TicketType.IMPLEMENTATION);
    assertThat(ticket.subtype()).contains(TicketSubtype.DREAMING_FOLLOWUP);
    assertThat(new String(TicketYaml.bytes(ticket.metadata()), StandardCharsets.UTF_8))
        .contains("dreaming-followup");
    assertThat(ticket.text()).contains(EVIDENCE, REQUIREMENT);
    assertThat(ticket.ready()).isFalse();
    assertThat(ticket.status()).isEqualTo(TicketStatus.TODO);
    assertThat(ticket.aiTests()).isTrue();
    assertThat(ticket.suggestedDesignEngine()).isEqualTo(ENGINE);
    assertThat(ticket.suggestedImplementationEngine()).isEqualTo(ENGINE);
    final TicketGitRepoStorage.Children children = store.children(ticket.id());
    assertThat(children.goals()).hasSize(2);
    assertThat(children.goals().getFirst().text()).contains(REQUIREMENT);
    final TicketDraft edit = new TicketDraft("Override", "Changed", TicketPriority.LOW, false,
        new EngineChoice("alternate", null, null), ENGINE);
    final TicketDbo edited = store.edit(ticket.id(), new TicketGitRepoStorage.Edit(
        ticket.version(), children.revision(), edit, List.of(), List.of(), List.of(),
        Set.of(), "Tester", List.of()));
    assertThat(edited.subtype()).isEqualTo(ticket.subtype());
    assertThat(edited.suggestedDesignEngine()).isEqualTo(edit.designEngine());
    assertThat(edited.aiTests()).isFalse();
    store.deletion().delete(edited.id(), edited.version(), ignored -> {});
    assertThat(saved()).isEqualTo(decision);
    assertThat(page()).contains("Resolved · Fix regression", ticket.id().value(), EVIDENCE);
    assertThat(submitFix()).isEqualTo(409);
    assertThat(store.tickets().listActive()).isEmpty();
  }

  private int submitFix() throws Exception {
    return mvc.perform(choose("FIX_REGRESSION")).andReturn().getResponse().getStatus();
  }

  @ParameterizedTest
  @ValueSource(booleans = {true, false})
  void selectsOnceBeforeGenerationAndRechecksRevision(boolean concurrentEdit,
      @Autowired RegressionDecisions decisions) throws Exception {
    final Harness harness = harnesses.find("fixture").orElseThrow();
    final CompletableFuture<HarnessRequest> started = new CompletableFuture<>();
    final ControlledHarness.Run turn = new ControlledHarness.Run();
    when(harness.start(any())).thenAnswer(call -> {
      started.complete(call.getArgument(0));
      return turn;
    });
    final String replacement = "Refreshing clears the priority filter.";
    try (final ExecutorService workers = Executors.newVirtualThreadPerTaskExecutor()) {
      final Future<Void> update = workers.submit(() -> {
        if (concurrentEdit) {
          decisions.resolve(board, run, review, State.UPDATE_KNOWLEDGE, Optional.empty());
        } else {
          mvc.perform(choose("UPDATE_KNOWLEDGE")).andExpect(status().is3xxRedirection());
        }
        return null;
      });
      try {
        final HarnessRequest request = started.get(10, TimeUnit.SECONDS);
        assertThat(request.access()).isEqualTo(HarnessRequest.Access.READ_ONLY);
        assertThat(request.choice()).isEqualTo(ENGINE);
        assertThat(request.prompt())
            .contains(EVIDENCE, REQUIREMENT, "src/Board.java", "a".repeat(40));
        assertThat(saved().state()).isEqualTo(State.UPDATE_KNOWLEDGE);
        if (concurrentEdit) {
          for (final State choice : List.of(State.UPDATE_KNOWLEDGE, State.FIX_REGRESSION)) {
            assertThatThrownBy(() ->
                decisions.resolve(board, run, review, choice, Optional.empty()))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("not awaiting a regression decision");
          }
          products.rename(product.entryId(), "New name");
        } else {
          mvc.perform(choose("UPDATE_KNOWLEDGE")).andExpect(status().isConflict());
          assertThat(submitFix()).isEqualTo(409);
        }
      } finally {
        turn.reply("""
            {"summary":"Refresh resets priority","content":"%s"}
            """.formatted(replacement));
      }
      update.get();
    }
    verify(harness).start(any());
    final MemoryDbo updated = products.find(product.entryId()).orElseThrow();
    assertThat(updated.memoryId()).isEqualTo(product.memoryId());
    assertThat(updated.memory()).isEqualTo(concurrentEdit ? REQUIREMENT : replacement);
    assertThat(updated.memorySummary())
        .isEqualTo(concurrentEdit ? "New name" : "Refresh resets priority");
    assertThat(saved().result()).contains(concurrentEdit ? Result.CONFLICT : Result.SAVED);
    assertThat(page()).contains(EVIDENCE, REQUIREMENT,
        concurrentEdit ? "Knowledge unchanged" : "Knowledge updated.");
  }
}
