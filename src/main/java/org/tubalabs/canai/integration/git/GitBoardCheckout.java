package org.tubalabs.canai.integration.git;

import static org.tubalabs.canai.integration.git.GitRefNames.BOARD;
import static org.tubalabs.canai.integration.git.LocalGitCommand.run;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.util.List;
import org.springframework.util.FileSystemUtils;

/** An isolated repository for board history. Initializing it never publishes a branch. */
record GitBoardCheckout(Path directory) {
  private static final String REF = "refs/heads/" + BOARD;

  void create(Path source, GitRemote remote) {
    if (Files.exists(directory, LinkOption.NOFOLLOW_LINKS)
        || !Files.isDirectory(source.resolve(".git"), LinkOption.NOFOLLOW_LINKS)) {
      throw new GitCheckoutException("Check the source checkout and the board data destination.");
    }
    final String format = run(source, "rev-parse", "--show-object-format")
        .require("Read the source repository format");
    final String head = remote.run(source, List.of("ls-remote", "--refs", "--", remote.url(), REF),
        "Check the board data branch");
    try {
      final Path temp = Files.createTempDirectory(directory.getParent(), ".provision-");
      try {
        run(temp, "init", "-b", BOARD, "--object-format=" + format).require("Create board Git");
        run(temp, "remote", "add", "-t", BOARD, "origin", remote.url()).require("Set board origin");
        if (head.isBlank()) {
          run(temp, "-c", "user.name=Canai", "-c", "user.email=canai@localhost", "commit",
              "--no-gpg-sign", "--allow-empty", "-m", "Initialize Canai board")
              .require("Create an independent board history");
        } else {
          populate(remote, temp, head);
        }
        new GitBoardCheckout(temp).verify(remote.url());
        Files.move(temp, directory);
      } finally {
        FileSystemUtils.deleteRecursively(temp);
      }
    } catch (final IOException e) {
      throw new GitCheckoutException("Cannot create the board data checkout.", e);
    }
  }

  private static void populate(GitRemote remote, Path temp, String head) {
    final String[] parts = head.split("\\t", -1);
    if (parts.length != 2 || !REF.equals(parts[1]) || !MergeRefs.validCommit(parts[0])) {
      throw new GitCheckoutException("Cannot identify the remote board revision.");
    }
    remote.run(temp, List.of("fetch", "--no-tags", "--no-recurse-submodules", "--",
        remote.url(), REF + ":refs/remotes/origin/" + BOARD), "Fetch board history");
    final String actual = run(temp, "rev-parse", "refs/remotes/origin/" + BOARD)
        .require("Verify the board history");
    if (!actual.equals(parts[0])) {
      throw new GitCheckoutException("The board changed during setup. Retry the connection.");
    }
    run(temp, "switch", "-C", BOARD, actual).require("Open the fetched board history");
  }

  void verify(String url) {
    if (!Files.isDirectory(directory, LinkOption.NOFOLLOW_LINKS)
        || !Files.isDirectory(directory.resolve(".git"), LinkOption.NOFOLLOW_LINKS)
        || !REF.equals(run(directory, "symbolic-ref", "HEAD").require("Read board branch"))
        || !url.equals(run(directory, "config", "--local", "remote.origin.url")
            .require("Read board origin"))) {
      throw new GitCheckoutException("Check the canai-board checkout, branch and remote.");
    }
    run(directory, "rev-parse", "--verify", "HEAD^{commit}").require("Read board history");
  }
}
