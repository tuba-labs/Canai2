package org.tubalabs.canai.integration.git;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.util.List;
import java.util.Optional;
import org.springframework.stereotype.Component;
import org.tubalabs.canai.integration.git.LocalGitCommand.Result;
import org.tubalabs.canai.tools.CanaiDirectory;

@Component
final class GitTicketCli implements GitTicketWorkspace {
  private static final String BASE = "refs/canai/base";

  @Override
  public Checkout open(Path board, Path directory, String branch, String deploymentBranch) {
    if (!GitRefNames.validBranch(branch) || !GitRefNames.validBranch(deploymentBranch)
        || branch.equals(deploymentBranch)) {
      throw new GitCheckoutException("Set a deployment branch distinct from the ticket branch.");
    }
    if (!Files.isDirectory(directory, LinkOption.NOFOLLOW_LINKS)) {
      create(board, directory, branch, deploymentBranch);
    }
    final String baseline = ref(directory, BASE)
        .orElseThrow(() -> new GitCheckoutException("The ticket checkout has no starting commit."));
    return new Checkout(directory, branch, verifyBranch(directory, branch), baseline);
  }

  private static void create(Path board, Path directory, String branch, String deploymentBranch) {
    final Optional<String> existing = ref(board, "refs/heads/" + branch);
    final String base = existing.or(() -> ref(board, "refs/heads/" + deploymentBranch))
        .or(() -> ref(board, "refs/remotes/origin/" + deploymentBranch))
        .orElseThrow(() -> new GitCheckoutException("The deployment branch is unavailable locally."));
    try {
      final Path parent = Files.createDirectories(directory.getParent());
      final Path staging = Files.createTempDirectory(parent, ".preparing-");
      LocalGitCommand.run(staging, "init").require("Initialize the ticket checkout");
      LocalGitCommand.run(staging, "fetch", "--no-tags", "--no-recurse-submodules", "--",
          board.toString(), base)
          .require("Read the ticket's starting commit");
      LocalGitCommand.run(staging, "update-ref", BASE, base)
          .require("Record the ticket's starting commit");
      for (final String field : List.of("user.name", "user.email")) {
        final Result identity = LocalGitCommand.run(board, "config", "--get", field);
        if (identity.ok()) {
          LocalGitCommand.run(staging, "config", "--local", field, identity.output())
              .require("Configure the ticket checkout identity");
        }
      }
      LocalGitCommand.run(staging, "switch", "-c", branch, "FETCH_HEAD")
          .require("Open the ticket branch");
      Files.move(staging, directory);
    } catch (final IOException e) {
      throw new GitCheckoutException("Could not create the ticket checkout.", e);
    }
  }

  @Override
  public void publish(Path board, Checkout checkout, String commitMessage) {
    final Path directory = checkout.directory();
    final String head = verifyBranch(directory, checkout.branch());
    LocalGitCommand.run(directory, "merge-base", "--is-ancestor", checkout.base(), head)
        .require("Verify the ticket branch retained its starting commit");
    final String reserved = ":(icase)" + CanaiDirectory.NAME;
    if (!LocalGitCommand.run(directory, "diff", "--name-only", checkout.base(), head, "--", reserved)
        .require("Inspect the committed ticket changes").isEmpty()
        || !LocalGitCommand.run(directory, "status", "--porcelain", "--", reserved)
        .require("Inspect board files in the ticket checkout").isEmpty()) {
      throw new GitCheckoutException("The implementation changed Canai board data.");
    }
    if (!LocalGitCommand.run(directory, "status", "--porcelain")
        .require("Inspect the implementation checkout").isEmpty()) {
      LocalGitCommand.run(directory, "add", "--all").require("Stage the ticket changes");
      final Result staged = LocalGitCommand.run(directory, "diff", "--cached", "--quiet");
      if (staged.exit() == 1) {
        LocalGitCommand.run(directory, "commit", "-m", commitMessage)
            .require("Checkpoint the ticket changes");
      } else {
        staged.require("Inspect the staged changes");
      }
    }
    final String branchRef = "refs/heads/" + checkout.branch();
    LocalGitCommand.run(directory, "merge-base", "--is-ancestor", checkout.head(), branchRef)
        .require("Verify the ticket checkout retained its saved checkpoint");
    LocalGitCommand.run(board, "fetch", "--no-tags", "--no-recurse-submodules",
        "--no-write-fetch-head", "--", directory.toString(), branchRef + ":" + branchRef)
        .require("Publish the ticket branch");
  }

  private static String verifyBranch(Path directory, String branch) {
    final String actual = LocalGitCommand.run(directory, "symbolic-ref", "--short", "HEAD")
        .require("Read the ticket checkout branch");
    if (!actual.equals(branch)) {
      throw new GitCheckoutException("The implementation checkout is on a different branch.");
    }
    return LocalGitCommand.run(directory, "rev-parse", "--verify", "HEAD")
        .require("Read the ticket checkout revision");
  }

  private static Optional<String> ref(Path directory, String ref) {
    final Result result = LocalGitCommand.run(directory, "rev-parse", "--verify", "--quiet",
        ref + "^{commit}");
    return result.ok() ? Optional.of(result.output()) : Optional.empty();
  }
}
