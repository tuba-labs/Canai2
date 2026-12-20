package org.tubalabs.canai.integration.github;

public interface WebsiteRepository {
  /** Request a build only for sites with their own deployment workflow. */
  void requestBuild(GitHubRepository repository, String revision);
}
