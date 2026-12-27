package org.tubalabs.canai.http.ticket;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.NullSource;
import org.junit.jupiter.params.provider.ValueSource;

class TicketGitLinksTest {
  private static final String ROOT = "https://github.com/Canai-Examples/Focus";

  @ParameterizedTest
  @ValueSource(strings = {ROOT, ROOT + ".git/", "git@github.com:Canai-Examples/Focus.git",
      "ssh://git@github.com:22/Canai-Examples/Focus.git"})
  void keepsBranchSlashesAndUsesTheFullCommitBehindShortLabels(String cloneUrl) {
    final TicketGitLinks links = TicketGitLinks.from(cloneUrl);
    final String sha = "abcdef0123456789".repeat(4);
    assertThat(links.shortCommit(sha).text()).isEqualTo("abcdef012345");
    assertThat(links.shortCommit(sha).url()).isEqualTo(ROOT + "/commit/" + sha);
    assertThat(links.branch("test/100%#blå").url())
        .isEqualTo(ROOT + "/tree/test/100%25%23bl%C3%A5");
  }

  @ParameterizedTest
  @NullSource
  @ValueSource(strings = {"https://example.org/team/demo.git", "https://github.com/team",
      "https://github.com.example.org/team/demo", "https://user@github.com/team/demo.git",
      "https://github.com/team/demo?query", "ssh://git@github.com:2222/team/demo"})
  void leavesUnrecognizedRepositoriesAsText(String cloneUrl) {
    final TicketGitLinks links = TicketGitLinks.from(cloneUrl);
    assertThat(links.branch("test").url()).isNull();
    assertThat(links.commit("a".repeat(40)).url()).isNull();
  }

  @Test
  void ignoresInvalidReferences() {
    final TicketGitLinks links = TicketGitLinks.from(ROOT);
    assertThat(links.branch("../other").url()).isNull();
    assertThat(links.commit("a".repeat(40) + "/extra").url()).isNull();
  }
}
