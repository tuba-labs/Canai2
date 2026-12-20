package org.tubalabs.canai.integration.git;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

/** Keep website composition separate from the blog publisher's index and working files. */
final class ProjectIndex implements AutoCloseable {
  private final Path directory;
  private final Path index;
  private final Path file;
  private final List<String> additions = new ArrayList<>();

  ProjectIndex(Path directory) throws IOException {
    this.directory = directory;
    final Path work = Files.createTempDirectory(directory.resolve(".git"), "project-pages-");
    index = work.resolve("index");
    file = work.resolve("content");
  }

  void start(Optional<String> parent) {
    LocalGitCommand.withIndex(directory, index, "read-tree", parent.orElse("--empty"))
        .require("Prepare website index");
  }

  void write(String path, String text) throws IOException {
    Files.writeString(file, text);
    final String blob = LocalGitCommand.run(directory, "hash-object", "-w", "--no-filters",
        "--", file.toAbsolutePath().toString()).require("Prepare website content");
    add(path, blob);
  }

  void add(String path, String blob) {
    if (additions.isEmpty()) {
      additions.addAll(List.of("update-index", "--add"));
    }
    additions.add("--cacheinfo");
    additions.add("100644," + blob + "," + path);
    if (additions.size() >= 200) {
      flush();
    }
  }

  private void flush() {
    if (!additions.isEmpty()) {
      LocalGitCommand.withIndex(directory, index, additions.toArray(String[]::new))
          .require("Stage website files");
      additions.clear();
    }
  }

  String tree() {
    flush();
    return LocalGitCommand.withIndex(directory, index, "write-tree")
        .require("Assemble website");
  }

  @Override
  public void close() throws IOException {
    Files.deleteIfExists(file);
    Files.deleteIfExists(index);
    Files.delete(index.getParent());
  }
}
