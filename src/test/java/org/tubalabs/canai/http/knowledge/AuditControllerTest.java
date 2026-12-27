package org.tubalabs.canai.http.knowledge;

import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;
import static org.hamcrest.Matchers.containsString;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.redirectedUrl;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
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
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.tubalabs.canai.app.board.data.BoardMemoryManager;
import org.tubalabs.canai.app.board.registration.BoardBaseDbo;
import org.tubalabs.canai.app.board.registration.BoardBaseService;
import org.tubalabs.canai.app.knowledge.audit.AuditReport;
import org.tubalabs.canai.app.knowledge.audit.KnowledgeAudits;
import org.tubalabs.canai.app.settings.BoardSettingsManager;
import org.tubalabs.canai.app.startup.StartupChecks;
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
import org.tubalabs.canai.integration.git.DreamEvidence;
import org.tubalabs.canai.integration.git.GitCheckout;
import org.tubalabs.canai.integration.git.GitInvestigation;

@Tag("automated-integration")
@SpringBootTest
@AutoConfigureMockMvc
class AuditControllerTest {
  private static final String URL = "/r/audit/knowledge/audit";
  private static final String SOURCE = "a".repeat(40);
  @TempDir
  static Path runtime;
  @MockitoBean
  GitCheckout checkout;
  @MockitoBean
  GitInvestigation git;
  @MockitoBean
  DreamEvidence evidence;
  @MockitoBean
  StartupChecks startup;
  @MockitoSpyBean
  CodexHarness harness;

  private final MockHttpSession session = new MockHttpSession();
  private final String token = FormToken.forSession(session);

  @DynamicPropertySource
  static void properties(DynamicPropertyRegistry properties) {
    properties.add("CANAI_RUNTIME_DIR", runtime::toString);
  }

  @Test
  @DirtiesContext
  void reviewsBothCatalogsWithExplicitDecisions(@Autowired MockMvc mvc,
      @Autowired BoardBaseService boards, @Autowired BoardMemoryManager memories,
      @Autowired BoardSettingsManager settings, @Autowired KnowledgeAudits audits)
      throws Exception {
    final BoardBaseDbo board = prepare(boards, settings);
    final MemoryService products = memories.forBoard(board);
    final LessonService lessons = memories.lessonsForBoard(board);
    final List<String> ui = List.of("Board");
    final MemoryDbo keep = products.createProduct("Keyboard", ui, "Focus follows selection.");
    final MemoryDbo edit = products.createProduct("Filters", ui, "Filters reset on refresh.");
    final LessonDbo merge = lessons.create("Focus", "Check focus.", ui, Optional.empty());
    final LessonDbo remove = lessons.create("One off", "Old workaround.", ui, Optional.empty());
    final CompletableFuture<HarnessResult> future = new CompletableFuture<>();
    final HarnessRun run = mock(HarnessRun.class);
    when(run.completion()).thenReturn(future);
    doAnswer(call -> {
      final HarnessRequest request = call.getArgument(0);
      assertThat(request.access()).isEqualTo(HarnessRequest.Access.READ_ONLY);
      assertThat(request.mcp()).isEmpty();
      assertThat(request.prompt()).contains(SOURCE, keep.entryId().toString(), "199");
      assertThat(Files.readString(request.workspace().resolve("catalog.json")))
          .contains(merge.content(), edit.memory());
      return run;
    }).when(harness).start(any());
    mvc.perform(get(URL)).andExpect(status().isOk())
        .andExpect(content().string(containsString("Generate report")));
    mvc.perform(post(URL).session(session).param("token", "wrong"))
        .andExpect(status().isForbidden());
    mvc.perform(post(URL).session(session).param("token", token)).andExpect(redirectedUrl(URL));
    mvc.perform(post(URL).session(session).param("token", token)).andExpect(status().isConflict());
    mvc.perform(get(URL + "/progress")).andExpect(content().json("{\"running\":true}"));
    assertThat(audits.progress(board.toBuilder().name("Renamed").build()).running()).isTrue();
    future.complete(new HarnessResult(reply(keep, edit, merge, remove), Optional.empty(),
        Optional.empty()));
    await().until(() -> !audits.progress(board).running());
    assertThat(audits.progress(board).error()).isEmpty();
    final AuditReport report = audits.latest(board).orElseThrow();
    assertThat(report.pending()).isEqualTo(4);
    assertThat(products.find(edit.entryId())).contains(edit);
    assertThat(lessons.list()).hasSize(2);
    settings.saveBoardSettings(board, settings.boardOverrides(board).toBuilder()
        .maxFactCharacters(Optional.of(10)).build());
    mvc.perform(get(URL)).andExpect(status().isOk())
        .andExpect(content().string(containsString("data-limit=\"10\"")))
        .andExpect(content().string(containsString("Filters reset on refresh.")))
        .andExpect(content().string(containsString("Filters persist.")))
        .andExpect(content().string(containsString("restoreFilters()")));
    final UUID id = report.run().id();
    mvc.perform(decide(id, keep.entryId(), "KEEP")).andExpect(redirectedUrl(URL));
    mvc.perform(decide(id, keep.entryId(), "DELETE").param("confirmed", "true"))
        .andExpect(status().isConflict());
    mvc.perform(decide(id, edit.entryId(), "REWRITE").param("summary", "Changed label")
        .param("body", "Filters persist after reload.")).andExpect(redirectedUrl(URL));
    assertThat(products.find(edit.entryId())).contains(edit.toBuilder()
        .memory("Filters persist after reload.").memorySummary("Changed label").build());
    mvc.perform(decide(id, remove.entryId(), "DELETE")).andExpect(status().isConflict());
    mvc.perform(decide(id, remove.entryId(), "DELETE").param("confirmed", "true"))
        .andExpect(redirectedUrl(URL));
    mvc.perform(decide(id, merge.entryId(), "MERGE").param("confirmed", "true")
        .param("target", keep.entryId().toString()).param("targetRevision", "stale")
        .param("summary", "Focus").param("body", "Combined.")).andExpect(status().isConflict());
    assertThat(lessons.find(merge.entryId())).contains(merge);
    mvc.perform(decide(id, merge.entryId(), "MERGE").param("confirmed", "true")
        .param("target", keep.entryId().toString()).param("targetRevision", keep.revision())
        .param("summary", "Focus").param("body", "Combined.")).andExpect(redirectedUrl(URL));
    assertThat(lessons.list()).isEmpty();
    assertThat(products.find(keep.entryId())).contains(keep.toBuilder().memory("Combined.").build());
    assertThat(audits.latest(board).orElseThrow().pending()).isZero();
    mvc.perform(get(URL)).andExpect(status().isOk())
        .andExpect(content().string(containsString("Merged into")));
    invalidRunKeepsReport(mvc, audits, board, id);
    settings.saveBoardSettings(board, BoardSettingsDbo.builder().knowledgeDisabled(true).build());
    mvc.perform(post(URL).session(session).param("token", token)).andExpect(status().isConflict());
  }

