package org.tubalabs.canai.integration.git;

import static org.tubalabs.canai.integration.git.LocalGitCommand.run;
import static org.tubalabs.canai.integration.git.LocalGitCommand.withIndex;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashMap;
import java.util.Map;
import java.util.Set;

/** Publish a report and any release tags together, using a private index and no working tree. */
record GitDecision(Path board, GitPublication git) {
  private static final String REPORTS = "canai-reports";
  private static final String REF = "refs/heads/" + REPORTS;

  void publish(MergeRefs refs, boolean approved, String file, String markdown) {
    final String rc = "refs/heads/" + refs.targetBranch();
    final String tag = "refs/tags/" + refs.tag().orElseThrow();
    final Set<String> keys = approved ? Set.of(rc, REF, tag, tag + "-source") : Set.of(rc, REF);
    final Map<String, String> observed = git.read(keys);
    if (!refs.source().equals(observed.get(rc)) || refs.sourceBranch().equals(REPORTS)
        || refs.targetBranch().equals(REPORTS) || file.contains("/") || file.contains("\\")) {
      throw new GitCheckoutException("Check the candidate revision and reports branch.");
    }
    final String parent = observed.get(REF);
    final Map<String, String> changes = new HashMap<>();
    if (approved) {
      changes.put(tag, refs.source());
      changes.put(tag + "-source", refs.source());
    }
    if (parent != null) {
      if (!parent.equals(git.fetch(REPORTS))) {
        throw new GitCheckoutException("Reports changed during publication.");
      }
      final String entry = run(board, "ls-tree", parent, "--", file).require("Check report");
      if (!entry.isEmpty()) {
        if (observed.entrySet().containsAll(changes.entrySet())
            && LocalGitCommand.exact(board, "cat-file", "blob", parent + ":" + file)
                .equals(markdown)) {
          return;
        }
        throw new GitCheckoutException("Check the existing report and tags.");
      }
    }
    if (changes.keySet().stream().anyMatch(observed::containsKey)) {
      throw new GitCheckoutException("The release tag is already in use.");
    }
    changes.put(REF, commit(parent, file, markdown));
    git.push(changes, observed);
    changes.put(rc, refs.source());
    if (!git.read(keys).equals(changes)) {
      throw new GitCheckoutException("Could not confirm the decision.");
    }
  }

  private String commit(String parent, String file, String markdown) {
    try {
      final Path directory = Files.createTempDirectory("canai-report-");
      final Path index = directory.resolve("index");
      final Path content = directory.resolve("report");
      try {
        Files.writeString(content, markdown);
        final String blob = run(board, "hash-object", "-w", "--no-filters", content.toString())
            .require("Store release report");
        if (parent != null) {
          withIndex(board, index, "read-tree", parent).require("Read previous reports");
        }
        withIndex(board, index, "update-index", "--add", "--cacheinfo", "100644", blob, file)
            .require("Stage decision");
        final String tree = withIndex(board, index, "write-tree").require("Write reports tree");
        return (parent == null ? run(board, "commit-tree", tree, "-m", file)
            : run(board, "commit-tree", tree, "-p", parent, "-m", file)).require("Save decision");
      } finally {
        Files.deleteIfExists(index);
        Files.deleteIfExists(content);
        Files.deleteIfExists(directory);
      }
    } catch (final IOException e) {
      throw new GitCheckoutException("Could not prepare release report.", e);
    }
  }
}
