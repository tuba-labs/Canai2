package org.tubalabs.canai.integration.git;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.tubalabs.canai.integration.git.LocalGitCommand.run;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Map;
import java.util.Optional;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.tubalabs.canai.tools.ProgressReporter;

@Tag("manual-integration")
class GitInitializationIT {
  private final GitBranchSetup setup = new GitBranchSetupCli();
  private Path origin;
  private Path source;
  private GitRemote remote;

  @BeforeEach
  void cloneEmpty(@TempDir Path root) throws IOException {
    origin = Files.createDirectory(root.resolve("origin"));
    source = root.resolve("source");
    run(origin, "init", "--bare", "-b", "main").require("Create remote");
    remote = new GitRemote(origin.toString(), Optional.empty(), Optional.empty());
    new GitCli().cloneRepository(remote.url(), Optional.empty(), source, ProgressReporter.NONE);
    assertThat(setup.list(source, remote).emptyRemote()).isTrue();
  }

  @ParameterizedTest
  @ValueSource(strings = {"main", "test"})
  void createsOneRootWithoutTouchingLocalFilesOrBoardHistory(String unborn) throws IOException {
    run(source, "symbolic-ref", "HEAD", "refs/heads/" + unborn).require("Set unborn branch");
    final Path board = source.resolveSibling("board");
    new GitCli().createBoard(source, board, remote, ProgressReporter.NONE);
    final String history = run(board, "rev-parse", "HEAD").require("Read board");
    final Path data = Files.createDirectories(board.resolve(".canai")).resolve("ticket");
    Files.writeString(data, "board");
    final Path local = Files.createDirectories(source.resolve(".canai")).resolve("local");
    Files.writeString(local, "local");
    Files.writeString(source.resolve("draft"), "draft");
    Files.writeString(source.resolve("staged"), "staged");
    run(source, "add", "staged").require("Stage file");

    setup.initialize(source, remote);
    final String commit = run(origin, "rev-parse", "main").require("Read main");
    assertThat(setup.list(source, remote).heads()).isEqualTo(Map.of("test", commit, "main", commit));
    assertThat(run(origin, "rev-list", "--parents", "test").require("Read parents"))
        .isEqualTo(commit);
    assertThat(run(origin, "ls-tree", "test").require("Read tree")).isEmpty();
    assertThat(run(source, "rev-parse", "--verify", "HEAD").ok()).isFalse();
    assertThat(new GitTestingCheckout().refresh(source, remote, "test")).isEqualTo(commit);
    assertThat(run(source, "branch", "--show-current").require("Check branch")).isEqualTo("test");
    assertThat(run(source, "show", ":staged").require("Read index")).isEqualTo("staged");
    assertThat(Files.readString(source.resolve("draft"))).isEqualTo("draft");
    assertThat(Files.readString(local)).isEqualTo("local");
    assertThat(Files.readString(data)).isEqualTo("board");
    assertThat(run(board, "rev-parse", "HEAD").require("Read board")).isEqualTo(history);
    assertThat(history).isNotEqualTo(commit);
    assertThatThrownBy(() -> setup.initialize(source, remote))
        .isInstanceOf(IllegalArgumentException.class);
    assertThat(run(origin, "rev-parse", "main").require("Read main")).isEqualTo(commit);
  }

  @ParameterizedTest
  @ValueSource(strings = {"refs/heads/canai-board", "refs/tags/first"})
  void rechecksAllRefsEvenWhenNoBranchesAreSelectable(String ref) {
    final String other = new InitialCommit(origin).create();
    run(origin, "update-ref", ref, other).require("Simulate concurrent publication");
    assertThat(setup.list(source, remote)).isEqualTo(new GitBranchSetup.Listing(Map.of(), false));
    assertThatThrownBy(() -> setup.initialize(source, remote))
        .isInstanceOf(IllegalArgumentException.class);
    assertThat(run(origin, "for-each-ref", "--format=%(refname)").require("Check refs"))
        .isEqualTo(ref);
  }

  @Test
  void cannotReadAfterConfirmation() throws IOException {
    Files.move(origin, origin.resolveSibling("offline"));
    assertThatThrownBy(() -> setup.initialize(source, remote))
        .isInstanceOf(GitCommandException.class).hasMessageContaining("List remote refs");
    assertThat(run(origin.resolveSibling("offline"), "for-each-ref").require("Check refs"))
        .isEmpty();
  }

  @ParameterizedTest
  @ValueSource(strings = {"main", "test"})
  void racingWriterPreventsBothUpdates(String branch) throws IOException {
    final String other = new InitialCommit(origin).create();
    hook("update", "if [ \"$1\" = refs/heads/" + branch + " ]; then\n"
        + "  git update-ref \"$1\" " + other + "\nfi");
    assertThatThrownBy(() -> setup.initialize(source, remote))
        .isInstanceOf(GitCheckoutException.class);
    assertThat(setup.list(source, remote).heads()).isEqualTo(Map.of(branch, other));
  }

  @Test
  void deniedWriteLeavesBothBranchesAbsent() throws IOException {
    hook("pre-receive", "exit 1");
    assertThatThrownBy(() -> setup.initialize(source, remote))
        .isInstanceOf(GitCheckoutException.class);
    assertThat(setup.list(source, remote).emptyRemote()).isTrue();
  }

  @ParameterizedTest
  @ValueSource(strings = {"main", "test"})
  void successfulPushRequiresBothExactHeads(String branch) throws IOException {
    final String other = new InitialCommit(origin).create();
    hook("post-receive", "git update-ref refs/heads/" + branch + " " + other);
    assertThatThrownBy(() -> setup.initialize(source, remote))
        .isInstanceOf(GitCheckoutException.class).hasMessageContaining("confirm");
    assertThat(setup.list(source, remote).heads()).hasSize(2).containsEntry(branch, other);
  }

  private void hook(String name, String script) throws IOException {
    final Path hook = origin.resolve("hooks").resolve(name);
    Files.writeString(hook, "#!/bin/sh\n" + script + "\n");
    assertThat(hook.toFile().setExecutable(true)).isTrue();
  }
}
