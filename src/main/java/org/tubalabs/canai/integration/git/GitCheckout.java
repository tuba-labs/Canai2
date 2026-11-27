package org.tubalabs.canai.integration.git;

import java.nio.file.Path;
import java.util.Optional;
import org.tubalabs.canai.integration.github.GitHubInstallationToken;
import org.tubalabs.canai.integration.github.GitHubRepository;

public interface GitCheckout {
  void cloneRepository(String url, Optional<Path> sshKey, Path destination);

  void cloneRepository(GitHubRepository repository, GitHubInstallationToken token,
      Path destination);
}
