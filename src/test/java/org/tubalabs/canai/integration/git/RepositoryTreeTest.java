package org.tubalabs.canai.integration.git;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;
import org.tubalabs.canai.integration.git.RepositoryTree.Change;

class RepositoryTreeTest {
  @Test
  void preservesBothRenamePathsAndDeletion() {
    assertThat(RepositoryTree.parse("R095\0old file\0new file\0D\0removed\0"))
        .containsExactly(new Change("R095", "old file", "new file"),
            new Change("D", "removed", ""));
  }
}
