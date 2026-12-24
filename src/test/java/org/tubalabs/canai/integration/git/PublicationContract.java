package org.tubalabs.canai.integration.git;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertThrows;

import java.nio.file.Path;

final class PublicationContract {
  private PublicationContract() {
  }

  static void changedTip(GitMerges git, GitBranchSync sync, Path board, GitRemote remote,
      MergeRefs refs, Runnable advanceToSource) {
    assertThat(sync.refresh(board, remote, refs.targetBranch()).testing()).contains(refs.target());
    final String result = git.integrated(board, refs);
    assertThat(git.includes(board, result, refs.source())).isTrue();
    assertThat(git.testing(board, result, refs.target(), result))
        .isEqualTo(GitMerges.Membership.RETAINED);
    advanceToSource.run();
    final GitOperationException failure = assertThrows(GitOperationException.class,
        () -> git.publish(board, remote, refs, result));
    assertThat(failure.confirmedTargetChange(refs.target(), result)).isTrue();
    assertThat(failure.observedRevision()).contains(refs.source());
    assertThat(git.fetch(board, remote, refs.targetBranch())).isEqualTo(refs.source());
  }
}
