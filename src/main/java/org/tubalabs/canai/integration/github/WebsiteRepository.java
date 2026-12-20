package org.tubalabs.canai.integration.github;

import java.util.Map;

public interface WebsiteRepository {
  /** True when a commit was added. False when the sources are already installed. */
  boolean install(GitHubRepository repository, Map<String, String> sources);

  void requestBuild(GitHubRepository repository, String revision);
}
