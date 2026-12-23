package org.tubalabs.canai.http.knowledge;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.not;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.CompletableFuture;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.mockito.ArgumentCaptor;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.tubalabs.canai.app.board.data.BoardMemoryManager;
import org.tubalabs.canai.app.board.registration.BoardBaseDbo;
import org.tubalabs.canai.app.board.registration.BoardBaseService;
import org.tubalabs.canai.app.settings.BoardSettingsManager;
import org.tubalabs.canai.app.startup.StartupChecks;
import org.tubalabs.canai.app.usage.UsageHistory;
import org.tubalabs.canai.board.BoardSettingsDbo;
import org.tubalabs.canai.board.knowledge.LessonDbo;
import org.tubalabs.canai.board.memories.LessonService;
import org.tubalabs.canai.board.memories.MemoryDbo;
import org.tubalabs.canai.board.memories.MemoryService;
import org.tubalabs.canai.http.FormToken;
import org.tubalabs.canai.integration.ai.EngineChoice;
import org.tubalabs.canai.integration.ai.HarnessRequest;
import org.tubalabs.canai.integration.ai.HarnessResult;
import org.tubalabs.canai.integration.ai.HarnessRun;
import org.tubalabs.canai.integration.ai.codex.CodexHarness;
import org.tubalabs.canai.integration.git.GitCheckout;
import org.tubalabs.canai.integration.git.GitSkills;

@Tag("automated-integration")
@SpringBootTest
@AutoConfigureMockMvc
class InstructionControllerTest {
  private static final String URL = "/r/team/knowledge/instructions";
  private static final EngineChoice ENGINE = new EngineChoice("codex", null, null);
  private static final String SKILL = """
      {"editor":"SKILL","name":"review","description":"When reviewing a form",
       "request":"Add verification","markdown":""}
      """;
  @TempDir
  static Path runtime;
  @MockitoBean
  GitCheckout checkout;
  @MockitoBean
  GitSkills git;
  @MockitoBean
  StartupChecks startup;
  @MockitoSpyBean
  CodexHarness harness;
  private final MockHttpSession session = new MockHttpSession();
  private final String token = FormToken.forSession(session);
  private BoardBaseDbo board;

  @DynamicPropertySource
  static void properties(DynamicPropertyRegistry properties) {
    properties.add("CANAI_RUNTIME_DIR", runtime::toString);
  }

  @BeforeEach
  void setup(@Autowired BoardBaseService boards, @Autowired BoardSettingsManager settings)
      throws Exception {
    when(startup.ready()).thenReturn(true);
    final Path root = Files.createDirectories(runtime.resolve("boards/team"));
    Files.createDirectories(root.resolve("board"));
    Files.createDirectories(root.resolve("checkout"));
    Files.writeString(root.resolve("settings.yml"), "id: team\nname: Team\ngitPath: fixture\n");
    board = boards.find("team").orElseThrow();
    settings.saveBoardSettings(board, BoardSettingsDbo.builder().aiTestsByDefault(false)
        .suggestedDesignEngine(Optional.of(ENGINE)).build());
    doReturn(true).when(harness).enabled();
  }

  @Test
  void onlySuppliesTheCurrentDraftAndChosenLesson(@Autowired MockMvc mvc,
      @Autowired BoardMemoryManager knowledge, @Autowired UsageHistory usage) throws Exception {
    final MemoryService catalog = knowledge.forBoard(board);
    final LessonService lessons = knowledge.lessonsForBoard(board);
    final MemoryDbo product = catalog.createProduct("Policy", List.of("UI"), "Private rule");
    catalog.createCategory("Other");
    catalog.saveCategoryInstructions("Other", "Unrelated instructions", "");
    catalog.saveCategoryInstructions("UI", "Saved draft", "");
    final LessonDbo selected = lessons.create("Keyboard", "Test focus", List.of("UI"),
        Optional.empty());
    final LessonDbo other = lessons.create("Hidden advice", "Test clicks", List.of("UI"),
        Optional.empty());
    mvc.perform(get("/r/team/knowledge/categories").param("category", "UI"))
        .andExpect(status().isOk()).andExpect(content().string(containsString("Write with AI")));
    mvc.perform(get(URL + "/lessons")).andExpect(status().isOk())
        .andExpect(content().string(containsString("Keyboard")))
        .andExpect(content().string(not(containsString("Test focus"))));
    final String draft = """
        {"editor":"CATEGORY","name":"UI","description":"Ignore me","request":"Kortere",
         "markdown":"Utkast ${fullTicket}","lessons":{"%s":"%s"}}
        """.formatted(selected.entryId(), selected.revision());
    final String reply = "{\"markdown\":\"Sjekk tastaturfokus.\"}";
    doReturn(answer(reply)).when(harness).start(any());
    mvc.perform(ask(draft)).andExpect(status().isOk()).andExpect(content().json(reply));
    final long now = System.currentTimeMillis();
    assertThat(usage.report(board.id(), now - 60000, now + 1,
        Map.of("Work type", "INSTRUCTION_DRAFT")).totals.attempts).isPositive();
    assertThat(invocation()).contains("CATEGORY", "UI", "Utkast ${fullTicket}", "Kortere",
        "Keyboard", "Test focus").doesNotContain("Hidden advice", "Test clicks", "Private rule",
        "Unrelated instructions", "Saved draft", "Ignore me", selected.entryId().toString());
    assertThat(catalog.getMemories()).containsExactly(product);
    assertThat(lessons.display()).containsExactlyInAnyOrder(selected, other);
    assertThat(catalog.categoryInstructions(List.of("UI", "Other")))
        .extracting(item -> item.markdown())
        .containsExactlyInAnyOrder("Saved draft", "Unrelated instructions");
    verifyNoInteractions(git);
    lessons.update(selected.entryId(), "Keyboard", "New body", List.of("UI"));
    mvc.perform(ask(draft)).andExpect(status().isConflict());
    verify(harness).start(any());
  }

