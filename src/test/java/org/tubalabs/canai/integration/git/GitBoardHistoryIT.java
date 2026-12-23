package org.tubalabs.canai.integration.git;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.tubalabs.canai.integration.git.LocalGitCommand.run;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.tubalabs.canai.tools.CanaiDirectory;
import org.tubalabs.canai.tools.ProgressReporter;

@Tag("manual-integration")
class GitBoardHistoryIT {
  @Test
  void checkpointsTicketLogsWithoutPublishingThem(@TempDir Path root) throws IOException {
    final Path source = Files.createDirectory(root.resolve("source"));
    run(source, "init", "-b", "test").require("Initialize");
    final GitRemote remote = new GitRemote(source.toString(), Optional.empty(), Optional.empty());
    final Path data = root.resolve("board");
    new GitBoardCheckout(data).create(source, remote, ProgressReporter.NONE);
    final BoardHistory history = new GitBoardHistory();
    final String board = history.checkpoint(data, remote.url());
    final Path logs = CanaiDirectory.ticketLogs(data);
    assertThat(logs).doesNotExist();
    final String task = ".canai/yolo_done/CA-261218-H2YSXB/description.md";
    final String check = ".canai/tickets_done/2026-12/CA-261218-H2YSXC/ticket.yml";
    Files.createDirectories(logs.resolve(task).getParent());
    Files.writeString(logs.resolve(task), "Private task");
    final Path pending = Files.createDirectories(CanaiDirectory.privateTicketsRoot(data)
        .resolve(".ticket-work/CA-261218-H2YSXB"));
    assertThatThrownBy(() -> history.checkpoint(data, remote.url()))
        .isInstanceOf(IOException.class).hasMessageContaining("unfinished private");
    Files.delete(pending);
    assertThat(history.checkpoint(data, remote.url())).isEqualTo(board);
    final String first = run(logs, "rev-parse", "HEAD").require("Read initial logs");
    Files.createDirectories(logs.resolve(check).getParent());
    Files.writeString(logs.resolve(check), "Local verification");
    assertThat(history.checkpoint(data, remote.url())).isEqualTo(board);
    final String tip = run(logs, "rev-parse", "canai-logs").require("Read log tip");
    assertThat(tip).isNotEqualTo(first);
    assertThat(run(logs, "show", tip + ":" + task).output()).isEqualTo("Private task");
    assertThat(run(logs, "show", tip + ":" + check).output()).isEqualTo("Local verification");
    assertThat(run(logs, "remote").require("List remotes")).isEmpty();
    assertThat(history.synchronize(data, remote, board)).isEmpty();
    assertThat(run(source, "branch", "--format=%(refname:short)").output())
        .isEqualTo("canai-board");
    assertThat(run(source, "cat-file", "-e", tip).ok()).isFalse();
    assertThat(run(source, "ls-tree", "-r", "canai-board").output()).isEmpty();
    run(logs, "remote", "add", "origin", remote.url()).require("Simulate unsafe setup");
    assertThatThrownBy(() -> history.checkpoint(data, remote.url()))
        .isInstanceOf(GitCheckoutException.class).hasMessageContaining("no remotes");
  }

  @Test
  void dreamsUsePinnedArchiveChangesAndSourceBlobs(@TempDir Path root) throws IOException {
    run(root, "init", "-b", "test").require("Initialize");
    final GitDreamEvidence evidence = new GitDreamEvidence();
    final String first = ".canai/tickets_done/2026-12/CA-261218-ABC234";
    final String next = ".canai/tickets_done/2026-12/CA-261219-ABC235";
    Files.createDirectories(root.resolve(first));
    Files.writeString(root.resolve(first).resolve("ticket.yml"), "first");
    final Path response = Files.createDirectories(root.resolve(first)
        .resolve("testableGoals/example/responses/1"));
    Files.writeString(response.resolve("testedGoalText.md"), "The original goal");
    Files.writeString(response.resolve("comment.md"), "The correction");
    Files.writeString(root.resolve("example.md"), "Source");
    Files.createDirectory(root.resolve("nested"));
    for (final String path : List.of("AGENTS.md", "AGENTS.override.md",
        "nested/AGENTS.md", "nested/AGENTS.override.md")) {
      Files.writeString(root.resolve(path), "SENTINEL " + path);
    }
    commit(root);
    final String initial = evidence.head(root);
    Files.createDirectories(root.resolve(next));
    Files.writeString(root.resolve(next).resolve("ticket.yml"), "next");
    Files.writeString(root.resolve(next).resolve("feedback.md"), "feedback");
    final Path dream = root.resolve(".canai/tickets_done/2026-12/CA-261219-ABC236");
    final Path health = root.resolve(".canai/tickets_done/2026-12/CA-261219-ABC237");
    Files.createDirectories(health);
    Files.writeString(health.resolve("ticket.yml"), "type: CODE_HEALTH\n");
    Files.createDirectories(dream);
    Files.writeString(dream.resolve("ticket.yml"), "type: \"DREAMING\"\n");
    commit(root);
    assertThat(evidence.archives(root, "", initial)).containsExactly(first);
    assertThat(evidence.archives(root, "", evidence.head(root))).containsExactly(first, next);
    assertThat(evidence.archives(root, initial, evidence.head(root))).containsExactly(next);
    final Path feedback = Files.createDirectory(root.resolve("feedback"));
    evidence.feedback(root, initial, List.of(first), feedback);
    assertThat(feedback.resolve("1.txt")).content().isEqualTo("The correction");
    assertThat(feedback.resolve("2.txt")).content().isEqualTo("The original goal");
    assertThat(feedback.resolve("3.txt")).content().isEqualTo("first");
    assertThat(evidence.file(root, initial, "example.md")).isTrue();
    assertThat(evidence.file(root, initial, "missing")).isFalse();
    assertThat(evidence.file(root, initial, "nested/AGENTS.override.md")).isFalse();
    assertThat(evidence.tree(root, initial)).extracting(DreamFile::path)
        .containsExactly("example.md");
    Files.writeString(root.resolve("example.md"), "Drift");
    final Path snapshot = Files.createDirectory(root.resolve("snapshot"));
    evidence.reference(root, initial, snapshot);
    assertThat(snapshot.resolve("index.tsv")).content().isEqualTo("1.txt = example.md\n");
    assertThat(snapshot.resolve("1.txt")).content().isEqualTo("Source");
    assertThat(snapshot).isDirectoryContaining("glob:**1.txt")
        .isDirectoryNotContaining("glob:**AGENTS*");
  }

