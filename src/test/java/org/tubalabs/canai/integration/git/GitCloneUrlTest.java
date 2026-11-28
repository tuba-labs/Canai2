package org.tubalabs.canai.integration.git;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

class GitCloneUrlTest {
  @ParameterizedTest
  @ValueSource(strings = {
      "https://github.com/team/board.git",
      " https://git.example.test:8443/team/My%20Board.git ",
      "ssh://git@[2001:db8::1]:2222/team/board.git",
      "git@[2001:db8::1]:/srv/team/board.git",
      "git@github.com:team/board.git"
  })
  void acceptsHttpsAndSshCloneUrls(String url) {
    assertThat(GitCloneUrl.isValid(url)).isTrue();
  }

  @ParameterizedTest
  @ValueSource(strings = {
      "https://github.com/",
      "https://git.example.test:65536/team/board.git",
      "https://git.example.test/team/My Board.git",
      "https://git.example.test/team/board%zz.git",
      "https://git.example.test/team/board%0a.git",
      "https://git.example.test/team/board.git?ref=main",
      "https://git.example.test/team/board.git#main",
      "http://git.example.test/team/board.git",
      "git@[2001:::1]:team/board.git"
  })
  void rejectsUnsupportedOrMalformedCloneUrls(String url) {
    assertThat(GitCloneUrl.isValid(url)).isFalse();
  }
}
