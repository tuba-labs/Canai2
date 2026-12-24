package org.tubalabs.canai.integration.git;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.Mockito.verify;

import java.io.IOException;
import java.nio.file.Path;
import java.util.Optional;
import org.junit.jupiter.api.Test;
import org.tubalabs.canai.integration.git.GitTicketWorkspace.Checkout;

class OfflineGitTest {
  private final Path board = Path.of("source");
  private final GitRemote remote = new GitRemote("fixture", Optional.empty(), Optional.empty());
  private final OfflineGit git = new OfflineGit();
  private final String base = git.commit();
  private final MergeRefs refs = new MergeRefs("canai/ticket", git.commit(base), "test", base,
      Optional.empty());

  @Test
  void changedTestingTipPreventsPush() {
    git.branch("test", base);
    PublicationContract.changedTip(git.merges, git.branches, board, remote, refs,
        () -> git.branch("test", refs.source()));
    assertThat(git.pushes()).isZero();
    verify(git.branches).refresh(board, remote, "test");
  }

  @Test
  void rejectedAndUnconfirmedPushesHaveDifferentRecoveryEvidence() {
    git.branch("test", base);
    final String head = git.merges.integrated(board, refs);
    git.nextPush(OfflineGit.Push.REJECT);
    assertThat(assertThrows(GitOperationException.class,
        () -> git.merges.publish(board, remote, refs, head)).failure())
        .isEqualTo(GitFailure.PUSH_FAILED);
    assertThat(git.merges.fetch(board, remote, "test")).isEqualTo(base);
    git.nextPush(OfflineGit.Push.LOSE_ACK);
    final GitOperationException unknown = assertThrows(GitOperationException.class,
        () -> git.merges.publish(board, remote, refs, head));
    assertThat(unknown.failure()).isEqualTo(GitFailure.PUBLICATION_UNCONFIRMED);
    assertThat(unknown.confirmedTargetChange(base, head)).isFalse();
    final String descendant = git.commit(head);
    git.branch("test", descendant);
    git.merges.confirm(board, remote, refs, head);
    git.merges.publish(board, remote, refs, head);
    assertThat(git.pushes()).isEqualTo(2);
    assertThat(git.merges.fetch(board, remote, "test")).isEqualTo(descendant);
  }

  @Test
  void reworkPinsTheConflictingTargetThroughResolution() {
    final Path path = Path.of("workspace");
    final Checkout start = git.workspace.open(board, path, "ticket", base, true);
    git.edit(start);
    final String head = git.workspace.publish(board, start, "Implement");
    final String target = git.commit(base);
    final Checkout resumed = git.workspace.open(board, path, "ticket", target, false);
    assertThat(resumed.base()).isEqualTo(base);
    final MergeRefs previous = new MergeRefs("ticket", head, "test", target, Optional.empty());
    git.conflictOnRework();
    final Checkout merge = git.workspace.rework(board, resumed, previous, target);
    assertThat(git.merges.hasConflicts(path)).isTrue();
    assertThat(git.workspace.pending(path)).contains(target);
    assertThatThrownBy(() -> git.workspace.publish(board, merge, "Premature"))
        .isInstanceOf(GitOperationException.class);
    git.edit(merge);
    final String resolved = git.workspace.publish(board, merge, "Resolve");
    assertThat(git.workspace.pending(path)).isEmpty();
    assertThat(git.merges.includes(board, resolved, target)).isTrue();
    assertThat(git.merges.includes(board, resolved, head)).isTrue();
  }

  @Test
  void remoteStateIsLocalAndUnscriptedWorkFailsLoudly() {
    final OfflineGit other = new OfflineGit();
    git.offline(true);
    other.missing("test");
    assertThat(other.branches.refresh(board, remote, "test").testing()).isEmpty();
    assertThatThrownBy(() -> git.merges.fetch(board, remote, "test"))
        .isInstanceOf(GitCheckoutException.class);
    assertThatThrownBy(() -> other.merges.tag(board, remote, refs))
        .isInstanceOf(AssertionError.class).hasMessageContaining("GitMerges.tag");
    assertThatThrownBy(() -> other.merges.fetch(board, remote, "main"))
        .isInstanceOf(AssertionError.class).hasMessageContaining("main");
  }

  @Test
  void boardHistoryReconcilesThenRefusesConcurrentChanges() throws IOException {
    final OfflineBoardHistory data = new OfflineBoardHistory();
    final String head = data.localChange();
    data.loseNextAcknowledgement();
    assertThatThrownBy(() -> data.history.synchronize(board, remote, head))
        .hasMessageContaining("unconfirmed");
    assertThat(data.history.synchronize(board, remote, head)).isEmpty();
    final String incoming = data.remoteChange();
    assertThat(data.history.synchronize(board, remote, head)).contains(incoming);
    data.history.advance(board, head, incoming);
    assertThat(data.history.checkpoint(board, remote.url())).isEqualTo(incoming);
    data.remoteChange();
    final String divergent = data.localChange();
    assertThatThrownBy(() -> data.history.synchronize(board, remote, divergent))
        .hasMessageContaining("diverged");
  }
}
