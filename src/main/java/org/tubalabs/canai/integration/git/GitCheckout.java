package org.tubalabs.canai.integration.git;

import java.nio.file.Path;
import java.util.Optional;
import org.tubalabs.canai.integration.github.GitHubInstallationToken;
import org.tubalabs.canai.integration.github.GitHubRepository;

public interface GitCheckout {
  void createBoard(Path source, Path destination, GitRemote remote);

  void verifyBoard(Path directory, String url);

  void cloneRepository(String url, Optional<Path> sshKey, Path destination);

  void cloneRepository(GitHubRepository repository, GitHubInstallationToken token,
      Path destination);

  Optional<String> remoteBranchHead(String url, Optional<Path> sshKey, String branch);

  Optional<String> remoteBranchHead(GitHubRepository repository, GitHubInstallationToken token,
      String branch);
}
