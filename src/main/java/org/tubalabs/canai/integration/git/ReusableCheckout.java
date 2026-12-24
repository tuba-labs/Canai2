package org.tubalabs.canai.integration.git;

import static org.tubalabs.canai.integration.git.LocalGitCommand.run;

import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import org.tubalabs.canai.tools.RepositoryFiles;

/** Retain object data and tracked files. Rebuild Git state without running ticket configuration. */
record ReusableCheckout(Path tree) {
  void park(Path board, String source, String verified) throws IOException {
    rebuild(source);
    run(tree, "clean", "-ffdx").require("Remove disposable output");
    requireClean();
    fetch(board, verified, true);
    LocalGitCommand.transfer(tree, "switch", "--detach", verified);
    if (!GitTicketCli.ref(tree, "HEAD").orElseThrow().equals(verified)) {
      throw GitFailure.HEAD_MISMATCH.failure();
    }
    TemporaryGitDirectory.remove(tree.resolve(".git/logs"));
    requireClean();
    RetiredWorkspace.inspect(tree);
  }

  void reclaim(String parked) throws IOException {
    RetiredWorkspace.inspect(tree);
    if (!Files.readString(tree.resolve(".git/HEAD")).strip().equals(parked)) {
      throw GitFailure.HEAD_MISMATCH.failure();
    }
    rebuild(parked);
    requireClean();
  }

  private void rebuild(String revision) throws IOException {
    final Path git = tree.resolve(".git");
    final RepositoryFiles files = new RepositoryFiles(git);
    final Path objects = git.resolve("objects");
    files.requireDirectory(objects);
    for (final Path entry : files.entries(git)) {
      if (!entry.equals(objects)) {
        TemporaryGitDirectory.remove(entry);
      }
    }
    // In particular, discard alternates and any repository-local commit graph.
    TemporaryGitDirectory.remove(objects.resolve("info"));
    initialize(revision);
    run(tree, "-c", "core.logAllRefUpdates=false", "update-ref", "--no-deref", "HEAD", revision)
        .require("Restore the detached checkout");
    run(tree, "read-tree", revision).require("Rebuild the checkout index");
  }

  void initialize(String revision) {
    final String format = revision.length() == 64 ? "sha256" : "sha1";
    run(tree, "init", "--template=", "--object-format=" + format)
        .require("Initialize the ticket checkout");
    if (File.separatorChar == '\\') {
      run(tree, "config", "--local", "core.longpaths", "true")
          .require("Allow long paths in the isolated checkout");
    }
  }

  void fetch(Path board, String head, boolean detached) {
    if (detached) {
      if (GitTicketCli.ref(tree, head).isEmpty()) {
        LocalGitCommand.transfer(tree, "fetch", "--no-tags", "--no-recurse-submodules",
            "--no-write-fetch-head", "--no-auto-maintenance", "--negotiation-tip=HEAD",
            "--", board.toString(), head);
      }
    } else {
      LocalGitCommand.transfer(tree, "fetch", "--no-tags", "--no-recurse-submodules",
          "--no-write-fetch-head", "--no-auto-maintenance", "--", board.toString(), head);
    }
  }

  void requireClean() {
    if (!run(tree, "status", "--porcelain", "--untracked-files=all", "--ignored")
        .require("Check the clean ticket checkout").isEmpty()) {
      throw GitFailure.DIRTY_RESULT.failure();
    }
  }
}
