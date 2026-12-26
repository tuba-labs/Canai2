package org.tubalabs.canai.integration.git;

import static org.tubalabs.canai.integration.git.LocalGitCommand.run;
import static org.tubalabs.canai.integration.git.LocalGitCommand.withIndex;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.UUID;

/** Create a root object without reading or changing the source index, files or HEAD. */
record InitialCommit(Path source) {
  String create() {
    try {
      final Path directory = Files.createTempDirectory("canai-initial-");
      final Path index = directory.resolve("index");
      try {
        final String tree = withIndex(source, index, "write-tree").require("Write empty tree");
        // Distinct attempts must never look up-to-date to Git during an atomic create.
        return run(source, "-c", "user.name=Canai", "-c", "user.email=canai@localhost",
            "commit-tree", tree, "-m", "Initialize repository", "-m", "Setup: " + UUID.randomUUID())
            .require("Create initial commit");
      } finally {
        Files.deleteIfExists(index);
        Files.deleteIfExists(directory.resolve("index.lock"));
        Files.deleteIfExists(directory);
      }
    } catch (final IOException e) {
      throw new GitCheckoutException("Cannot prepare the empty tree.", e);
    }
  }
}
