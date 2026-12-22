package org.tubalabs.canai.integration.git;

import static org.tubalabs.canai.integration.git.LocalGitCommand.run;

import java.nio.file.Path;
import org.springframework.stereotype.Component;

@Component
final class GitDeploymentCli implements GitDeployment {
  @Override
  public String origin(Path source) {
    return run(source, "config", "--local", "--get", "remote.origin.url")
        .require("Check deployment origin");
  }

  @Override
  public String branch(Path source) {
    return run(source, "symbolic-ref", "--short", "HEAD").require("Check deployment branch");
  }

  @Override
  public boolean hasMerge(Path source, String previous, String tip) {
    requireCommit(previous);
    requireCommit(tip);
    return !run(source, "rev-list", "--first-parent", "--merges", "-1", previous + ".." + tip)
        .require("Check testing merges").isBlank();
  }

  @Override
  public void checkout(Path source, String commit, Path destination) {
    requireCommit(commit);
    final String format = commit.length() == 64 ? "sha256" : "sha1";
    run(destination, "init", "--object-format=" + format).require("Create deployment checkout");
    // Import the pinned object locally. The command gets no remote or shared working tree.
    run(destination, "fetch", "--no-tags", "--no-recurse-submodules", "--",
        source.toString(), commit).require("Import testing revision");
    run(destination, "checkout", "--detach", commit).require("Check out testing revision");
    if (!commit.equals(run(destination, "rev-parse", "HEAD").require("Verify testing revision"))) {
      throw new GitCheckoutException("Deployment checkout changed.");
    }
  }

  private static void requireCommit(String commit) {
    if (!MergeRefs.validCommit(commit)) {
      throw new GitCheckoutException("Invalid deployment revision.");
    }
  }
}