  private static void commit(Path root) {
    run(root, "add", ".").require("Stage");
    run(root, "-c", "user.name=Fixture", "-c", "user.email=test@localhost", "commit", "-m",
        "evidence").require("Commit");
  }

  @Test
  void syncsBoardOnlyAndRejectsDivergentWriters(@TempDir Path root) throws IOException {
    final Path source = Files.createDirectory(root.resolve("source"));
    run(source, "init", "-b", "test").require("Initialize");
    final GitRemote remote = new GitRemote(source.toString(), Optional.empty(), Optional.empty());
    final Path first = root.resolve("first");
    final Path second = root.resolve("second");
    new GitBoardCheckout(first).create(source, remote, ProgressReporter.NONE);
    final BoardHistory history = new GitBoardHistory();
    final String file = ".canai/tickets/CA-261218-H2YSXB/description.md";
    final Path record = first.resolve(file);
    Files.createDirectories(record.getParent());
    Files.writeString(record, "first");
    final String batch = ".canai/promotion-batches/completed.txt";
    Files.createDirectories(first.resolve(batch).getParent());
    Files.writeString(first.resolve(batch), "receipt");
    Files.createDirectories(first.resolve(".canai/.ticket-leases"));
    Files.writeString(first.resolve(".canai/.ticket-leases/secret.yml"), "private");
    Files.createDirectories(first.resolve(".canai/investigations"));
    Files.writeString(first.resolve(".canai/investigations/message.md"), "private");
    final String initial = history.checkpoint(first, remote.url());
    assertThat(history.checkpoint(first, remote.url())).isEqualTo(initial);
    assertThat(history.synchronize(first, remote, initial)).isEmpty();
    new GitBoardCheckout(second).create(source, remote, ProgressReporter.NONE);
    assertThat(second.resolve(file)).hasContent("first");
    assertThat(second.resolve(batch)).hasContent("receipt");
    assertThat(second.resolve(".canai/investigations")).doesNotExist();
    assertThat(second.resolve(".canai/.ticket-leases")).doesNotExist();
    Files.writeString(record, "changed");
    final String next = history.checkpoint(first, remote.url());
    assertThat(history.synchronize(first, remote, next)).isEmpty();
    assertThat(history.synchronize(second, remote, initial)).contains(next);
    history.advance(second, initial, next);
    assertThat(second.resolve(file)).hasContent("changed");
    Files.writeString(record, "left");
    Files.writeString(second.resolve(file), "right");
    final String left = history.checkpoint(first, remote.url());
    final String right = history.checkpoint(second, remote.url());
    history.synchronize(first, remote, left);
    assertThatThrownBy(() -> history.synchronize(second, remote, right))
        .isInstanceOf(GitCheckoutException.class).hasMessageContaining("diverged");
    assertThat(second.resolve(file)).hasContent("right");
    assertThat(run(source, "symbolic-ref", "HEAD").output()).isEqualTo("refs/heads/test");
    Files.createDirectories(second.resolve(".canai/.ticket-work/pending"));
    assertThatThrownBy(() -> history.checkpoint(second, remote.url()))
        .isInstanceOf(IOException.class).hasMessageContaining("Waiting");
  }
}
