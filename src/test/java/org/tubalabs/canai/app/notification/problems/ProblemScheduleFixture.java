package org.tubalabs.canai.app.notification.problems;

import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import java.io.IOException;
import java.time.Clock;
import java.time.Instant;
import java.util.List;
import java.util.Queue;
import java.util.concurrent.ConcurrentLinkedQueue;
import org.tubalabs.canai.app.board.data.BoardReadiness;
import org.tubalabs.canai.app.board.data.BoardTicketProblems;
import org.tubalabs.canai.app.board.registration.BoardBaseDbo;
import org.tubalabs.canai.app.board.registration.BoardBaseService;
import org.tubalabs.canai.app.notification.delivery.NotificationProblems;
import org.tubalabs.canai.app.notification.delivery.NotificationQueue;
import org.tubalabs.canai.app.notification.settings.NotificationSettings;
import org.tubalabs.canai.app.restart.RestartAdmission;
import org.tubalabs.canai.app.settings.BoardMcpInstallation.Status;
import org.tubalabs.canai.app.settings.BoardMcpStatus;
import org.tubalabs.canai.app.settings.BoardSettingsManager;
import org.tubalabs.canai.board.CacheLifetimesDbo;
import org.tubalabs.canai.integration.git.GitMcpInstallation.Result;
import org.tubalabs.canai.integration.git.GitMcpInstallation.State;

public final class ProblemScheduleFixture {
  private final Clock clock = mock(Clock.class);
  private final Queue<Runnable> jobs = new ConcurrentLinkedQueue<>();
  private final ProblemSchedule schedule;
  private final BoardProblemCache cache;

  public ProblemScheduleFixture(BoardBaseDbo board, BoardTicketProblems tickets, int seconds)
      throws IOException {
    final BoardBaseService boards = mock(BoardBaseService.class);
    when(boards.list()).thenReturn(List.of(board));
    final BoardSettingsManager settings = mock(BoardSettingsManager.class);
    when(settings.cacheLifetimes(board)).thenReturn(CacheLifetimesDbo.builder()
        .problems(seconds).build());
    final BoardReadiness branches = mock(BoardReadiness.class);
    when(branches.checked(board)).thenReturn(true);
    final BoardMcpStatus mcp = mock(BoardMcpStatus.class);
    when(mcp.cached(board)).thenReturn(new Status("test", new Result("", State.CURRENT, "")));
    cache = new BoardProblemCache(new BoardProblemSource(tickets, branches, mcp), clock);
    final ProblemWatchRepository watches = mock(ProblemWatchRepository.class);
    final BoardProblemAlerts alerts = new BoardProblemAlerts(mock(NotificationSettings.class),
        cache, watches, mock(NotificationQueue.class));
    schedule = new ProblemSchedule(boards, alerts, watches, mock(NotificationProblems.class),
        new RestartAdmission(), settings, cache, clock, jobs::add);
  }

  public BoardProblemCache cache() {
    return cache;
  }

  public void tick(int seconds) {
    when(clock.instant()).thenReturn(Instant.EPOCH.plusSeconds(seconds));
    schedule.poll();
    while (!jobs.isEmpty()) {
      jobs.remove().run();
    }
  }
}
