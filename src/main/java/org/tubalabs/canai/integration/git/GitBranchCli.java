package org.tubalabs.canai.integration.git;

import java.nio.file.Path;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import org.springframework.stereotype.Component;

@Component
final class GitBranchCli implements GitBranchSync {
  @Override
  public Heads refresh(Path board, GitRemote remote, String testing, String deployment) {
    if (!GitRefNames.validBranch(testing) || !GitRefNames.validBranch(deployment)
        || testing.equals(deployment)) {
      throw new GitCheckoutException("Choose distinct testing and deployment branches.");
    }
    final GitPublication git = new GitPublication(board, remote);
    final String test = "refs/heads/" + testing;
    final String deploy = "refs/heads/" + deployment;
    final Map<String, String> refs = git.read(Set.of(test, deploy));
    final Optional<String> testingHead = Optional.ofNullable(refs.get(test));
    final Optional<String> deploymentHead = Optional.ofNullable(refs.get(deploy));
    if (testingHead.isEmpty() || deploymentHead.isEmpty()) {
      return new Heads(testingHead, deploymentHead);
    }
    synchronized (GitTestingCheckout.lock(board)) {
      return new Heads(Optional.of(git.fetch(testing)), deploymentHead);
    }
  }
}
