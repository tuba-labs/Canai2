package org.tubalabs.canai.integration.git;

import static java.nio.file.LinkOption.NOFOLLOW_LINKS;
import static org.tubalabs.canai.integration.git.LocalGitCommand.run;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Set;
import java.util.stream.Stream;
import org.tubalabs.canai.tools.CanaiDirectory;
import org.tubalabs.canai.tools.RepositoryFiles;

/** Only the durable ticket and knowledge trees may enter board history. */
record BoardTree(Path checkout) {
  private static final long MAX_BLOB = 50L * 1024 * 1024;
  private static final Set<String> DURABLE = Set.of("tickets", "tickets_done",
      "promotion-batches", "active-release.yml", "memories", "memory-suggestions",
      "lessons", "knowledge");

  void check(boolean updating) throws IOException {
    final RepositoryFiles files = new RepositoryFiles(checkout);
    final Path root = checkout.resolve(CanaiDirectory.NAME);
    for (final String name : List.of(".ticket-work", ".ticket-leases")) {
      if ((updating || name.equals(".ticket-work")) && files.entries(root.resolve(name)).stream()
          .anyMatch(path -> !path.getFileName().toString().startsWith("."))) {
        throw new IOException("Waiting for ticket work to finish before board synchronization.");
      }
    }
    for (final Path path : files.entries(root)) {
      if (DURABLE.contains(path.getFileName().toString())) {
        checkFiles(path);
      }
    }
  }

  private static void checkFiles(Path root) throws IOException {
    try (final Stream<Path> paths = Files.walk(root)) {
      for (final Path path : paths.toList()) {
        if (!Files.isDirectory(path, NOFOLLOW_LINKS)
            && (!Files.isRegularFile(path, NOFOLLOW_LINKS) || Files.size(path) > MAX_BLOB)) {
          throw new IOException("Check linked, special or oversized board file " + path);
        }
      }
    }
  }

  void validate(String tree) {
    final String items = run(checkout, "ls-tree", "-rlz", tree).require("Inspect board snapshot");
    for (final String entry : items.split("\0")) {
      if (entry.isEmpty()) {
        continue;
      }
      final String[] fields = entry.split("\t", 2);
      final String[] parts = fields[0].split(" +");
      final String[] path = fields.length == 2 ? fields[1].split("/") : new String[0];
      if (path.length < 2 || !CanaiDirectory.NAME.equals(path[0]) || !DURABLE.contains(path[1])
          || List.of(path).contains(".tmp") || !parts[0].equals("100644")
          || !parts[1].equals("blob") || Long.parseLong(parts[3]) > MAX_BLOB) {
        throw new GitCheckoutException("Review unexpected or oversized content on canai-board.");
      }
    }
  }

  void stage() throws IOException {
    final String root = CanaiDirectory.NAME;
    final RepositoryFiles files = new RepositoryFiles(checkout);
    for (final String name : DURABLE) {
      final String path = root + "/" + name;
      if (files.occupied(checkout.resolve(path)) || !run(checkout, "ls-files", "--", path)
          .require("Inspect tracked data").isEmpty()) {
        run(checkout, "add", "-A", "--", path, ":(exclude,glob)**/.tmp/**")
            .require("Stage completed board records");
      }
    }
  }
}
