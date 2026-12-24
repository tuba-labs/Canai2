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
    contexts = new RepositoryContexts(boards, settings, memory, snapshots, trees,
        new HarnessRegistry(List.of(harness)));
  }

  @Test
  void warmsSeparateParentsAndComparesThePinnedCheckout() {
    contexts.refresh(board);
    contexts.refresh(board);
    assertThat(maps).hasSize(2).allSatisfy(map -> assertThat(map)
        .contains(TIP, "Kept.java first calls second", "Old.java")
        .doesNotContain("private", "tickets", "secret", "credential", ".env", "break"));
    final RepositoryFork first = contexts.fork(board, chat, Optional.of(TIP)).orElseThrow();
    assertThat(contexts.fork(board, chat, Optional.of(TIP))).contains(first);
    assertThat(first.update()).contains(TIP, "Inspect local edits").doesNotContain("Kept");
    final HarnessRequest work = chat.toBuilder().workspace(ticket)
        .operation(HarnessRequest.Operation.IMPLEMENTATION)
        .access(HarnessRequest.Access.WORKSPACE_WRITE).build();
    final RepositoryFork fork = contexts.fork(board, work, Optional.empty()).orElseThrow();
    assertThat(fork.baseline()).isNotEqualTo(first.baseline());
    assertThat(fork.update()).contains(TIP, PIN, "R100 Old.java -> New.java", "D Gone.java")
        .doesNotContain("Kept.java");
    assertThat(contexts.fork(board, chat.toBuilder().thread(Optional.of(
        new HarnessThread(UUID.randomUUID(), false))).build(), Optional.of(TIP))).isEmpty();
    assertThat(contexts.fork(board.toBuilder().id("other").build(), chat, Optional.of(TIP)))
        .isEmpty();
    assertThat(contexts.fork(board, chat, Optional.of(PIN))).isEmpty();
  }

  @Test
  void changesInvalidateBothSlotsAndOffSkipsPreparation() throws IOException {
    contexts.refresh(board);
    when(settings.context(board)).thenReturn(new ContextSettingsDbo("repo", Detail.FILES, 2000));
    assertThat(contexts.fork(board, chat, Optional.of(TIP))).isEmpty();
    contexts.refresh(board);
    assertThat(maps.getLast()).contains("Kept.java").doesNotContain("calls");
    when(settings.context(board)).thenReturn(new ContextSettingsDbo("repo", Detail.OFF, 2000));
    contexts.refresh(board);
    assertThat(contexts.fork(board, chat, Optional.of(TIP))).isEmpty();
    verify(harness, times(4)).warm(any(), anyString());
  }

  @Test
  void unavailableGraphAndBudgetBoundaries() throws IOException {
    when(memory.calls(board, TIP)).thenThrow(new IOException());
    when(settings.context(board)).thenReturn(new ContextSettingsDbo("repo", Detail.MAXIMUM, 500));
    contexts.refresh(board);
    assertThat(maps.getFirst()).contains("Kept.java").doesNotContain("calls");
    assertThat(contexts.fork(board, chat, Optional.of(TIP))).isPresent();
    when(trees.changes(source, source, TIP, TIP)).thenReturn(List.of(
        new Change("A", "x".repeat(300), "")));
    assertThat(contexts.fork(board, chat, Optional.of(TIP))).isEmpty();
    when(settings.context(board)).thenReturn(
        new ContextSettingsDbo("repo", Detail.FILES, Integer.MAX_VALUE));
    contexts.refresh(board);
    assertThat(contexts.fork(board, chat.toBuilder().prompt("x".repeat(96000)).build(),
        Optional.of(TIP))).isEmpty();
  }
}
