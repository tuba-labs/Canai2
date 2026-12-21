package org.tubalabs.canai.integration.git;

import java.nio.file.Path;
import java.util.Optional;
import org.tubalabs.canai.integration.github.GitHubInstallationToken;
import org.tubalabs.canai.integration.github.GitHubRepository;
import org.tubalabs.canai.tools.ProgressReporter;

public interface GitCheckout {
  void createBoard(Path source, Path destination, GitRemote remote, ProgressReporter progress);

  void verifyBoard(Path directory, String url);

  void cloneRepository(String url, Optional<Path> sshKey, Path destination,
      ProgressReporter progress);

  void cloneRepository(GitHubRepository repository, GitHubInstallationToken token,
      Path destination, ProgressReporter progress);

  Optional<String> remoteBranchHead(String url, Optional<Path> sshKey, String branch);

  Optional<String> remoteBranchHead(GitHubRepository repository, GitHubInstallationToken token,
      String branch);
}
