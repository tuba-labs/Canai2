package org.tubalabs.canai.app.settings;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.io.IOException;
import java.time.Clock;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.tubalabs.canai.app.board.registration.BoardBaseDbo;
import org.tubalabs.canai.app.board.registration.BoardBaseService;
import org.tubalabs.canai.app.settings.BoardSkills.Library;
import org.tubalabs.canai.board.BoardBranches;
import org.tubalabs.canai.board.CacheLifetimesDbo;
import org.tubalabs.canai.integration.git.GitCheckoutException;
import org.tubalabs.canai.integration.git.GitSkills;
import org.tubalabs.canai.integration.git.GitSkills.Snapshot;

class BoardSkillsTest {
  private static final BoardBaseDbo BOARD = new BoardBaseDbo("team", "Team", "remote", null);
  private final Clock clock = mock(Clock.class);
  private final BoardBaseService boards = mock(BoardBaseService.class);
  private final BoardSettingsManager settings = mock(BoardSettingsManager.class);
  private final GitSkills git = mock(GitSkills.class);
  private final SkillLibraryCache cache = new SkillLibraryCache(clock);
  private final BoardSkills skills = new BoardSkills(boards, settings, git, cache);

  @BeforeEach
  void setup() throws IOException {
    when(clock.instant()).thenReturn(Instant.EPOCH);
    when(settings.branchLock(any())).thenReturn(new Object());
    when(settings.loadBranches(any())).thenReturn(new BoardBranches(Optional.of("test")));
    when(settings.cacheLifetimes()).thenReturn(CacheLifetimesDbo.DEFAULTS);
    when(git.read(any())).thenReturn(snapshot("a"), snapshot("b"), snapshot("c"),
        snapshot("d"), snapshot("e"));
  }

  @Test
  void repeatedVisitsSkipAuthorizationAndGitUntilTheCurrentLifetimeExpires() throws IOException {
    final BoardBaseDbo other = BOARD.toBuilder().id("second").build();
    final Library first = skills.open(BOARD, false);
    final Library second = skills.open(other, false);
    when(clock.instant()).thenReturn(Instant.EPOCH.plusSeconds(15));
    assertThat(skills.open(BOARD, false)).isSameAs(first);
    assertThat(skills.open(other, false)).isSameAs(second);
    verify(boards).remote(BOARD);
    verify(git, times(2)).read(any());
    when(settings.cacheLifetimes()).thenReturn(CacheLifetimesDbo.builder().skills(15).build());
    assertThat(skills.open(BOARD, false).catalog().revision()).isEqualTo("c");
    assertThat(skills.open(other, false)).isNotSameAs(second);
    assertThat(skills.open(BOARD, true).catalog().revision()).isEqualTo("e");
    assertThat(skills.open(BOARD, false).catalog().revision()).isEqualTo("e");
    verify(git, times(5)).read(any());
  }

  @Test
  void scopesLibrariesToRegistrationAndBranchAndClearsOnHandover() throws IOException {
    final Library first = skills.open(BOARD, false);
    final BoardBaseDbo other = BOARD.toBuilder().id("other").build();
    assertThat(skills.open(other, false).catalog().revision()).isEqualTo("b");
    assertThat(skills.open(BOARD, false)).isSameAs(first);
    final BoardBaseDbo changed = BOARD.toBuilder().gitPath("replacement").build();
    assertThat(skills.open(changed, false).catalog().revision()).isEqualTo("c");
    when(settings.loadBranches(changed)).thenReturn(new BoardBranches(Optional.of("next")));
    assertThat(skills.open(changed, false).branch()).isEqualTo("next");
    cache.clear();
    skills.open(changed, false);
    verify(git, times(5)).read(any());
  }

  @Test
  void emptyingOneLibraryDefersGitUntilTheNextVisit() throws IOException {
    final BoardBaseDbo other = BOARD.toBuilder().id("other").build();
    final Library first = skills.open(BOARD, false);
    final Library second = skills.open(other, false);
    skills.invalidate(BOARD);
    assertThat(skills.open(other, false)).isSameAs(second);
    verify(git, times(2)).read(any());
    assertThat(skills.open(BOARD, false)).isNotSameAs(first);
    assertThat(skills.open(other, false)).isSameAs(second);
    skills.open(BOARD, true);
    assertThat(skills.open(other, false)).isSameAs(second);
    verify(git, times(4)).read(any());
  }

  @Test
  void failedRefreshCannotLeaveAnOldLibraryInUse() throws IOException {
    when(git.read(any())).thenReturn(snapshot("a")).thenThrow(new GitCheckoutException("offline"))
        .thenReturn(snapshot("b"));
    skills.open(BOARD, false);
    assertThatThrownBy(() -> skills.open(BOARD, true)).isInstanceOf(GitCheckoutException.class);
    assertThat(skills.open(BOARD, false).catalog().revision()).isEqualTo("b");
  }

  private Snapshot snapshot(String revision) {
    return new Snapshot(revision, Set.of(), Map.of(), List.of());
  }
}
