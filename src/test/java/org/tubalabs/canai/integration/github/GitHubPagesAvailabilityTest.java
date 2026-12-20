package org.tubalabs.canai.integration.github;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;

class GitHubPagesAvailabilityTest {
  @Test
  void requiresAnArticleWithTheRequestedOrANewerRevision() {
    final String deployed = "<meta name=\"canai-revision\" content=\"12\">";
    assertThat(GitHubPagesAvailability.deployed("Building site", 1)).isFalse();
    assertThat(GitHubPagesAvailability.deployed(deployed, 13)).isFalse();
    assertThat(GitHubPagesAvailability.deployed(deployed, 12)).isTrue();
    assertThat(GitHubPagesAvailability.deployed(deployed, 11)).isTrue();
  }
}
