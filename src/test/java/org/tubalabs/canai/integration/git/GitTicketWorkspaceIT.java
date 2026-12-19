package org.tubalabs.canai.integration.git;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Optional;
import java.util.Set;
import java.util.function.Predicate;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.tubalabs.canai.integration.git.GitTicketRefs.Match;
import org.tubalabs.canai.integration.git.GitTicketRefs.Origin;
import org.tubalabs.canai.integration.git.GitTicketWorkspace.Checkout;

@Tag("manual-integration")
class GitTicketWorkspaceIT {
  @TempDir
  Path temporary;

  @Test
  void refreshPreservesCommittedWorkAndRefusesDirtyWork() throws IOException {
    final Path board = repository("refresh board");
    git(board, "config", "user.email", "tester@example.invalid");
    git(board, "config", "user.name", "Tester");
    final Path workspace = temporary.resolve("workspace");
    final String branch = "canai/CA-261218-ULYEVP";
    final String base = git(board, "rev-parse", "HEAD");
    final GitTicketWorkspace tickets = new GitTicketCli();
    final Checkout original = tickets.open(board, workspace, branch, base, true);
    Files.writeString(board.resolve("foundation"), "CA-261218-7E4A8B");
    git(board, "add", ".");
    git(board, "commit", "-m", "Publish foundation");
    final String testing = git(board, "rev-parse", "HEAD");
    Files.writeString(workspace.resolve("work"), "saved");
    assertThatThrownBy(() -> tickets.refresh(board, workspace, branch, testing, false,
        () -> {})).isInstanceOf(GitCheckoutException.class);
    assertThat(workspace.resolve("work")).hasContent("saved");
    final String work = tickets.publish(board, original, "Save work");
    tickets.refresh(board, workspace, branch, testing, false, () -> {});
    final Checkout updated = tickets.open(board, workspace, branch, testing, false);
    assertThat(updated.base()).isEqualTo(testing);
    assertThat(workspace.resolve("work")).hasContent("saved");
    assertThat(workspace.resolve("foundation")).hasContent("CA-261218-7E4A8B");
    assertThat(new GitMergeCli().includes(workspace, updated.head(), work)).isTrue();
    assertThat(git(board, "rev-parse", branch)).isEqualTo(work);
    assertThat(temporary).isDirectoryContaining("glob:**/previous-*");
  }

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

  @Test
  void readsBoardWorkspaceAndRemoteTicketRefsWithoutChangingThem() throws IOException {
    final Path board = repository("probe board");
    final Path workspace = repository("probe workspace");
    final Path remote = temporary.resolve("probe remote.git");
    git(board, "clone", "--bare", "--", board.toString(), remote.toString());
    final GitRemote access = new GitRemote(remote.toString(), Optional.empty(), Optional.empty());
    final GitTicketRefs probe = new GitTicketRefsCli();
    final String branch = "canai/CA-261206-ABCDEF";
    final String previous = branch + "_previous";
    final String shared = branch + "_shared";
    final Set<String> sharedBranches = Set.of(shared);
    final Predicate<String> owned = name -> name.equals(branch) || name.startsWith(branch + "_");

    git(board, "branch", shared);
    final String originalHead = git(board, "rev-parse", "HEAD");
    final String originalRefs = git(board, "show-ref");
    assertThat(probe.find(board, workspace, () -> access, owned, sharedBranches)).isEmpty();

    git(board, "branch", previous);
    assertThat(probe.find(board, workspace, () -> access, owned, sharedBranches))
        .contains(new Match(previous, Origin.BOARD));
    git(board, "update-ref", "-d", "refs/heads/" + previous);

    git(workspace, "branch", branch);
    assertThat(probe.find(board, workspace, () -> access, owned, sharedBranches))
        .contains(new Match(branch, Origin.WORKSPACE));
    git(workspace, "update-ref", "-d", "refs/heads/" + branch);

    git(remote, "update-ref", "refs/heads/" + branch, originalHead);
    assertThat(probe.find(board, temporary.resolve("absent"), () -> access, owned, sharedBranches))
        .contains(new Match(branch, Origin.REMOTE));
    git(remote, "update-ref", "-d", "refs/heads/" + branch);

    final String reservation = "refs/canai/bases/" + previous;
    git(board, "update-ref", reservation, originalHead);
    assertThat(probe.find(board, workspace, () -> access, owned, sharedBranches))
        .contains(new Match(previous, Origin.RESERVATION));
    assertThat(git(board, "rev-parse", reservation)).isEqualTo(originalHead);
    git(board, "update-ref", "-d", reservation);
    assertThat(git(board, "show-ref")).isEqualTo(originalRefs);
    assertThat(board.resolve(".git/FETCH_HEAD")).doesNotExist();
  }

  @Test
  void treatsUnreadableRefSourcesAsAnInconclusiveCheck() throws IOException {
    final Path board = repository("probe board");
    final Path unknownRemote = temporary.resolve("missing remote.git");
    final GitRemote access = new GitRemote(unknownRemote.toString(), Optional.empty(),
        Optional.empty());
    final GitTicketRefs probe = new GitTicketRefsCli();
    final Path invalidWorkspace = Files.createDirectory(board.resolve("broken checkout"));
    final Predicate<String> owned = "canai/CA-261206-ABCDEF"::equals;
    assertThatThrownBy(() -> probe.find(board, invalidWorkspace, () -> access, owned, Set.of()))
        .isInstanceOf(GitCheckoutException.class).hasMessageContaining("local ticket refs");
    assertThatThrownBy(() -> probe.find(board, temporary.resolve("absent"), () -> access,
        owned, Set.of())).isInstanceOf(GitCheckoutException.class)
        .hasMessageContaining("remote ticket heads");
  }

  private Path repository(String name) throws IOException {
    final Path directory = Files.createDirectory(temporary.resolve(name));
    git(directory, "init", "-b", "main");
    git(directory, "-c", "user.name=Canai test", "-c", "user.email=canai-test@example.invalid",
        "commit", "--allow-empty", "-m", "Start");
    return directory;
  }

  private static String git(Path directory, String... arguments) {
    return LocalGitCommand.run(directory, arguments).require("Git fixture");
  }
}
