package org.tubalabs.canai.integration.git;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.Predicate;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.tubalabs.canai.integration.git.GitTicketRefs.Match;
import org.tubalabs.canai.integration.git.GitTicketRefs.Origin;
import org.tubalabs.canai.integration.git.GitTicketWorkspace.Checkout;
import org.tubalabs.canai.integration.git.GitTicketWorkspace.Pin;
import org.tubalabs.canai.integration.git.GitTicketWorkspace.Refresh;

@Tag("manual-integration")
class GitTicketWorkspaceIT {
  @TempDir
  Path temporary;

  @Test
  void failedSetupRetiresItsStageAndRetryKeepsThePin() throws IOException {
    final Path board = repository("retry");
    final Path root = Files.createDirectory(temporary.resolve("ticket"));
    final String branch = "canai/retry";
    final String head = git(board, "rev-parse", "HEAD");
    final WorkspacePool pool = new WorkspacePool(temporary, board, "local", 1,
        (source, path, parked) -> {});
    final Path workspace = root.resolve("workspace");
    // Block installation after a valid pin, without changing the ticket's original revision.
    final Path lock = Files.writeString(workspace, "preserve");
    assertThatThrownBy(() -> new GitTicketCli().open(board, workspace, branch, head, true,
        Optional.of(pool)))
        .isInstanceOf(GitCheckoutException.class);
    assertThat(lock).hasContent("preserve");
    Files.delete(lock);
    assertThat(root).isEmptyDirectory();
    assertThat(pool.directory()).doesNotExist();
    git(board, "-c", "user.name=Tester", "-c", "user.email=test@example.invalid", "commit",
        "--allow-empty", "-m", "Advance");
    final Checkout retry = new GitTicketCli().open(board, workspace, branch,
        git(board, "rev-parse", "HEAD"), false);
    assertThat(retry.base()).isEqualTo(head);
    assertThat(retry.head()).isEqualTo(head);
  }

  @Test
  void checkpointsSequentialWorkAndShelvesFailedEdits() throws IOException {
    final Path board = repository("sequence");
    git(board, "config", "user.email", "tester@example.invalid");
    git(board, "config", "user.name", "Tester");
    final Path directory = temporary.resolve("workspace");
    final String branch = "canai/CA-261220-ABC234";
    final String base = git(board, "rev-parse", "HEAD");
    final GitTicketWorkspace workspace = new GitTicketCli();
    final Checkout start = workspace.open(board, directory, branch, base, true);
    Files.writeString(directory.resolve("first"), "checked");
    final String first = workspace.checkpoint(board, start, "First receipt");
    assertThat(workspace.checkpoint(board, start, "First receipt")).isEqualTo(first);
    final Checkout next = workspace.open(board, directory, branch, base, false);
    assertThat(next.head()).isEqualTo(first);
    Files.writeString(directory.resolve("first"), "broken");
    Files.writeString(directory.resolve("partial"), "broken");
    workspace.isolateFailedItem(board, next);
    Files.writeString(directory.resolve("last"), "checked");
    final String last = workspace.checkpoint(board, next, "Last receipt");
    assertThat(git(board, "rev-parse", last + "^")).isEqualTo(first);
    assertThat(git(board, "show", last + ":first")).isEqualTo("checked");
    assertThat(git(board, "ls-tree", "--name-only", last)).doesNotContain("partial");
    final String merged = new GitMergeCli().integrated(board,
        new MergeRefs(branch, last, "test", base, Optional.empty()));
    assertThat(git(board, "rev-parse", merged + "^2")).isEqualTo(last);
    assertThat(git(board, "rev-parse", merged + "^2^")).isEqualTo(first);
    assertThat(git(board, "rev-parse", "HEAD")).isEqualTo(base);
  }

