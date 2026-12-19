package org.tubalabs.canai.integration.git;

import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.nio.file.Path;
import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.Test;
import org.tubalabs.canai.integration.McpConfigException;
import org.tubalabs.canai.integration.git.GitMcpInstallation.Target;

class GitMcpInstallationTest {
  @Test
  void rejectsProtectedAndInvalidNamesBeforeAnyGitOperation() {
    final GitRemote remote = new GitRemote("remote", Optional.empty(), Optional.empty());
    for (final String branch : List.of("canai-board", "CANAI-BOARD", "canai/CA-261218-6Y6Y6J",
        "CANAI/other", "HEAD", "invalid..name", "-option", "")) {
      assertThatThrownBy(() -> new Target(Path.of("source"), remote, branch, Optional::of))
          .isInstanceOf(McpConfigException.class);
    }
  }
}
