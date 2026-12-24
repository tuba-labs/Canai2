package org.tubalabs.canai.integration.git;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.tubalabs.canai.tools.RepositoryFiles;

class RetiredWorkspaceTest {
  @Test
  void failedCleanupPreservesThePrimaryErrorAndSweepRecoversTheStage(@TempDir Path root)
      throws IOException {
    final RetiredWorkspace storage = new RetiredWorkspace(root, new RepositoryFiles(root));
    final RetiredWorkspace.Stage stage = storage.stage();
    Files.createDirectory(stage.tree());
    storage.purge();
    assertThat(stage.tree()).isDirectory();
    final Path receipt = stage.bin().resolve("owner");
    final String owner = Files.readString(receipt);
    Files.delete(receipt);
    assertThatThrownBy(() -> {
      try (stage) {
        throw GitFailure.GIT_TIMEOUT.failure();
      }
    }).isInstanceOf(GitOperationException.class).hasMessageContaining("timed out")
        .satisfies(failure -> assertThat(failure.getSuppressed()).hasSize(1));
    Files.writeString(receipt, owner);
    new GitWorkspaceCleanupCli().purge(root);
    assertThat(root).isEmptyDirectory();
  }

  @Test
  void retriesOnlyTheRetiredGenerationEvenAfterGitMetadataIsGone(@TempDir Path root)
      throws IOException {
    final RepositoryFiles files = new RepositoryFiles(root);
    final Path workspace = Files.createDirectory(root.resolve("workspace"));
    Files.createDirectory(workspace.resolve(".git"));
    Files.writeString(workspace.resolve("output"), "old");
    new RetiredWorkspace(root, files).move(workspace);
    final Path bin = files.entries(root).getFirst();
    Files.delete(bin.resolve("tree/.git"));
    final Path current = Files.writeString(Files.createDirectory(workspace).resolve("draft"),
        "new work");
    final Path other = root.resolve(".canai-retired-" + UUID.randomUUID());
    final Path unrelated = Files.createDirectories(other.resolve("tree"));
    Files.writeString(other.resolve("owner"), "different ticket");
    final GitWorkspaceCleanup cleanup = new GitWorkspaceCleanupCli();
    cleanup.purge(root);
    cleanup.purge(root);
    assertThat(bin).doesNotExist();
    assertThat(current).hasContent("new work");
    assertThat(unrelated).isDirectory();
  }
}
