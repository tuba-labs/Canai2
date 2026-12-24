package org.tubalabs.canai.http.mcp;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import io.modelcontextprotocol.spec.McpSchema.CallToolResult;
import io.modelcontextprotocol.spec.McpSchema.TextContent;
import java.io.IOException;
import java.util.List;
import java.util.Map;
import java.util.NoSuchElementException;
import java.util.Optional;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.tubalabs.canai.app.board.data.BoardTicketManager;
import org.tubalabs.canai.app.board.data.BoardTicketProblems;
import org.tubalabs.canai.app.board.registration.BoardBaseDbo;
import org.tubalabs.canai.app.notification.problems.ProblemScheduleFixture;
import org.tubalabs.canai.app.ticket.execution.DependencyGate;
import org.tubalabs.canai.app.ticket.execution.TicketProgress;
import org.tubalabs.canai.board.memories.MemoryService;
import org.tubalabs.canai.board.ticket.TicketId;
import org.tubalabs.canai.board.ticket.TicketType;
import org.tubalabs.canai.board.ticket.persistence.TicketGitRepoStorage;
import org.tubalabs.canai.board.ticket.persistence.TicketRepositoryFixture;
import org.tubalabs.canai.problems.Problem;
import org.tubalabs.canai.problems.ProblemLevel;

@Tag("automated-integration")
@Timeout(15)
class BoardProblemLookupTest extends TicketRepositoryFixture {
  private static final BoardBaseDbo BOARD = new BoardBaseDbo("team", "Team", "local", null);
  private final BoardTicketProblems tickets = mock(BoardTicketProblems.class);
  private final BoardTicketManager boards = mock(BoardTicketManager.class);
  private ProblemScheduleFixture schedule;
  private BoardStatusTools tools;

  @BeforeEach
  void prepare() throws IOException {
    when(boards.display(BOARD)).thenAnswer(call -> store.display());
    when(tickets.historyChecked(BOARD)).thenReturn(true);
    schedule = new ProblemScheduleFixture(BOARD, tickets, 600, checkout);
    tools = new BoardStatusTools(boards, mock(DependencyGate.class), Optional.empty(),
        mock(TicketProgress.class), schedule.cache());
  }

  @Test
  void discoversAndClearsMissingReferencesWithoutSubscribersOrLookupTriggers() throws IOException {
    final MemoryService catalog = MemoryService.open(checkout);
    final TicketId id = create().id();
    when(tickets.forBoard(BOARD)).thenAnswer(call -> store.unresolvedMemories(catalog));
    schedule.check();
    store.categories().add(id, "Private category", "System");
    schedule.tick(599);
    verify(tickets).forBoard(BOARD);
    schedule.tick(600);
    verify(tickets, times(2)).forBoard(BOARD);
    assertThat(page(0)).contains(id.value(), "Missing knowledge reference")
        .doesNotContain("Private category");
    store.categories().remove(id, "Private category");
    schedule.tick(1199);
    assertThat(page(0)).contains(id.value());
    schedule.tick(1200);
    assertThat(page(0)).contains("\"items\":[]");
    verify(tickets, times(3)).forBoard(BOARD);
  }

  @Test
  void emptyingProblemsDiscardsAnInFlightResultAndWaitsForTheInterval() throws IOException {
    when(tickets.forBoard(BOARD)).thenAnswer(call -> {
      schedule.cache().invalidate(BOARD);
      return List.of(issue("board-history"));
    }).thenReturn(List.of());
    schedule.check();
    assertThat(lookup(0).content()).containsExactly(new TextContent("UNAVAILABLE"));
    schedule.tick(1);
    assertThat(lookup(0).content()).containsExactly(new TextContent("UNAVAILABLE"));
    schedule.tick(600);
    assertThat(page(0)).contains("\"items\":[]");
    verify(tickets, times(2)).forBoard(BOARD);
  }

  @Test
  void servesOnlyCompletedChecksWhileASecondScanIsPaused() throws Exception {
    final CountDownLatch started = new CountDownLatch(1);
    final CountDownLatch resume = new CountDownLatch(1);
    when(tickets.forBoard(BOARD)).thenReturn(List.of(issue("board-history"))).thenAnswer(call -> {
      started.countDown();
      assertThat(resume.await(5, TimeUnit.SECONDS)).isTrue();
      return List.of();
    });
    final CallToolResult cold = lookup(0);
    assertThat(cold.isError()).isTrue();
    assertThat(cold.content()).containsExactly(new TextContent("UNAVAILABLE"));
    verifyNoInteractions(boards, tickets);
    schedule.check();
    try (final ExecutorService workers = Executors.newVirtualThreadPerTaskExecutor()) {
      final Future<?> refresh = workers.submit(() -> schedule.tick(600));
      try {
        assertThat(started.await(5, TimeUnit.SECONDS)).isTrue();
        schedule.tick(601);
        assertThat(workers.submit(() -> page(0)).get(2, TimeUnit.SECONDS))
            .contains("Board history");
        assertThat(refresh.isDone()).isFalse();
      } finally {
        resume.countDown();
      }
      refresh.get();
    }
    assertThat(page(0)).contains("\"items\":[]");
    verify(tickets, times(2)).forBoard(BOARD);
  }

  @Test
  void filtersEachPageAgainstCurrentAccessWithoutAnotherScan() throws IOException {
    final TicketId first = create().id();
    final TicketId hidden = create().id();
    final TicketId missing = new TicketId("CA-261128-ABC234");
    when(tickets.forBoard(BOARD)).thenReturn(List.of(issue("tickets/" + missing),
        issue(hidden + "/category/private"), issue("tickets/" + first + "/private"),
        issue("notifications/private"), issue("board-history")));
    schedule.check();
    assertThat(page(0)).contains(hidden.value());
    final TicketGitRepoStorage display = mock(TicketGitRepoStorage.class);
    when(display.metadata(hidden)).thenReturn(store.metadata(hidden).toBuilder()
        .type(TicketType.YOLO).build());
    when(display.metadata(missing)).thenThrow(new NoSuchElementException());
    when(display.metadata(first)).thenReturn(store.metadata(first));
    when(boards.display(BOARD)).thenReturn(display);
    assertThat(page(0)).contains(first.value(), "\"nextOffset\":1")
        .doesNotContain(hidden.value(), missing.value(), "private");
    assertThat(page(1)).contains("Board history", "\"nextOffset\":null")
        .doesNotContain(first.value(), hidden.value(), missing.value(), "private");
    verify(tickets).forBoard(BOARD);
  }

  @Test
  void failedChecksStayDistinctFromCleanResults() throws IOException {
    when(tickets.forBoard(BOARD)).thenThrow(new IOException("private"));
    schedule.check();
    assertThat(page(0)).contains("Cannot read tickets").doesNotContain("private");
    assertThat(page(1)).contains("Current status unavailable", "TICKETS");
  }

  private Problem issue(String key) {
    return new Problem(key, "private diagnostics", ProblemLevel.WARN);
  }

  private String page(int offset) {
    final CallToolResult result = lookup(offset);
    assertThat(result.isError()).isNotEqualTo(true);
    return ((TextContent) result.content().getFirst()).text();
  }

  private CallToolResult lookup(int offset) {
    return tools.call(BOARD, "get_board_problems", Map.of("limit", 1, "offset", offset));
  }
}