  private void invalidRunKeepsReport(MockMvc mvc, KnowledgeAudits audits, BoardBaseDbo board,
      UUID report) throws Exception {
    final HarnessRun bad = mock(HarnessRun.class);
    when(bad.completion()).thenReturn(CompletableFuture.completedFuture(
        new HarnessResult("{}", Optional.empty(), Optional.empty())));
    doReturn(bad).when(harness).start(any());
    mvc.perform(post(URL).session(session).param("token", token)).andExpect(redirectedUrl(URL));
    await().until(() -> !audits.progress(board).running());
    assertThat(audits.progress(board).error()).isNotBlank();
    assertThat(audits.latest(board).orElseThrow().run().id()).isEqualTo(report);
  }

  private BoardBaseDbo prepare(BoardBaseService boards, BoardSettingsManager settings)
      throws Exception {
    when(startup.ready()).thenReturn(true);
    final Path source = Files.createDirectories(runtime.resolve("boards/audit/checkout"));
    Files.createDirectories(source.resolveSibling("board"));
    Files.writeString(source.getParent().resolve("settings.yml"),
        "id: audit\nname: Audit\ngitPath: fixture\n");
    final BoardBaseDbo board = boards.find("audit").orElseThrow();
    doReturn(true).when(harness).enabled();
    settings.saveBoardSettings(board, BoardSettingsDbo.builder().testingBranch(Optional.of("test"))
        .suggestedInvestigationEngine(Optional.of(new EngineChoice("codex", null, null))).build());
    when(git.refresh(eq(source), any(), eq("test"))).thenReturn(SOURCE);
    doAnswer(call -> {
      final Path root = call.getArgument(2);
      Files.writeString(root.resolve("index.tsv"), "1.txt = filter.js\n");
      Files.writeString(root.resolve("1.txt"), "restoreFilters()\n");
      return null;
    }).when(evidence).reference(eq(source), eq(SOURCE), any());
    return board;
  }

  private MockHttpServletRequestBuilder decide(UUID report, UUID entry, String action) {
    return post(URL + "/decide").session(session).param("token", token)
        .param("report", report.toString()).param("entry", entry.toString())
        .param("action", action);
  }

  private String reply(MemoryDbo keep, MemoryDbo edit, LessonDbo merge, LessonDbo remove) {
    return """
        {"findings":[
          {"entry":"%s","action":"KEEP","role":"PRODUCT","verdict":"SUPPORTED",
           "reason":"Covered by tests.","path":"filter.js","line":1,"replacement":""},
          {"entry":"%s","action":"REWRITE","role":"PRODUCT","verdict":"CONFLICT",
           "reason":"Filters survive refresh.","path":"filter.js","line":1,
           "replacement":"Filters persist."},
          {"entry":"%s","action":"MERGE","role":"PRODUCT","verdict":"PARTIAL",
           "reason":"Already covered.","path":"filter.js","line":1,
           "replacement":"Combined.","mergeInto":"%s"},
          {"entry":"%s","action":"DELETE","role":"NEITHER","verdict":"UNVERIFIED",
           "reason":"One-off note.","path":"","line":0,"replacement":""}
        ]}
        """.formatted(keep.entryId(), edit.entryId(), merge.entryId(), keep.entryId(),
        remove.entryId());
  }
}
