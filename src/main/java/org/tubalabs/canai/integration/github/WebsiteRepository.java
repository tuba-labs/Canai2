package org.tubalabs.canai.integration.github;

import java.util.Map;
import java.util.Optional;

public interface WebsiteRepository {
  HomepageReview review(GitHubRepository repository, Map<String, String> sources);

  HomepageResult install(GitHubRepository repository, Map<String, String> sources,
      Optional<HomepageReview> approved);

  void requestBuild(GitHubRepository repository, String revision);
}