  @Test
  void repairsOnlyTheMissingTicketBaseAndVerifiesTheReworkedTree() throws IOException {
    final Path board = repository("repair");
    git(board, "config", "user.email", "tester@example.invalid");
    git(board, "config", "user.name", "Tester");
    final Path directory = temporary.resolve("workspace");
    final String branch = "canai/CA-261220-ABC234";
    final String base = git(board, "rev-parse", "HEAD");
    final GitTicketWorkspace workspace = new GitTicketCli();
    final Checkout original = workspace.open(board, directory, branch, base, true);
    git(directory, "update-ref", "-d", GitTicketCli.BASE);
    assertThatThrownBy(() -> workspace.verifyRepair(board, original))
        .isInstanceOf(GitCheckoutException.class);
    workspace.restoreBase(board, directory, branch);
    workspace.verifyRepair(board, original);
    assertThatThrownBy(() -> workspace.restoreBase(board, directory, branch))
        .isInstanceOf(GitCheckoutException.class);
    final Path source = Files.createDirectories(directory.resolve("src")).resolve("Region.java");
    Files.writeString(source, "String oldName;");
    final String head = workspace.publish(board, original, "Region");
    final Checkout saved = workspace.open(board, directory, branch, base, false);
    Files.writeString(board.resolve("other"), "Testing");
    git(board, "add", ".");
    git(board, "commit", "-m", "Testing");
    final String testing = git(board, "rev-parse", "HEAD");
    final Checkout rework = workspace.rework(board, saved,
        new MergeRefs(branch, head, "test", testing, Optional.empty()), testing);
    final String tree = workspace.repairIndex(directory);
    workspace.verifyRepair(board, rework);
    workspace.requireTicketSource(rework, "src/Region.java");
    assertThatThrownBy(() -> workspace.requireTicketSource(rework, "other"))
        .isInstanceOf(GitCheckoutException.class);
    Files.writeString(source, "String region;");
    workspace.verifyEdits(directory, List.of("src/Region.java"));
    workspace.verifyRepair(board, rework);
    assertThat(workspace.repairIndex(directory)).isEqualTo(tree);
    Files.writeString(directory.resolve("unrelated"), "Keep me");
    assertThatThrownBy(() -> workspace.verifyEdits(directory, List.of("src/Region.java")))
        .isInstanceOf(GitCheckoutException.class);
    assertThat(git(board, "rev-parse", "HEAD")).isEqualTo(testing);
  }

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
    final Refresh refresh = new Refresh(UUID.randomUUID(), testing, false);
    assertThatThrownBy(() -> tickets.refresh(board, workspace, branch, refresh,
        () -> {})).isInstanceOf(GitCheckoutException.class);
    assertThat(workspace.resolve("work")).hasContent("saved");
    final String work = tickets.publish(board, original, "Save work");
    tickets.refresh(board, workspace, branch, refresh, () -> {});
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

  @ParameterizedTest
  @ValueSource(strings = {"move", "reference", "restart", "conflict", "interrupted"})
  void failedRefreshPreservesPreviousCheckoutAndBase(String failure) throws IOException {
    final Path board = repository("board");
    git(board, "config", "user.email", "tester@example.invalid");
    git(board, "config", "user.name", "Tester");
    final Path workspace = temporary.resolve("workspace");
    final String branch = "canai/CA-261218-ULYEVP";
    final String base = git(board, "rev-parse", "HEAD");
    final String pin = GitRefNames.TICKET_BASES + branch;
    final GitTicketWorkspace tickets = new GitTicketCli();
    tickets.open(board, workspace, branch, base, true);
    Files.writeString(workspace.resolve("work"), "original work");
    git(workspace, "add", ".");
    git(workspace, "commit", "-m", "Implementation");
    final String work = git(workspace, "rev-parse", "HEAD");
    Files.writeString(board.resolve(failure.equals("conflict") ? "work" : "foundation"), "new");
    git(board, "add", ".");
    git(board, "commit", "-m", "Foundation");
    final String testing = git(board, "rev-parse", "HEAD");
    final Refresh request = new Refresh(UUID.randomUUID(), testing, false);
    final GitMerges merges = new GitMergeCli();
    for (final Pin input : tickets.pins(board, workspace, branch, Optional.empty())) {
      assertThat(merges.inspect(board, input, base, testing))
          .isEqualTo(GitMerges.Membership.OUTDATED);
    }
    if (failure.equals("move")) {
      Files.createFile(temporary.resolve("previous-" + request.id()));
    } else if (failure.equals("reference")) {
      Files.createFile(board.resolve(".git/" + pin + ".lock"));
    }
    final AtomicBoolean invoked = new AtomicBoolean();
    assertThatThrownBy(() -> tickets.refresh(board, workspace, branch, request, () -> {
      invoked.set(true);
      assertThat(git(board, "rev-parse", pin)).isEqualTo(testing);
      assertThat(workspace.resolve("foundation")).hasContent("new");
      if (failure.equals("interrupted")) {
        throw GitRefreshException.interrupted(new IOException("Uncertain journal"));
      }
      throw new IllegalStateException("Injected ticket persistence failure");
    })).isInstanceOf(GitCheckoutException.class);
    assertThat(invoked.get()).isEqualTo(Set.of("restart", "interrupted").contains(failure));
    if (failure.equals("interrupted")) {
      assertThat(git(board, "rev-parse", pin)).isEqualTo(testing);
      new GitTicketCli().recoverRefresh(board, workspace, branch, request);
    }
    assertThat(git(board, "rev-parse", pin)).isEqualTo(base);
    assertThat(git(workspace, "rev-parse", "HEAD")).isEqualTo(work);
    assertThat(workspace.resolve("work")).hasContent("original work");
    assertThat(git(workspace, "status", "--porcelain")).isEmpty();
  }

