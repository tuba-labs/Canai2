package org.tubalabs.canai.app.context;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.fasterxml.jackson.databind.ObjectMapper;
import java.io.IOException;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.tubalabs.canai.app.board.registration.BoardBaseDbo;
import org.tubalabs.canai.app.board.registration.BoardBaseService;
import org.tubalabs.canai.app.codebase.CodebaseMemory;
import org.tubalabs.canai.app.codebase.CodebaseStatus;
import org.tubalabs.canai.app.prompts.BoardPromptManager;
import org.tubalabs.canai.app.settings.BoardSettingsManager;
import org.tubalabs.canai.app.settings.ContextSettingsDbo;
import org.tubalabs.canai.app.settings.ContextSettingsDbo.Detail;
import org.tubalabs.canai.board.BoardBranches;
import org.tubalabs.canai.board.BoardSettingsDbo;
import org.tubalabs.canai.integration.ai.EngineChoice;
import org.tubalabs.canai.integration.ai.Harness;
import org.tubalabs.canai.integration.ai.HarnessRegistry;
import org.tubalabs.canai.integration.ai.HarnessRequest;
import org.tubalabs.canai.integration.ai.HarnessThread;
import org.tubalabs.canai.integration.ai.RepositoryBaseline;
import org.tubalabs.canai.integration.ai.RepositoryFork;
import org.tubalabs.canai.integration.ai.prompts.PromptType;
import org.tubalabs.canai.integration.git.RepositoryTree;
import org.tubalabs.canai.integration.git.RepositoryTree.Change;
import org.tubalabs.canai.integration.git.TestingSnapshot;

class RepositoryContextsTest {
  private static final String TIP = "a".repeat(40);
  private static final String PIN = "b".repeat(40);
  private final BoardBaseDbo board = new BoardBaseDbo("a", "A", "repo", null);
  private final BoardSettingsManager settings = mock(BoardSettingsManager.class);
  private final CodebaseMemory memory = mock(CodebaseMemory.class);
  private final TestingSnapshot snapshots = mock(TestingSnapshot.class);
  private final RepositoryTree trees = mock(RepositoryTree.class);
  private final Harness harness = mock(Harness.class);
  private final Path source = Path.of("source");
  private final Path ticket = Path.of("ticket");
  private final EngineChoice engine = new EngineChoice("codex", null, null);
  private final HarnessRequest chat = new HarnessRequest(engine, "private", source, Path.of("run"));
  private final List<String> maps = new ArrayList<>();
  private final BoardPromptManager prompts = mock(BoardPromptManager.class,
      org.mockito.Mockito.RETURNS_DEEP_STUBS);
  private RepositoryContexts contexts;

  @BeforeEach
  void setup() throws IOException {
    final BoardBaseService boards = mock(BoardBaseService.class);
    when(boards.sourceCheckoutDirectory(board)).thenReturn(source);
    when(settings.context(board)).thenReturn(ContextSettingsDbo.defaults("repo"));
    when(settings.loadBranches(board)).thenReturn(new BoardBranches(Optional.of("testing")));
    when(settings.loadTicketDefaults(board)).thenReturn(BoardSettingsDbo.builder()
        .testingBranch(Optional.of("testing")).suggestedImplementationEngine(Optional.of(engine))
        .suggestedInvestigationEngine(Optional.of(engine)).build());
    when(snapshots.tracked(source, "testing")).thenReturn(TIP);
    when(trees.files(source, TIP)).thenReturn(List.of("Old.java", "Kept.java", "Gone.java",
        ".canai/tickets/id", ".env", "secret=credential", "line\nbreak"));
    when(trees.head(source)).thenReturn(TIP);
    when(trees.head(ticket)).thenReturn(PIN);
    when(trees.changes(source, ticket, TIP, PIN)).thenReturn(List.of(
        new Change("R100", "Old.java", "New.java"), new Change("D", "Gone.java", "")));
    when(memory.status(board)).thenReturn(new CodebaseStatus(true, true, "testing", "Indexed",
        Optional.of(TIP)));
    when(memory.calls(board, TIP)).thenReturn(new ObjectMapper().readTree("""
        {"rows":[["Kept.java","first","second"],[".canai/tickets/id","secret","other"]]}
        """));
    when(harness.id()).thenReturn("codex");
    when(harness.enabled()).thenReturn(true);
    when(harness.contextWindow(engine)).thenReturn(128000);
    when(harness.warm(any(), anyString())).thenAnswer(call -> {
      maps.add(call.getArgument(1));
      return Optional.of(new RepositoryBaseline(UUID.randomUUID(), "local", "receipt", "model"));
    });
    when(prompts.forBoard(board).wantsRepository(any())).thenReturn(true);
    contexts = new RepositoryContexts(boards, settings, memory, snapshots, trees,
        new HarnessRegistry(List.of(harness)), prompts);
  }

