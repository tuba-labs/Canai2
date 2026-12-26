package org.tubalabs.canai.integration.git;

import static java.nio.charset.StandardCharsets.UTF_8;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.tubalabs.canai.tools.ProgressReporter;

@Tag("manual-integration")
class GitRemoteIT {
  @Test
  void readsTheExactRemoteHeadEachTime(@TempDir Path repository) throws Exception {
    final GitCheckout git = new GitCli();
    final String url = repository.toString();
    run(repository, "git", "init", "--quiet", "--initial-branch=team/testing");
    final String first = commit(repository);
    assertThat(git.remoteBranchHead(url, Optional.empty(), "team/testing")).contains(first);
    final String second = commit(repository);
    assertThat(second).isNotEqualTo(first);
    assertThat(git.remoteBranchHead(url, Optional.empty(), "team/testing")).contains(second);

    run(repository, "git", "branch", "other/refs/heads/missing");
    run(repository, "git", "tag", "missing");
    assertThat(git.remoteBranchHead(url, Optional.empty(), "missing")).isEmpty();
  }

  @Test
  void reportsProgressFromALocalClone(@TempDir Path root) throws Exception {
    final Path source = Files.createDirectory(root.resolve("source"));
    run(source, "git", "init", "--quiet", "--initial-branch=test");
    Files.writeString(source.resolve("readme.txt"), "fixture");
    run(source, "git", "add", "readme.txt");
    final String original = commit(source);
    final Path copy = root.resolve("copy");
    final List<String> updates = new ArrayList<>();
    new GitCli().cloneRepository(source.toUri().toString(), Optional.empty(), copy,
        (percent, text) -> updates.add(percent.orElseThrow() + " " + text));
    assertThat(run(copy, "git", "rev-parse", "HEAD")).isEqualTo(original);
    assertThat(updates).anyMatch(update -> update.startsWith("100 Receiving objects"));
  }

  @Test
  void provisionsIndependentBoardHistoryAndReusesExistingData(@TempDir Path root) throws Exception {
    final Path source = Files.createDirectory(root.resolve("source"));
    run(source, "git", "init", "--quiet", "--initial-branch=test");
    final String original = commit(source);
    final Path data = root.resolve("data");
    final GitCheckout git = new GitCli();
    final GitRemote remote = new GitRemote(source.toString(), Optional.empty(), Optional.empty());
    git.createBoard(source, data, remote, ProgressReporter.NONE);
    final String initial = run(data, "git", "rev-parse", "HEAD");
    assertThat(initial).isNotEqualTo(original);
    assertThat(run(data, "git", "rev-list", "--parents", "HEAD")).isEqualTo(initial);
    assertThat(run(source, "git", "branch", "--list", "canai-board")).isEmpty();
    final String ticket = ".canai/tickets/CA-261218-H2YSXB/description.md";
    Files.createDirectories(data.resolve(ticket).getParent());
    Files.writeString(data.resolve(ticket), "saved");
    run(data, "git", "add", ticket);
    final String saved = commit(data);
    run(data, "git", "push", "origin", "canai-board");
    final Path copy = root.resolve("copy");
    final List<String> updates = new ArrayList<>();
    git.createBoard(source, copy, remote, (percent, text) -> updates.add(text));
    assertThat(updates).containsSubsequence(
        "Downloading board history", "Checking board history", "Opening board history");
    assertThat(run(copy, "git", "rev-parse", "HEAD")).isEqualTo(saved);
    Files.writeString(copy.resolve(ticket), "dirty");
    git.verifyBoard(copy, remote.url());
    assertThatThrownBy(() -> git.createBoard(source, copy, remote, ProgressReporter.NONE))
        .isInstanceOf(GitCheckoutException.class);
    assertThat(Files.readString(copy.resolve(ticket))).isEqualTo("dirty");
    assertThat(run(source, "git", "rev-parse", "HEAD")).isEqualTo(original);
    assertThat(GitRefNames.validBranch("canai-board")).isFalse();
  }

  @Test
  void createsOnlyAbsentBranchesAtTheReviewedRevision(@TempDir Path root) throws Exception {
    final Path origin = Files.createDirectory(root.resolve("origin"));
    run(origin, "git", "init", "--quiet", "--initial-branch=main");
    Files.writeString(origin.resolve("README.md"), "Products are listed in a catalog.");
    run(origin, "git", "add", "README.md");
    final String original = commit(origin);
    final Path source = root.resolve("source");
    run(root, "git", "clone", "--quiet", origin.toString(), source.toString());
    final GitRemote remote = new GitRemote(origin.toString(), Optional.empty(), Optional.empty());
    final GitBranchSetup setup = new GitBranchSetupCli();
    assertThat(setup.list(source, remote).heads()).isEqualTo(Map.of("main", original));
    setup.create(source, remote, "main", original, Set.of("test", "rc"));
    assertThat(setup.list(source, remote).heads())
        .isEqualTo(Map.of("main", original, "test", original, "rc", original));
    assertThatThrownBy(() -> new GitPublication(source, remote)
        .create(Map.of("refs/heads/test", original))).isInstanceOf(IllegalArgumentException.class);
    final String next = commit(origin);
    assertThatThrownBy(() -> setup.create(source, remote, "main", original, Set.of("stale")))
        .isInstanceOf(IllegalArgumentException.class);
    assertThatThrownBy(() -> setup.create(source, remote, "main", next, Set.of("test", "other")))
        .isInstanceOf(IllegalArgumentException.class);
    assertThatThrownBy(() -> new GitPublication(source, remote)
        .create(Map.of("refs/heads/test", next, "refs/heads/other", next)))
        .isInstanceOf(GitCheckoutException.class);
    setup.create(source, remote, "main", next, Set.of("preview"));
    assertThat(setup.list(source, remote).heads()).isEqualTo(
        Map.of("main", next, "test", original, "rc", original, "preview", next));
    final GitDreamEvidence evidence = new GitDreamEvidence();
    assertThat(evidence.file(source, original, "README.md")).isTrue();
    assertThat(evidence.file(source, original, "missing.md")).isFalse();
  }

  private static String commit(Path repository) throws Exception {
    run(repository, "git", "-c", "user.name=Fixture", "-c", "user.email=fixture@example.test",
        "-c", "commit.gpgSign=false", "commit", "--allow-empty", "-m", "Testing snapshot");
    return run(repository, "git", "rev-parse", "HEAD");
  }

  private static String run(Path repository, String... args) throws Exception {
    final Process process = new ProcessBuilder(args).directory(repository.toFile())
        .redirectErrorStream(true).start();
    final String output = new String(process.getInputStream().readAllBytes(), UTF_8);
    assertThat(process.waitFor()).as(output).isZero();
    return output.strip();
  }
}
