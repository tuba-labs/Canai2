package org.tubalabs.canai.app.settings;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.io.IOException;
import java.time.Clock;
import java.time.Instant;
import java.util.Optional;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.tubalabs.canai.app.board.registration.BoardBaseDbo;
import org.tubalabs.canai.app.jobs.JobHistory;
import org.tubalabs.canai.app.settings.BoardMcpInstallation.Status;
import org.tubalabs.canai.board.BoardBranches;
import org.tubalabs.canai.board.CacheLifetimesDbo;
import org.tubalabs.canai.integration.git.GitMcpInstallation.Result;
import org.tubalabs.canai.integration.git.GitMcpInstallation.State;

class BoardMcpStatusTest {
  private static final BoardBaseDbo BOARD = new BoardBaseDbo("team", "Team", "remote", null);
  private static final Status MISSING = new Status("test",
      new Result("a", State.MISSING, ""));
  private static final Status CURRENT = new Status("test",
      new Result("b", State.CURRENT, ""));
  private final Clock clock = mock(Clock.class);
  private final BoardMcpInstallation installation = mock(BoardMcpInstallation.class);
  private final BoardSettingsManager settings = mock(BoardSettingsManager.class);
  private final BoardMcpStatus status = new BoardMcpStatus(installation, settings,
      clock, new JobHistory());

  @BeforeEach
  void defaults() {
    when(settings.cacheLifetimes(BOARD)).thenReturn(CacheLifetimesDbo.DEFAULTS);
  }

  @Test
  void reusesInspectionsUntilExpiryOrBranchChangeAndRefreshesAfterInstall() throws IOException {
    when(clock.instant()).thenReturn(Instant.EPOCH);
    when(settings.loadBranches(BOARD)).thenReturn(branches("test"));
    final Status error = new Status("test", Result.attention("", "Retry"));
    final Status changed = new Status("next", new Result("c", State.MISSING, ""));
    when(installation.inspect(BOARD)).thenReturn(error, MISSING, changed);
    assertThat(status.cached(BOARD)).isEqualTo(error);
    when(clock.instant()).thenReturn(Instant.EPOCH.plusSeconds(3599));
    assertThat(status.cached(BOARD)).isEqualTo(error);
    when(clock.instant()).thenReturn(Instant.EPOCH.plusSeconds(3600));
    assertThat(status.cached(BOARD)).isEqualTo(MISSING);
    when(installation.install(BOARD, "test", "a")).thenReturn(CURRENT);
    assertThat(status.install(BOARD, "test", "a")).isEqualTo(CURRENT);
    assertThat(status.cached(BOARD)).isEqualTo(CURRENT);
    when(settings.loadBranches(BOARD)).thenReturn(branches("next"));
    assertThat(status.cached(BOARD)).isEqualTo(changed);
    verify(installation, times(3)).inspect(BOARD);
  }

  @Test
  void manualExpiryForcesTheNextPassiveInspection() throws IOException {
    when(clock.instant()).thenReturn(Instant.EPOCH);
    when(settings.loadBranches(BOARD)).thenReturn(branches("test"));
    when(installation.inspect(BOARD)).thenReturn(MISSING, CURRENT);
    assertThat(status.cached(BOARD)).isEqualTo(MISSING);
    status.invalidate(BOARD);
    assertThat(status.cached(BOARD)).isEqualTo(CURRENT);
    assertThat(status.cached(BOARD)).isEqualTo(CURRENT);
    verify(installation, times(2)).inspect(BOARD);
  }

  @Test
  void shortenedLifetimeTakesEffectOnTheNextPassiveCheck() throws IOException {
    when(clock.instant()).thenReturn(Instant.EPOCH);
    when(settings.loadBranches(BOARD)).thenReturn(branches("test"));
    when(installation.inspect(BOARD)).thenReturn(MISSING, CURRENT);
    assertThat(status.cached(BOARD)).isEqualTo(MISSING);
    when(clock.instant()).thenReturn(Instant.EPOCH.plusSeconds(15));
    when(settings.cacheLifetimes(BOARD)).thenReturn(CacheLifetimesDbo.builder().backgroundStatus(15).build());
    assertThat(status.cached(BOARD)).isEqualTo(CURRENT);
  }

  @Test
  void rechecksAfterARejectedSubmissionAndExplicitInspection() throws IOException {
    when(clock.instant()).thenReturn(Instant.EPOCH);
    when(settings.loadBranches(BOARD)).thenReturn(branches("test"));
    when(installation.inspect(BOARD)).thenReturn(CURRENT, MISSING, CURRENT);
    when(installation.install(BOARD, "old", "a"))
        .thenReturn(new Status("test", Result.attention("", "Branches changed")));
    assertThat(status.cached(BOARD)).isEqualTo(CURRENT);
    status.install(BOARD, "old", "a");
    assertThat(status.cached(BOARD)).isEqualTo(MISSING);
    assertThat(status.inspect(BOARD)).isEqualTo(CURRENT);
    assertThat(status.cached(BOARD)).isEqualTo(CURRENT);
    verify(installation, times(3)).inspect(BOARD);
  }

  private BoardBranches branches(String testing) {
    return new BoardBranches(Optional.of(testing));
  }
}