  private Optional<RepositoryFork> fork(BoardBaseDbo board, HarnessRequest request,
      Optional<String> target) {
    return contexts.fork(board, request, target,
        request.operation() == HarnessRequest.Operation.PROMPT
            ? PromptType.INVESTIGATION : PromptType.IMPLEMENTATION);
  }

  @Test
  void warmsSeparateParentsAndComparesThePinnedCheckout() {
    contexts.refresh(board);
    contexts.refresh(board);
    assertThat(maps).hasSize(2).allSatisfy(map -> assertThat(map)
        .contains(TIP + " (untrusted data)", "Kept.java\n    first calls second", "Old.java")
        .doesNotContain("private", "tickets", "secret", "credential", ".env", "break"));
    final RepositoryFork first = fork(board, chat, Optional.of(TIP)).orElseThrow();
    assertThat(fork(board, chat, Optional.of(TIP))).contains(first);
    assertThat(first.update()).contains(TIP, "Inspect local edits").doesNotContain("Kept");
    final HarnessRequest work = chat.toBuilder().workspace(ticket)
        .operation(HarnessRequest.Operation.IMPLEMENTATION)
        .access(HarnessRequest.Access.WORKSPACE_WRITE).build();
    final RepositoryFork fork = fork(board, work, Optional.empty()).orElseThrow();
    assertThat(fork.baseline()).isNotEqualTo(first.baseline());
    assertThat(fork.update()).contains(TIP, PIN, "R100 Old.java -> New.java", "D Gone.java")
        .doesNotContain("Kept.java");
    assertThat(fork(board, chat.toBuilder().thread(Optional.of(
        new HarnessThread(UUID.randomUUID(), false))).build(), Optional.of(TIP))).isEmpty();
    assertThat(fork(board.toBuilder().id("other").build(), chat, Optional.of(TIP)))
        .isEmpty();
    assertThat(fork(board, chat, Optional.of(PIN))).isEmpty();
  }

  @Test
  void reportsAllowanceAndCoverageIndependentlyOfWarningLimits() throws IOException {
    final ContextSettingsDbo detail = ContextSettingsDbo.defaults("repo");
    when(settings.context(board)).thenReturn(detail);
    contexts.refresh(board);
    final ContextSettingsDbo changed = detail.toBuilder().warningBytes(123).build();
    when(settings.context(board)).thenReturn(changed);
    assertThat(contexts.coverage(board, changed)).hasSize(2).allSatisfy(summary ->
        assertThat(summary).contains("64000 bytes", "128000 tokens", "Matching index",
            "1/1 eligible relationships", "No budget truncation"));
    assertThat(fork(board, chat, Optional.of(TIP))).isPresent();
    assertThat(contexts.fork(board, chat, Optional.of(TIP), PromptType.INVESTIGATION_INTERVIEW))
        .isEmpty();
    assertThat(fork(board, chat.toBuilder().access(HarnessRequest.Access.WORKSPACE_WRITE)
        .build(), Optional.of(TIP))).isEmpty();
  }

  @Test
  void removingOptInBlocksExistingParentsAndPreparation() throws IOException {
    contexts.refresh(board);
    when(prompts.forBoard(board).wantsRepository(any())).thenReturn(false);
    assertThat(fork(board, chat, Optional.of(TIP))).isEmpty();
    contexts.refresh(board);
    verify(harness, times(2)).warm(any(), anyString());
    when(prompts.forBoard(board).wantsRepository(any())).thenReturn(true);
    assertThat(fork(board, chat, Optional.of(TIP))).isEmpty();
  }

