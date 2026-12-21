package org.tubalabs.canai.integration.git;

import static org.tubalabs.canai.integration.git.LocalGitCommand.run;
import static org.tubalabs.canai.integration.git.LocalGitCommand.withIndex;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Map;

/** Build a direct child of the reviewed revision without using the checkout's index or filters. */
record SingleFileCommit(Path checkout, String parent) {
  String create(String path, String mode, String content, String message) {
    return create(Map.of(path, new FileEdit(mode, content)), message);
  }

  record FileEdit(String mode, String content) {
  }

  String create(Map<String, FileEdit> edits, String message) {
    try {
      final Path temp = Files.createTempDirectory("canai-index-");
      final Path file = temp.resolve("content");
      final Path index = temp.resolve("index");
      try {
        withIndex(checkout, index, "read-tree", parent).require("Read testing tree");
        for (final Map.Entry<String, FileEdit> entry : edits.entrySet()) {
          final FileEdit edit = entry.getValue();
          if (edit.content() == null) {
            withIndex(checkout, index, "update-index", "--force-remove", "--", entry.getKey())
                .require("Remove reviewed file");
            continue;
          }
          Files.writeString(file, edit.content());
          final String blob = run(checkout, "hash-object", "-w", "--no-filters", file.toString())
              .require("Write reviewed file");
          withIndex(checkout, index, "update-index", "--add", "--cacheinfo", edit.mode(), blob,
              entry.getKey()).require("Stage reviewed file");
        }
        final String tree = withIndex(checkout, index, "write-tree").require("Write updated tree");
        return run(checkout, "-c", "user.name=Canai", "-c", "user.email=canai@localhost",
            "commit-tree", tree, "-p", parent, "-m", message)
            .require("Commit reviewed file");
      } finally {
        Files.deleteIfExists(file);
        Files.deleteIfExists(index);
        Files.deleteIfExists(temp.resolve("index.lock"));
        Files.deleteIfExists(temp);
      }
    } catch (final IOException e) {
      throw new GitCheckoutException("Cannot prepare the isolated index.", e);
    }
  }
}
