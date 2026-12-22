package org.tubalabs.canai.integration.git;

import java.nio.file.Path;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import org.springframework.stereotype.Component;

@Component
final class GitBranchCli implements GitBranchSync {
  @Override
  public Heads refresh(Path board, GitRemote remote, String testing) {
    if (!GitRefNames.validBranch(testing)) {
      throw new GitCheckoutException("Choose a valid testing branch.");
    }
    final GitPublication git = new GitPublication(board, remote);
    final String test = "refs/heads/" + testing;
    final Map<String, String> refs = git.read(Set.of(test));
    final Optional<String> testingHead = Optional.ofNullable(refs.get(test));
    if (testingHead.isEmpty()) {
      return new Heads(testingHead);
    }
    synchronized (GitTestingCheckout.lock(board)) {
      return new Heads(Optional.of(git.fetch(testing)));
    }
  }
}
