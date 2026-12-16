package org.tubalabs.canai.integration.git;

import static org.tubalabs.canai.integration.git.LocalGitCommand.run;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;

/** A fetch-only view of the testing branch, refreshed from the server for each attempt. */
record GitFetchOrigin(Path parent, MergeRefs refs) {
  void configure(Path board, Path checkout) throws IOException {
    final Path origin = Files.createTempDirectory(parent, ".testing-");
    final String format = refs.target().length() == 64 ? "sha256" : "sha1";
    run(origin, "init", "--bare", "--object-format=" + format, "-b", refs.targetBranch())
        .require("Create the testing origin");
    run(origin, "config", "receive.hideRefs", "refs/").require("Protect the testing origin");
    run(origin, "fetch", "--no-tags", "--no-recurse-submodules", "--", board.toString(),
        refs.target() + ":refs/heads/" + refs.targetBranch()).require("Mirror testing");
    run(checkout, "remote", "add", "-t", refs.targetBranch(), "origin", origin.toString())
        .require("Configure read access");
    run(checkout, "remote", "set-url", "--push", "origin", "disabled://read-only")
        .require("Disable pushes");
    disableHeadUpdates(checkout);
    run(checkout, "fetch", "--no-tags", "origin").require("Fetch the latest testing head");
  }

  void disableHeadUpdates(Path checkout) {
    // Git can try to lock even an unchanged origin/HEAD during the agent's read-only fetch.
    run(checkout, "--git-dir=.git", "config", "--local", "remote.origin.followRemoteHEAD", "never")
        .require("Disable origin/HEAD updates in the testing checkout");
  }
}
