package org.tubalabs.canai.integration.git;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.tubalabs.canai.integration.git.LocalGitCommand.run;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Optional;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.tubalabs.canai.tools.ProgressReporter;

@Tag("manual-integration")
class GitBoardHistoryIT {
  @Test
  void dreamsUsePinnedArchiveChangesAndSourceBlobs(@TempDir Path root) throws IOException {
    run(root, "init", "-b", "test").require("Initialize");
    final GitDreamEvidence evidence = new GitDreamEvidence();
    final String first = ".canai/tickets_done/2026-12/CA-261218-ABC234";
    final String next = ".canai/tickets_done/2026-12/CA-261219-ABC235";
    Files.createDirectories(root.resolve(first));
    Files.writeString(root.resolve(first).resolve("ticket.yml"), "first");
    Files.writeString(root.resolve("example.md"), "Source");
    commit(root);
    final String initial = evidence.head(root);
    Files.createDirectories(root.resolve(next));
    Files.writeString(root.resolve(next).resolve("ticket.yml"), "next");
    Files.writeString(root.resolve(next).resolve("feedback.md"), "feedback");
    final Path dream = root.resolve(".canai/tickets_done/2026-12/CA-261219-ABC236");
    Files.createDirectories(dream);
    Files.writeString(dream.resolve("ticket.yml"), "type: \"DREAMING\"\n");
    commit(root);
    assertThat(evidence.archives(root, "", initial)).containsExactly(first);
    assertThat(evidence.archives(root, "", evidence.head(root))).containsExactly(first, next);
    assertThat(evidence.archives(root, initial, evidence.head(root))).containsExactly(next);
    assertThat(evidence.file(root, initial, "example.md")).isTrue();
    assertThat(evidence.file(root, initial, "missing")).isFalse();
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
