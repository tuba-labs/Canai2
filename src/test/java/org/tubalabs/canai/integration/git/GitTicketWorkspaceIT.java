package org.tubalabs.canai.integration.git;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.tubalabs.canai.integration.git.GitTicketWorkspace.Checkout;

@Tag("manual-integration")
class GitTicketWorkspaceIT {
  @TempDir
  Path temporary;

  @Test
  void retainsAnInterruptedWorkspaceAndPublishesOnlyItsTicketBranch() throws IOException {
    final Path board = Files.createDirectory(temporary.resolve("board checkout"));
    git(board, "init", "-b", "main");
    git(board, "config", "user.email", "canai-test@example.invalid");
    git(board, "config", "user.name", "Canai test");
    Files.writeString(board.resolve("settings.txt"), "original");
    git(board, "add", "settings.txt");
    git(board, "commit", "-m", "Start");
    final String base = git(board, "rev-parse", "HEAD");
    final Path workspace = temporary.resolve("worktrees").resolve("ticket");
    final GitTicketWorkspace git = new GitTicketCli();
    final String branch = "canai/CA-261206-ABCDEF";
    final Checkout initial = git.open(board, workspace, branch, base, true);
    assertThat(initial.head()).isEqualTo(base);
    assertThatThrownBy(() -> git.publish(board, initial, "Nothing changed"))
        .isInstanceOf(GitCheckoutException.class).hasMessageContaining("no ticket commit");
    Files.writeString(workspace.resolve("settings.txt"), "implementation");
    final GitTicketWorkspace reopened = new GitTicketCli();
    final Checkout resume = reopened.open(board, workspace, branch, base, false);
    assertThat(Files.readString(resume.directory().resolve("settings.txt")))
        .isEqualTo("implementation");
    reopened.publish(board, resume, "Implement ticket");

    assertThat(git(board, "show", branch + ":settings.txt")).isEqualTo("implementation");
    assertThat(git(board, "rev-parse", "HEAD")).isEqualTo(base);
    assertThat(Files.readString(board.resolve("settings.txt"))).isEqualTo("original");
    Files.writeString(Files.createDirectories(workspace.resolve(".canai")).resolve("ticket.yml"),
        "unexpected");
    assertThatThrownBy(() -> reopened.publish(board, resume, "Protected changes"))
        .isInstanceOf(GitCheckoutException.class).hasMessageContaining("Canai board data");
  }

  private static String git(Path directory, String... arguments) {
    return LocalGitCommand.run(directory, arguments).require("Git fixture");
  }
}