  @Test
  void restoresOriginalIfReplacementDisappearsBetweenMoves() throws IOException {
    final Path board = repository("board");
    final Path workspace = temporary.resolve("workspace");
    final String branch = "canai/CA-261218-ULYEVP";
    final String base = git(board, "rev-parse", "HEAD");
    final GitTicketWorkspace tickets = new GitTicketCli();
    final Checkout original = tickets.open(board, workspace, branch, base, true);
    final Refresh request = new Refresh(UUID.randomUUID(), base, false);
    final GitRefreshSwap swap = new GitRefreshSwap(board, workspace, branch, request);
    assertThatThrownBy(() -> swap.install(true, Optional.of(base), base, () -> {
      throw new AssertionError("Cannot restart without a replacement");
    })).isInstanceOf(GitCheckoutException.class);
    assertThat(workspace).isDirectory();
    assertThat(tickets.open(board, workspace, branch, base, false)).isEqualTo(original);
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
        owned, Set.of())).isInstanceOf(GitRemoteException.class)
        .hasMessageNotContaining(unknownRemote.toString());
  }

  @Test
  void agentMergesOnTheLatestTestingParentAndPushesToTheRegisteredOrigin() throws IOException {
    final Path board = repository("agent board");
    final String base = git(board, "rev-parse", "HEAD");
    git(board, "config", "user.name", "Tester");
    git(board, "config", "user.email", "tester@example.invalid");
    git(board, "branch", "qa");
    final String branch = "canai/CA-261224-ABCDEF";
    final Path directory = temporary.resolve("ticket workspace");
    final GitTicketWorkspace workspace = new GitTicketCli();
    workspace.open(board, directory, branch, base, true);
    workspace.configureOrigin(directory, board.toString(), Optional.empty(), "qa");
    Files.writeString(directory.resolve("feature.txt"), "done");
    git(directory, "add", "feature.txt");
    git(directory, "commit", "-m", "Feature");
    final String source = git(directory, "rev-parse", "HEAD");
    git(directory, "fetch", "origin");
    git(directory, "switch", "--detach", "origin/qa");
    git(directory, "merge", "--no-ff", "--no-edit", branch);
    git(board, "commit", "--allow-empty", "-m", "Another ticket");
    final String latest = git(board, "rev-parse", "HEAD");
    git(board, "update-ref", "refs/heads/qa", latest);
    assertThat(LocalGitCommand.run(directory, "push", "origin", "HEAD:refs/heads/qa").ok())
        .isFalse();
    git(directory, "fetch", "origin");
    git(directory, "switch", "--detach", "origin/qa");
    git(directory, "merge", "--no-ff", "--no-edit", branch);
    git(directory, "push", "origin", "HEAD:refs/heads/qa");
    git(directory, "switch", branch);
    assertThat(git(board, "rev-parse", "qa^1")).isEqualTo(latest);
    assertThat(git(board, "rev-parse", "qa^2")).isEqualTo(source);
    assertThat(git(board, "show", "qa:feature.txt")).isEqualTo("done");
    assertThat(workspace.open(board, directory, branch, latest, false).head()).isEqualTo(source);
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