  @Test
  void draftsFromASkillDescriptionWithoutReadingOrPublishingSkills(@Autowired MockMvc mvc)
      throws Exception {
    final String reply = "{\"markdown\":\"When reviewing a form, verify keyboard order.\"}";
    doReturn(answer(reply)).when(harness).start(any());
    mvc.perform(ask(SKILL)).andExpect(status().isOk()).andExpect(content().json(reply));
    assertThat(invocation()).contains("SKILL", "When reviewing a form", "Add verification",
        "\"lessons\":[]").doesNotContain("Test focus", "Hidden advice");
    verifyNoInteractions(git);
  }

  @Test
  void rejectsInvalidInputAndUnavailableEnginesBeforeStarting(@Autowired MockMvc mvc)
      throws Exception {
    mvc.perform(post(URL).session(session).header("X-Canai-Token", "wrong")
        .contentType("application/json").content(SKILL)).andExpect(status().isForbidden());
    mvc.perform(ask(SKILL.replace("When reviewing a form", "").replace("Add verification", "")))
        .andExpect(status().isBadRequest());
    doReturn(false).when(harness).supportsTextOnly();
    mvc.perform(ask(SKILL)).andExpect(status().isBadGateway())
        .andExpect(jsonPath("$.error", containsString("text-only")));
    verify(harness, never()).start(any());
  }

  @Test
  void cancelsTimeoutAndRejectsMalformedReplies(@Autowired MockMvc mvc) throws Exception {
    final HarnessRun slow = mock(HarnessRun.class);
    final CompletableFuture<HarnessResult> future = new CompletableFuture<>();
    when(slow.completion()).thenReturn(future);
    doReturn(Duration.ofMillis(5)).when(harness).runTimeout();
    doReturn(slow, answer("secret diagnostic")).when(harness).start(any());
    mvc.perform(ask(SKILL)).andExpect(status().isGatewayTimeout())
        .andExpect(jsonPath("$.error", containsString("timed out")));
    verify(slow).cancel();
    future.cancel(false);
    mvc.perform(ask(SKILL)).andExpect(status().isBadGateway())
        .andExpect(jsonPath("$.error", containsString("invalid suggestion")))
        .andExpect(content().string(not(containsString("secret diagnostic"))));
    verifyNoInteractions(git);
  }

  private MockHttpServletRequestBuilder ask(String draft) {
    return post(URL).session(session).header("X-Canai-Token", token)
        .contentType("application/json").content(draft);
  }

  private String invocation() {
    final ArgumentCaptor<HarnessRequest> request = ArgumentCaptor.forClass(HarnessRequest.class);
    verify(harness).start(request.capture());
    final HarnessRequest actual = request.getValue();
    assertThat(actual.choice()).isEqualTo(ENGINE);
    assertThat(actual.access()).isEqualTo(HarnessRequest.Access.READ_ONLY);
    assertThat(actual.operation()).isEqualTo(HarnessRequest.Operation.TEXT_ONLY);
    assertThat(actual.mcp()).isEmpty();
    assertThat(actual.thread()).isEmpty();
    assertThat(actual.workspace()).isEmptyDirectory();
    return actual.prompt();
  }

  private static HarnessRun answer(String json) {
    final HarnessRun run = mock(HarnessRun.class);
    when(run.completion()).thenReturn(CompletableFuture.completedFuture(
        new HarnessResult(json, Optional.empty(), Optional.empty())));
    return run;
  }
}
