package org.tubalabs.canai.integration.git;

import static org.tubalabs.canai.integration.git.GitRefNames.BOARD;
import static org.tubalabs.canai.integration.git.LocalGitCommand.run;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.util.List;
import org.tubalabs.canai.tools.ProgressReporter;

/** An isolated repository for board history. Initializing it never publishes a branch. */
record GitBoardCheckout(Path directory) {
  private static final String REF = "refs/heads/" + BOARD;

  void create(Path source, GitRemote remote, ProgressReporter progress) {
    if (Files.exists(directory, LinkOption.NOFOLLOW_LINKS)
        || !Files.isDirectory(source.resolve(".git"), LinkOption.NOFOLLOW_LINKS)) {
      throw new GitCheckoutException("Check the source checkout and the board data destination.");
    }
    final String format = run(source, "rev-parse", "--show-object-format")
        .require("Read the source repository format");
    final String head = remote.run(source, List.of("ls-remote", "--refs", "--", remote.url(), REF),
        "Check the board data branch");
    try (final TemporaryGitDirectory staging =
        new TemporaryGitDirectory(directory.getParent(), ".provision-")) {
      final Path temp = staging.path();
      run(temp, "init", "-b", BOARD, "--object-format=" + format).require("Create board Git");
      run(temp, "remote", "add", "-t", BOARD, "origin", remote.url()).require("Set board origin");
      if (head.isBlank()) {
        run(temp, "-c", "user.name=Canai", "-c", "user.email=canai@localhost", "commit",
            "--no-gpg-sign", "--allow-empty", "-m", "Initialize Canai board")
            .require("Create an independent board history");
      } else {
        populate(remote, temp, head, progress);
      }
      new GitBoardCheckout(temp).verify(remote.url());
      Files.move(temp, directory);
    } catch (final IOException e) {
      throw new GitCheckoutException("Cannot create the board data checkout.", e);
    }
  }

  private static void populate(GitRemote remote, Path temp, String head,
      ProgressReporter progress) {
    final String[] parts = head.split("\\t", -1);
    if (parts.length != 2 || !REF.equals(parts[1]) || !MergeRefs.validCommit(parts[0])) {
      throw new GitCheckoutException("Cannot identify the remote board revision.");
    }
    progress.stage("Downloading board history");
    final ProcessBuilder fetch = remote.command(List.of("fetch", "--progress", "--no-tags",
        "--no-recurse-submodules", "--", remote.url(), REF + ":refs/remotes/origin/" + BOARD));
    GitTransfer.BOARD.run(LocalGitCommand.prepare(temp, fetch), progress);
    progress.stage("Checking board history");
    final String actual = run(temp, "rev-parse", "refs/remotes/origin/" + BOARD)
        .require("Verify the board history");
    if (!actual.equals(parts[0])) {
      throw new GitCheckoutException("The board changed during setup. Retry the connection.");
    }
    new BoardTree(temp).validate(actual);
    progress.stage("Opening board history");
    final ProcessBuilder checkout = LocalGitCommand.git(
        "-c", "core.autocrlf=false", "switch", "--progress", "-C", BOARD, actual);
    GitTransfer.BOARD.run(LocalGitCommand.prepare(temp, checkout), progress);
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