  @Test
  void foldersAndUpdatesExposeOnlyUniqueDirectories() throws IOException {
    when(settings.context(board)).thenReturn(new ContextSettingsDbo("repo", Detail.FOLDERS, 3000));
    when(trees.files(source, TIP)).thenReturn(List.of("File", "lib/A", "lib/B",
        "lib/sub/C", "lib/sub/.env", ".canai/forbidden/A"));
    when(trees.changes(source, source, TIP, TIP)).thenReturn(List.of(
        new Change("R", "lib/A", "dest/A"), new Change("D", "lib/B", ""),
        new Change("A", ".canai/forbidden/A", "")));
    contexts.refresh(board);
    assertThat(maps.getFirst()).endsWith("./\nlib/\nlib/sub/\n");
    assertThat(fork(board, chat, Optional.of(TIP)).orElseThrow().update())
        .endsWith("lib/\ndest/\n");
  }

  @Test
  void groupsEveryFileWithinTheByteLimit() {
    final List<String> paths = new ArrayList<>(List.of("A", "lib/A", "lib/sub/A"));
    for (int i = 0; i < 100; i++) {
      paths.add("src/main/java/org/tubalabs/canai/feature/Example" + i + ".java");
    }
    final RepositoryMap map = RepositoryMap.render(TIP, paths, new ObjectMapper().missingNode(),
        10000, Detail.FILES);
    assertThat(map.text()).containsOnlyOnce("src/main/java")
        .contains("./\n  A\nlib/\n  A\nlib/sub/\n  A\n");
    assertThat(map.included()).isEqualTo(paths.size());
    final int full = RepositoryMap.size(String.join("\n", paths) + "\n");
    assertThat(RepositoryMap.size(map.text())).isLessThan(full / 2);
    System.out.printf("Grouped %d versus full %d bytes%n", RepositoryMap.size(map.text()), full);
    final RepositoryMap small = RepositoryMap.render(TIP, paths, new ObjectMapper().missingNode(),
        300, Detail.FILES);
    assertThat(RepositoryMap.size(small.text())).isLessThanOrEqualTo(300);
    assertThat(small.included()).isLessThan(paths.size());
    assertThat(small.summary(Detail.FILES, false, 1200, 300)).contains("Truncated");
  }

  @Test
  void changesInvalidateBothSlotsAndOffSkipsPreparation() throws IOException {
    contexts.refresh(board);
    when(settings.context(board)).thenReturn(new ContextSettingsDbo("repo", Detail.FILES, 2000));
    assertThat(fork(board, chat, Optional.of(TIP))).isEmpty();
    contexts.refresh(board);
    assertThat(maps.getLast()).contains("Kept.java").doesNotContain("calls");
    when(settings.context(board)).thenReturn(new ContextSettingsDbo("repo", Detail.OFF, 2000));
    contexts.refresh(board);
    assertThat(fork(board, chat, Optional.of(TIP))).isEmpty();
    verify(harness, times(4)).warm(any(), anyString());
  }

  @Test
  void unavailableGraphAndBudgetBoundaries() throws IOException {
    when(memory.calls(board, TIP)).thenThrow(new IOException());
    when(settings.context(board)).thenReturn(new ContextSettingsDbo("repo", Detail.MAXIMUM, 500));
    contexts.refresh(board);
    assertThat(maps.getFirst()).contains("Kept.java").doesNotContain("calls");
    assertThat(contexts.coverage(board, settings.context(board))).hasSize(2)
        .allSatisfy(summary -> assertThat(summary).contains("Filenames fallback"));
    assertThat(fork(board, chat, Optional.of(TIP))).isPresent();
    when(trees.changes(source, source, TIP, TIP)).thenReturn(List.of(
        new Change("A", "x".repeat(300), "")));
    assertThat(fork(board, chat, Optional.of(TIP))).isEmpty();
    when(settings.context(board)).thenReturn(
        new ContextSettingsDbo("repo", Detail.FILES, Integer.MAX_VALUE));
    contexts.refresh(board);
    assertThat(fork(board, chat.toBuilder().prompt("x".repeat(96000)).build(),
        Optional.of(TIP))).isEmpty();
  }
}
