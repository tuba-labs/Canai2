package org.tubalabs.canai.http;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import java.io.IOException;
import java.util.Arrays;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.ui.ExtendedModelMap;
import org.springframework.web.servlet.ModelAndView;
import org.tubalabs.canai.app.board.activity.BoardActivity;
import org.tubalabs.canai.app.board.data.BoardDisplayRefresh;
import org.tubalabs.canai.app.board.data.BoardMemoryManager;
import org.tubalabs.canai.app.board.data.BoardReadiness;
import org.tubalabs.canai.app.board.data.BoardTicketManager;
import org.tubalabs.canai.app.board.data.ManualTestHookCoverage;
import org.tubalabs.canai.app.board.data.TicketTemplates;
import org.tubalabs.canai.app.board.registration.BoardBaseDbo;
import org.tubalabs.canai.app.board.registration.BoardBaseService;
import org.tubalabs.canai.app.deployment.TestDeployment;
import org.tubalabs.canai.app.investigation.InvestigationManager;
import org.tubalabs.canai.app.restart.RestartAdmission;
import org.tubalabs.canai.app.settings.BoardSettingsManager;
import org.tubalabs.canai.app.settings.ModelPricingService;
import org.tubalabs.canai.app.settings.appearance.BoardAppearanceDbo;
import org.tubalabs.canai.app.settings.appearance.BoardAppearanceService;
import org.tubalabs.canai.app.startup.StartupChecks;
import org.tubalabs.canai.app.ticket.execution.DependencyGate;
import org.tubalabs.canai.app.ticket.execution.TicketPauses;
import org.tubalabs.canai.app.ticket.execution.TicketProgress;
import org.tubalabs.canai.board.memories.MemorySuggestionService;
import org.tubalabs.canai.board.memories.MemorySuggestionService.ReviewCounts;
import org.tubalabs.canai.board.ticket.actions.TicketActionManager;
import org.tubalabs.canai.board.ticket.persistence.TicketGitRepoStorage;

/** Time the board controller and session revision comparison with unrelated services stubbed. */
final class BoardPollMeasurement {
  private final BoardController controller;
  private final MockHttpSession session = new MockHttpSession();
  private final MockHttpServletRequest request = new MockHttpServletRequest();
  private final BoardPoll poll = new BoardPoll();

  BoardPollMeasurement(TicketGitRepoStorage store, BoardCardCache cards) throws IOException {
    final BoardBaseDbo board = new BoardBaseDbo("demo", "Demo", "example", "key");
    final BoardBaseService boards = mock(BoardBaseService.class);
    final BoardTicketManager manager = mock(BoardTicketManager.class);
    final StartupChecks startup = mock(StartupChecks.class);
    when(startup.ready()).thenReturn(true);
    when(boards.find("demo")).thenReturn(Optional.of(board));
    when(manager.display(board)).thenAnswer(ignored -> store.display());
    final BoardMemoryManager memories = mock(BoardMemoryManager.class);
    final MemorySuggestionService reviews = mock(MemorySuggestionService.class);
    when(memories.suggestionsForBoard(board)).thenReturn(reviews);
    when(reviews.reviewCounts()).thenReturn(new ReviewCounts(0, Map.of()));
    final InvestigationManager chats = mock(InvestigationManager.class);
    final ManualTestHookCoverage hooks = mock(ManualTestHookCoverage.class);
    when(hooks.display(board, Optional.empty()))
        .thenReturn(new ManualTestHookCoverage.Display(false, Map.of()));
    final BoardAppearanceService appearance = mock(BoardAppearanceService.class);
    when(appearance.display(board)).thenReturn(BoardAppearanceDbo.DEFAULT);
    final BoardActivity activity = new BoardActivity();
    final BoardOverviewCache overviews = new BoardOverviewCache(boards, activity,
        mock(BoardReadiness.class),
        mock(BoardSettingsManager.class), chats, mock(PromptUpdateNotices.class),
        new RestartAdmission(), mock(ModelPricingService.class), appearance);
    controller = new BoardController(boards, manager, memories, startup,
        mock(TicketActionManager.class), overviews,
        new BoardOpens(activity, mock(BoardDisplayRefresh.class), overviews),
        mock(TicketProgress.class), new TicketPauses(),
        mock(DependencyGate.class), hooks, mock(TestDeployment.class), Optional.empty(),
        cards, chats, mock(TicketTemplates.class));
    request.setMethod("GET");
    final ModelAndView page = page();
    poll.prepare(request, new MockHttpServletResponse(), page);
    request.addHeader("X-Canai-Board-Revision", page.getModel().get("boardRevision"));
  }

  private ModelAndView page() throws IOException {
    final ExtendedModelMap model = new ExtendedModelMap();
    return new ModelAndView(controller.board("demo", session, model,
        Optional.empty(), request, new MockHttpServletResponse()), model);
  }

  void during(String label, Runnable operation) throws Exception {
    try (final ExecutorService pool = Executors.newVirtualThreadPerTaskExecutor()) {
      final long start = System.nanoTime();
      final Future<?> task = pool.submit(operation);
      int requests = 0;
      long longest = 0;
      do {
        longest = Math.max(longest, unchanged());
        requests++;
        try {
          task.get(1, TimeUnit.SECONDS);
          break;
        } catch (final TimeoutException ongoing) {
          // Keep exercising the same session throughout the operation.
        }
      } while (true);
      System.out.printf("%s ms %d, %d polls, longest us %d%n", label,
          (System.nanoTime() - start) / 1000000, requests, longest / 1000);
      assertThat(longest).isLessThan(TimeUnit.MILLISECONDS.toNanos(4500));
    }
  }

  private long unchanged() throws IOException {
    final MockHttpServletResponse response = new MockHttpServletResponse();
    final long start = System.nanoTime();
    poll.prepare(request, response, page());
    final long elapsed = System.nanoTime() - start;
    assertThat(response.getStatus()).isEqualTo(204);
    return elapsed;
  }

  void measure() throws IOException {
    final long[] polls = new long[200];
    for (int i = 0; i < polls.length; i++) {
      polls[i] = unchanged();
    }
    Arrays.sort(polls);
    System.out.printf("Warm polls us median %d p95 %d%n", polls[99] / 1000, polls[189] / 1000);
  }
}
