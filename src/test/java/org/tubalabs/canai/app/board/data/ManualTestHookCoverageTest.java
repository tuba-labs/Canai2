package org.tubalabs.canai.app.board.data;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.AdditionalAnswers.delegatesTo;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import com.google.common.jimfs.Configuration;
import com.google.common.jimfs.Jimfs;
import java.io.IOException;
import java.nio.file.FileSystem;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Map;
import java.util.Optional;
import org.junit.jupiter.api.AutoClose;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.tubalabs.canai.app.board.registration.BoardBaseDbo;
import org.tubalabs.canai.app.board.registration.BoardBaseService;
import org.tubalabs.canai.app.deployment.DeploymentLauncher;
import org.tubalabs.canai.app.settings.BoardHookSettings;
import org.tubalabs.canai.app.settings.BoardSettingsManager;
import org.tubalabs.canai.app.settings.ManualTestHookSuccessDbo;
import org.tubalabs.canai.app.settings.ManualTestHookSuccesses;
import org.tubalabs.canai.board.BoardBranches;
import org.tubalabs.canai.board.hooks.BoardHookSettingsDbo;
import org.tubalabs.canai.board.ticket.TicketDbo;
import org.tubalabs.canai.board.ticket.boardstate.TicketStatus;
import org.tubalabs.canai.board.ticket.persistence.TicketRepositoryFixture;
import org.tubalabs.canai.board.ticket.work.TicketMergeDbo;
import org.tubalabs.canai.integration.git.GitCheckoutException;
import org.tubalabs.canai.integration.git.GitMerges;
import org.tubalabs.canai.integration.git.MergeRefs;
import org.tubalabs.canai.integration.git.OfflineGit;

class ManualTestHookCoverageTest extends TicketRepositoryFixture {
  private final BoardBaseDbo board = new BoardBaseDbo("demo", "Demo", "local", null);
  private final BoardBaseService boards = mock(BoardBaseService.class);
  private final BoardSettingsManager settings = mock(BoardSettingsManager.class);
  private final ManualTestHookSuccesses successes = mock(ManualTestHookSuccesses.class);
  private final OfflineGit history = new OfflineGit();
  private final GitMerges git = mock(GitMerges.class, delegatesTo(history.merges));
  private final DeploymentLauncher launcher = mock(DeploymentLauncher.class);
  private final BoardHookSettings hooks = mock(BoardHookSettings.class);
  private final ManualTestHookCoverage coverage =
      new ManualTestHookCoverage(boards, settings, successes, git, launcher, hooks,
          new org.tubalabs.canai.app.jobs.JobHistory());

  @AutoClose
  private final FileSystem files = Jimfs.newFileSystem(Configuration.unix());

  @Override
  @BeforeEach
  protected void open() throws IOException {
    checkout = Files.createDirectory(files.getPath("/board"));
    super.open();
  }

  @Test
  void managedReceiptCoversMultipleMergesButNotLaterTicketsOrQueuedHooks() throws IOException {
    final Optional<String> branch = Optional.of("test");
    final String first = history.commit();
    final String head = history.commit(first);
    final String later = history.commit(head);
    when(boards.sourceCheckoutDirectory(board)).thenReturn(checkout);
    when(settings.loadBranches(board)).thenReturn(new BoardBranches(branch));
    when(launcher.manages(board)).thenReturn(true);
    final TicketMergeDbo included = manual("test", Optional.of(first));
    final TicketMergeDbo latest = manual("test", Optional.of(head));
    final TicketMergeDbo excluded = manual("test", Optional.of(later));
    coverage.verifyForDisplay(board, store);
    verifyNoInteractions(git, successes);
    when(launcher.confirmed(board, "test")).thenReturn(Optional.of(head));
    coverage.verifyForDisplay(board, store);
    assertThat(coverage.display(board, branch).test(included)).isTrue();
    assertThat(coverage.display(board, branch).test(latest)).isTrue();
    assertThat(coverage.display(board, branch).test(excluded)).isFalse();
    verify(git).includes(checkout, head, first);
    verify(git).includes(checkout, head, head);
    verify(git).includes(checkout, head, later);
    verifyNoInteractions(successes);
  }

  @Test
  void retriesUnknownAncestryAndRequiresTheCurrentBranchAndVerifiedMerge() throws IOException {
    when(hooks.load(board)).thenReturn(new BoardHookSettingsDbo(Map.of()));
    final Path source = checkout.resolveSibling("source");
    final Optional<String> branch = Optional.of("test");
    final String commit = history.commit();
    final String head = history.commit(commit);
    when(boards.sourceCheckoutDirectory(board)).thenReturn(source);
    when(settings.loadBranches(board)).thenReturn(new BoardBranches(branch));
    when(successes.latest(board, "test")).thenReturn(
        Optional.of(new ManualTestHookSuccessDbo("test", head)));
    final TicketMergeDbo other = manual("other", Optional.of(commit));
    manual("test", Optional.empty());
    coverage.verifyForDisplay(board, store);
    verifyNoInteractions(git);

    final TicketMergeDbo current = manual("test", Optional.of(commit));
    doThrow(new GitCheckoutException("Unavailable")).doAnswer(delegatesTo(history.merges))
        .when(git).includes(source, head, commit);
    coverage.verifyForDisplay(board, store);
    assertThat(coverage.display(board, branch).test(current)).isFalse();
    coverage.verifyForDisplay(board, store);
    assertThat(coverage.display(board, branch).test(current)).isTrue();
    assertThat(coverage.display(board, branch).test(other)).isFalse();
    assertThat(coverage.display(board, Optional.of("other")).test(current)).isFalse();
    assertThat(coverage.display(board, Optional.empty()).test(current)).isFalse();
    coverage.verifyForDisplay(board, store);
    verify(git, times(2)).includes(source, head, commit);
    coverage.invalidate(board);
    assertThat(coverage.display(board, branch).test(current)).isFalse();
    coverage.verifyForDisplay(board, store);
    verify(git, times(3)).includes(source, head, commit);
    assertThat(coverage.display(board, branch).test(current)).isTrue();
    coverage.clear();
    assertThat(coverage.display(board, branch).test(current)).isFalse();
  }

  private TicketMergeDbo manual(String branch, Optional<String> verified) {
    final TicketDbo ticket = store.tickets().saveTicket(create().toBuilder()
        .status(TicketStatus.TEST).build());
    final MergeRefs refs = new MergeRefs("feature", "1".repeat(40), branch, "2".repeat(40),
        Optional.empty());
    return store.merges().create(ticket.id(), () -> new TicketMergeDbo(ticket.id(),
        TicketMergeDbo.testedKey(ticket.id(), 1), refs.source(), Optional.of(refs), verified));
  }
}
