package org.tubalabs.canai.integration.github;

import static org.assertj.core.api.Assertions.assertThat;

import java.net.InetAddress;
import java.net.UnknownHostException;
import org.junit.jupiter.api.Test;

class GitHubPagesAvailabilityTest {
  @Test
  void rejectsInternalAddressesBeforeCheckingACustomDomain() throws UnknownHostException {
    for (final String ip : new String[]{"127.0.0.1", "192.168.1.1", "10.1.2.3", "100.64.1.1",
        "169.254.1.2", "::1", "fc00::1", "fe80::2"}) {
      assertThat(GitHubPagesAvailability.publicAddress(InetAddress.getByName(ip))).isFalse();
    }
    assertThat(GitHubPagesAvailability.publicAddress(InetAddress.getByName("8.8.8.8"))).isTrue();
  }

  @Test
  void requiresAnArticleWithTheRequestedOrANewerRevision() {
    final String deployed = "<meta name=\"canai-revision\" content=\"12\">";
    assertThat(GitHubPagesAvailability.deployed("Building site", 1)).isFalse();
    assertThat(GitHubPagesAvailability.deployed(deployed, 13)).isFalse();
    assertThat(GitHubPagesAvailability.deployed(deployed, 12)).isTrue();
    assertThat(GitHubPagesAvailability.deployed(deployed, 11)).isTrue();
  }
}
