package org.tubalabs.canai.integration.git;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.spy;
import static org.mockito.Mockito.verify;

import java.io.IOException;
import java.io.Reader;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Optional;
import java.util.Properties;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.EnumSource;
import org.tubalabs.canai.integration.ai.preparation.Preparation.Phase;
import org.tubalabs.canai.integration.ai.preparation.PreparationTimer;
import org.tubalabs.canai.integration.git.GitMerges.Membership;
import org.tubalabs.canai.integration.git.GitTicketWorkspace.Checkout;
import org.tubalabs.canai.integration.git.GitTicketWorkspace.Pin;
import org.tubalabs.canai.tools.CanaiDirectory;

@Tag("manual-integration")
class GitMergeIT {
  private final GitMerges merges = new GitMergeCli();
  @TempDir
  Path root;
  private Path board;
  private Path server;
  private Path workspace;
  private GitRemote remote;
  private MergeRefs refs;

  @BeforeEach
  void setUp() throws IOException {
    board = Files.createDirectory(root.resolve("board"));
    server = Files.createDirectory(root.resolve("server.git"));
    workspace = root.resolve("isolated merge");
    git(server, "init", "--bare");
    remote = new GitRemote(server.toString(), Optional.empty(), Optional.empty());
    git(board, "init", "-b", "main");
    git(board, "config", "user.email", "tester@example.invalid");
    git(board, "config", "user.name", "Tester");
    Files.writeString(board.resolve("feature.txt"), "old\n");
    git(board, "add", ".");
    git(board, "commit", "-m", "Start");
    git(board, "branch", "test");
    git(board, "push", server.toString(), "main", "test");
    git(board, "switch", "-c", "canai/ticket");
    Files.writeString(board.resolve("feature.txt"), "new\n");
    git(board, "commit", "-am", "Implement");
    final String source = git(board, "rev-parse", "HEAD");
    git(board, "switch", "main");
    refs = new MergeRefs("canai/ticket", source, "test", merges.fetch(board, remote, "test"),
        Optional.empty());
  }

  @Test
  void changedTestingTipMatchesOfflineContract() {
    PublicationContract.changedTip(merges, new GitBranchCli(), board, remote, refs,
        () -> git(board, "push", server.toString(), "canai/ticket:refs/heads/test"));
  }

  @Test
  void verifiesResumedWorkAgainstItsOriginalBaseWhenTestingAdvances() throws IOException {
    final GitTicketWorkspace tickets = new GitTicketCli();
    final Checkout start = tickets.open(board, workspace, "canai/resume", refs.target(), true);
    tickets.verifyImplementation(board, start);
    Files.writeString(workspace.resolve("feature.txt"), "committed");
    git(workspace, "commit", "-am", "Ticket work");
    final String head = git(workspace, "rev-parse", "HEAD");
    Files.writeString(workspace.resolve("feature.txt"), "staged");
    git(workspace, "add", "feature.txt");
    Files.writeString(workspace.resolve("feature.txt"), "unstaged");
    Files.writeString(workspace.resolve("draft"), "untracked");
    git(board, "push", server.toString(), "canai/ticket:refs/heads/test");
    final String advanced = merges.fetch(board, remote, "test");
    assertThat(advanced).isNotEqualTo(start.base());
    final Checkout resumed = tickets.open(board, workspace, start.branch(), advanced, false);
    tickets.verifyImplementation(board, resumed);
    assertThat(resumed.base()).isEqualTo(start.base());
    assertThat(resumed.head()).isEqualTo(head);
    assertThat(git(workspace, "show", "HEAD:feature.txt")).isEqualTo("committed");
    assertThat(git(workspace, "show", ":feature.txt")).isEqualTo("staged");
    assertThat(workspace.resolve("feature.txt")).hasContent("unstaged");
    assertThat(workspace.resolve("draft")).hasContent("untracked");
  }

  @ParameterizedTest
  @EnumSource(value = GitFailure.class, names = {"WRONG_BRANCH", "DETACHED_HEAD",
      "IMPLEMENTATION_HEAD_CHANGED", "BASE_CHANGED", "BASE_MISSING", "BASE_NOT_INCLUDED"})
  void rejectsCheckoutDriftWithoutDiscardingWork(GitFailure failure) throws IOException {
    final GitTicketWorkspace tickets = new GitTicketCli();
    final Checkout start = tickets.open(board, workspace, "canai/check", refs.target(), true);
    final String pin = GitRefNames.TICKET_BASES + start.branch();
    final Checkout prepared;
    if (failure == GitFailure.BASE_NOT_INCLUDED) {
      git(workspace, "fetch", board.toString(), refs.source());
      git(workspace, "update-ref", GitTicketCli.BASE, refs.source());
      git(board, "update-ref", pin, refs.source());
      prepared = tickets.open(board, workspace, start.branch(), refs.target(), false);
    } else {
      prepared = start;
      switch (failure) {
        case WRONG_BRANCH -> git(workspace, "switch", "-c", "other");
        case DETACHED_HEAD -> git(workspace, "switch", "--detach");
        case IMPLEMENTATION_HEAD_CHANGED -> git(workspace, "commit", "--allow-empty", "-m", "Hook");
        case BASE_CHANGED -> git(board, "update-ref", pin, refs.source());
        case BASE_MISSING -> git(workspace, "update-ref", "-d", GitTicketCli.BASE);
        default -> throw new AssertionError(failure);
      }
    }
    Files.writeString(workspace.resolve("feature.txt"), "keep");
    Files.writeString(workspace.resolve("draft"), "unfinished");
    final String head = git(workspace, "rev-parse", "HEAD");
    assertThatThrownBy(() -> tickets.verifyImplementation(board, prepared))
        .isInstanceOfSatisfying(GitOperationException.class,
            error -> assertThat(error.failure()).isEqualTo(failure));
    assertThat(git(workspace, "rev-parse", "HEAD")).isEqualTo(head);
    assertThat(workspace.resolve("feature.txt")).hasContent("keep");
    assertThat(workspace.resolve("draft")).hasContent("unfinished");
  }

  @Test
  void combinesTestingAndTicketBeforePublicationAndReconcilesLostAcknowledgement()
      throws IOException {
    final GitTicketWorkspace tickets = new GitTicketCli();
    final Checkout ticket = tickets.open(board, workspace, refs.sourceBranch(),
        refs.target(), false);
    Files.writeString(board.resolve("feature.txt"), "other\n");
    Files.writeString(board.resolve("other.txt"), "keep\n");
    git(board, "add", ".");
    git(board, "commit", "-m", "Other implementation");
    git(board, "push", server.toString(), "HEAD:refs/heads/test");
    final String target = merges.fetch(board, remote, "test");
    final Checkout conflict = tickets.rework(board, ticket, refs, target);
    assertThat(tickets.pending(workspace)).contains(target);
    final String unmerged = git(workspace, "ls-files", "-u");
    assertThat(unmerged).isNotEmpty();
    tickets.verifyImplementation(board, conflict);
    assertThat(git(workspace, "ls-files", "-u")).isEqualTo(unmerged);
    final Path mergeHead = workspace.resolve(".git/MERGE_HEAD");
    final String original = Files.readString(mergeHead);
    Files.writeString(mergeHead, ticket.head() + "\n");
    assertThatThrownBy(() -> tickets.verifyImplementation(board, conflict))
        .isInstanceOfSatisfying(GitOperationException.class, error -> {
          assertThat(error.failure()).isEqualTo(GitFailure.REWORK_PENDING);
          assertThat(error.expectedRevision()).contains(target);
          assertThat(error.observedRevision()).contains(ticket.head());
        });
    assertThat(git(workspace, "rev-parse", "MERGE_HEAD")).isEqualTo(ticket.head());
    Files.writeString(mergeHead, target + "\n" + ticket.head() + "\n");
    assertThatThrownBy(() -> tickets.verifyImplementation(board, conflict))
        .isInstanceOf(GitCheckoutException.class);
    Files.delete(mergeHead);
    assertThatThrownBy(() -> tickets.verifyImplementation(board, conflict))
        .isInstanceOfSatisfying(GitOperationException.class,
            error -> assertThat(error.failure()).isEqualTo(GitFailure.REWORK_MISSING));
    Files.writeString(mergeHead, original);
    assertThat(git(workspace, "ls-files", "-u")).isEqualTo(unmerged);
    Files.writeString(workspace.resolve("feature.txt"), "combined\n");
    tickets.verifyImplementation(board, conflict);
    assertThat(workspace.resolve("feature.txt")).hasContent("combined");
    Files.writeString(workspace.resolve("fixture.txt"), "combined expectation\n");
    final String source = tickets.publish(board, conflict, "Combine and update fixture");
    final Checkout incorporated = tickets.rework(board,
        tickets.open(board, workspace, ticket.branch(), target, false), refs, target);
    assertThat(incorporated.reworkTarget()).contains(target);
    assertThat(tickets.pending(workspace)).isEmpty();
    tickets.verifyImplementation(board, incorporated);
    final MergeRefs combined = new MergeRefs(ticket.branch(), source, "test", target,
        Optional.empty());
    final String result = merges.integrated(board, combined);
    final GitRemote uncertain = spy(remote);
    doAnswer(call -> {
      call.callRealMethod();
      throw new GitCheckoutException("lost acknowledgement");
    }).when(uncertain).run(any(), any(), eq("Publish verified changes"));
    merges.publish(board, uncertain, combined, result);
    merges.publish(board, uncertain, combined, result);
    verify(uncertain).run(any(), any(), eq("Publish verified changes"));
    assertThat(git(server, "rev-parse", "test")).isEqualTo(result);
    assertThat(git(server, "show", "-s", "--format=%P", result)).isEqualTo(target + " " + source);
    assertThat(git(server, "show", "test:other.txt")).isEqualTo("keep");
    assertThat(git(server, "show", "test:feature.txt")).isEqualTo("combined");
    assertThat(git(server, "show", "test:fixture.txt")).isEqualTo("combined expectation");
    assertThat(git(server, "rev-parse", "main")).isEqualTo(refs.target());
    assertThat(git(server, "tag")).isEmpty();
  }

  @Test
  void microPublishesTheReviewedTreeOnceAndRecoversAfterPublication() throws IOException {
    final GitTicketWorkspace tickets = new GitTicketCli();
    final Checkout checkout = tickets.open(board, root.resolve("ticket"), "canai/micro",
        refs.target(), true);
    Files.writeString(checkout.directory().resolve("save button.css"), "button { color: blue; }");
    Files.writeString(checkout.directory().resolve("icon.svg"), "<svg/>");
    final String source = tickets.publish(board, checkout, "Colour and icon");
    assertThat(tickets.changedFiles(board, checkout.base(), source))
        .containsExactlyInAnyOrder("icon.svg", "save button.css");
    final MergeRefs micro = new MergeRefs(checkout.branch(), source, "test", checkout.base(),
        Optional.empty());
    merges.open(board, workspace, micro);
    assertThat(merges.hasConflicts(workspace)).isFalse();
    final String verified = merges.verify(board, workspace, micro, List.of());
    assertThat(git(server, "rev-parse", "test")).isEqualTo(checkout.base());
    merges.publish(board, remote, micro, verified);
    merges.open(board, workspace, micro);
    assertThat(merges.verify(board, workspace, micro, List.of())).isEqualTo(verified);
    merges.publish(board, remote, micro, verified);
    assertThat(git(server, "rev-parse", "test")).isEqualTo(verified);
    assertThat(git(server, "show", "test:icon.svg")).isEqualTo("<svg/>");
    assertThat(git(server, "rev-parse", "main")).isEqualTo(checkout.base());
  }

  @Test
  void preparesMissingMergeOnceWithoutPublishingOrReplacingExistingWork() throws IOException {
    merges.repairCheckout(board, workspace, refs);
    assertThat(git(workspace, "rev-parse", "HEAD")).isEqualTo(refs.target());
    assertThat(git(workspace, "rev-parse", "MERGE_HEAD")).isEqualTo(refs.source());
    Files.writeString(workspace.resolve("feature.txt"), "Keep my work");
    assertThatThrownBy(() -> merges.repairCheckout(board, workspace, refs))
        .isInstanceOf(GitCheckoutException.class);
    assertThat(workspace.resolve("feature.txt")).hasContent("Keep my work");
    assertThat(git(server, "rev-parse", "test")).isEqualTo(refs.target());
  }

  @Test
  void onlyAnOlderTestingBaseCanAuthorizeAutomaticRefresh() {
    final Pin fork = Pin.testing(board, refs.source());
    git(board, "commit", "--allow-empty", "-m", "Independent testing history");
    final String testing = git(board, "rev-parse", "HEAD");
    assertThat(merges.inspect(board, fork, refs.target(), testing)).isEqualTo(Membership.INVALID);
    assertThat(merges.inspect(board, Pin.testing(board, refs.target()), refs.target(), testing))
        .isEqualTo(GitMerges.Membership.OUTDATED);
    assertThat(merges.inspect(board, new Pin(board, refs.source()), refs.target(), testing))
        .isEqualTo(GitMerges.Membership.OUTDATED);
  }

  @Test
  void allowsExternalRevertOnlyWhileVerifiedMergeRemainsInHistory() throws IOException {
    merges.open(board, workspace, refs);
    final String verified = merges.verify(board, workspace, refs, List.of());
    git(board, "switch", "-c", "fixture", verified);
    Files.writeString(board.resolve("other.txt"), "sibling");
    git(board, "add", ".");
    git(board, "commit", "-m", "Sibling");
    final String later = git(board, "rev-parse", "HEAD");
    assertThat(merges.testing(board, later, refs.target(), verified))
        .isEqualTo(Membership.RETAINED);
    git(board, "revert", "--no-edit", "-m", "1", verified);
    final String reverted = git(board, "rev-parse", "HEAD");
    assertThat(merges.includes(board, reverted, verified)).isTrue();
    assertThat(merges.testing(board, reverted, refs.target(), verified))
        .isEqualTo(Membership.RETAINED);
    assertThat(merges.inspect(board, new Pin(board, reverted), refs.target(), verified))
        .isEqualTo(Membership.RETAINED);
    assertThat(merges.testing(board, reverted, verified, verified)).isEqualTo(Membership.INVALID);
    assertThat(merges.testing(board, reverted, later, verified)).isEqualTo(Membership.INVALID);
    assertThat(merges.testing(board, refs.target(), refs.target(), verified))
        .isEqualTo(Membership.MISSING);
  }

  @ParameterizedTest
  @CsvSource({
      "CA-261219-NNJYFG, NotificationProvider.java, Discord",
      "CA-261219-ZKMQ8C, NotificationEvents.java, ManualTest"
  })
  void ticketEditsAFileIntroducedByItsVerifiedPrerequisite(String ticket, String file,
      String feature) throws IOException {
    git(board, "switch", "-c", "canai/CA-261219-GHE6VE");
    Files.writeString(board.resolve(file), "Blog\n");
    git(board, "add", file);
    git(board, "commit", "-m", "Notification foundation");
    git(board, "switch", "test");
    git(board, "merge", "--no-ff", "--no-edit", "canai/CA-261219-GHE6VE");
    final String verified = git(board, "rev-parse", "HEAD");
    final String branch = "canai/" + ticket;
    final GitTicketWorkspace tickets = new GitTicketCli();
    final Checkout original = tickets.open(board, workspace, branch, verified, true);
    Files.writeString(workspace.resolve(file), "Blog and " + feature + "\n");
    final String work = tickets.publish(board, original, "Extend notification support");
    for (final Pin pin : tickets.pins(board, workspace, branch, Optional.empty())) {
      assertThat(merges.inspect(board, pin, refs.target(), verified))
          .isEqualTo(GitMerges.Membership.RETAINED);
    }
    assertThat(merges.testing(board, work, refs.target(), verified))
        .isEqualTo(Membership.RETAINED);
    git(board, "merge", "--no-ff", "--no-edit", branch);
    assertThat(merges.testing(board, git(board, "rev-parse", "HEAD"), refs.target(), verified))
        .isEqualTo(Membership.RETAINED);
  }

  @Test
  void retainsAncestryAfterReplacementEmptyingAndDeletion() throws IOException {
    git(board, "switch", "canai/ticket");
    Files.writeString(board.resolve("added.txt"), "foundation");
    git(board, "add", ".");
    git(board, "commit", "-m", "Add a second change");
    git(board, "switch", "test");
    git(board, "merge", "--no-ff", "--no-edit", "canai/ticket");
    final String verified = git(board, "rev-parse", "HEAD");
    Files.writeString(board.resolve("feature.txt"), "extended");
    git(board, "commit", "-am", "Extend the same line");
    final String later = git(board, "rev-parse", "HEAD");
    assertThat(merges.testing(board, later, refs.target(), verified))
        .isEqualTo(Membership.RETAINED);
    for (final String replacement : List.of("replacement", "")) {
      Files.writeString(board.resolve("added.txt"), replacement);
      git(board, "commit", "-am", "Replace the introduced file");
      final String head = git(board, "rev-parse", "HEAD");
      assertThat(merges.testing(board, head, refs.target(), verified))
          .isEqualTo(Membership.RETAINED);
      assertThat(merges.inspect(board, new Pin(board, head), refs.target(), verified))
          .isEqualTo(Membership.RETAINED);
    }
    git(board, "rm", "added.txt");
    git(board, "commit", "-m", "Remove the introduced file");
    assertThat(merges.testing(board, git(board, "rev-parse", "HEAD"), refs.target(), verified))
        .isEqualTo(Membership.RETAINED);
    assertThat(merges.inspect(board, new Pin(board, "a".repeat(40)), refs.target(), verified))
        .isEqualTo(Membership.UNAVAILABLE);
  }

  @Test
  void acceptsRenamesAndRemovalOfTheOriginalDeclaration() throws IOException {
    final String verified = foundation();
    git(board, "mv", "DeviceTokenRejected.kt", "Rejection.kt");
    git(board, "commit", "-m", "Move file");
    final String moved = git(board, "rev-parse", "HEAD");
    assertThat(merges.testing(board, moved, refs.target(), verified))
        .isEqualTo(Membership.RETAINED);
    git(board, "rm", "Rejection.kt");
    Files.writeString(board.resolve("RequestDeclined.kt"),
        "package example\nclass Other\nclass DeviceTokenRejected : RuntimeException()\n");
    git(board, "add", ".");
    git(board, "commit", "-m", "Move declaration into another file");
    final String relocated = git(board, "rev-parse", "HEAD");
    assertThat(merges.inspect(board, new Pin(board, relocated), refs.target(), verified))
        .isEqualTo(Membership.RETAINED);
    git(board, "mv", "RequestDeclined.kt", "Example.md");
    git(board, "commit", "-m", "Only a documentation example remains");
    assertThat(merges.testing(board, git(board, "rev-parse", "HEAD"), refs.target(), verified))
        .isEqualTo(Membership.RETAINED);
  }

  @Test
  void bxhw8hRelocationAndUle5heRemovalPublishThroughOrdinaryMerges() throws IOException {
    final String verified = foundation();
    git(board, "commit", "--allow-empty", "-m", "Intervening prerequisite");
    final String testing = git(board, "rev-parse", "HEAD");
    final String branch = "canai/CA-261220-BXHW8H";
    final GitTicketWorkspace tickets = new GitTicketCli();
    final Checkout checkout = tickets.open(board, workspace, branch, testing, true);
    Files.delete(workspace.resolve("DeviceTokenRejected.kt"));
    Files.writeString(workspace.resolve("RequestDeclined.kt"),
        "package example\nopen class RequestDeclined : RuntimeException()\n"
            + "class DeviceTokenRejected : RequestDeclined()\n");
    Files.writeString(workspace.resolve("feature.txt"), "extended\n");
    final String work = tickets.publish(board, checkout, "Move and specialize rejection");
    assertThat(merges.inspect(board, new Pin(workspace, work), refs.target(), verified))
        .isEqualTo(Membership.RETAINED);
    final String relocated = publish(branch, work, testing);
    assertThat(merges.testing(board, relocated, refs.target(), verified))
        .isEqualTo(Membership.RETAINED);

    final String cleanup = "canai/CA-261220-ULE5HE";
    final Path directory = root.resolve("cleanup");
    final Checkout original = tickets.open(board, directory, cleanup, relocated, true);
    Files.delete(directory.resolve("MatrixRuntime.kt"));
    final String source = tickets.publish(board, original, "Remove obsolete Matrix runtime");
    Files.writeString(board.resolve("other.txt"), "independent work");
    git(board, "add", ".");
    git(board, "commit", "-m", "Unrelated work while the implementation awaits merge");
    final String advanced = git(board, "rev-parse", "HEAD");
    for (final Pin pin : tickets.pins(board, directory, cleanup, Optional.empty())) {
      assertThat(merges.inspect(board, pin, refs.target(), verified))
          .isEqualTo(Membership.RETAINED);
      assertThat(merges.inspect(board, pin, testing, relocated)).isEqualTo(Membership.RETAINED);
    }
    final String result = publish(cleanup, source, advanced);
    assertThat(merges.testing(board, result, refs.target(), verified))
        .isEqualTo(Membership.RETAINED);
    assertThat(git(server, "ls-tree", "--name-only", "test"))
        .contains("other.txt", "RequestDeclined.kt").doesNotContain("MatrixRuntime.kt");
  }

  private String publish(String branch, String work, String target) {
    git(board, "push", server.toString(), "test");
    final MergeRefs inputs = new MergeRefs(branch, work, "test", target, Optional.empty());
    final Path directory = root.resolve("merge-" + target);
    merges.open(board, directory, inputs);
    final String result = merges.verify(board, directory, inputs, List.of());
    merges.publish(board, remote, inputs, result);
    assertThat(git(server, "rev-parse", "test")).isEqualTo(result);
    return result;
  }

  private String foundation() throws IOException {
    git(board, "switch", "canai/ticket");
    Files.writeString(board.resolve("MatrixRuntime.kt"), "package example\nclass MatrixRuntime\n");
    Files.writeString(board.resolve("DeviceTokenRejected.kt"),
        "package example\nclass DeviceTokenRejected : RuntimeException()\n");
    git(board, "add", ".");
    git(board, "commit", "-m", "CA-261220-4FPPLD");
    git(board, "switch", "test");
    git(board, "merge", "--no-ff", "--no-edit", "canai/ticket");
    return git(board, "rev-parse", "HEAD");
  }

  @Test
  void fetchesLatestTestingWithoutChangingBoardFilesAndPinsDesignAcrossResumes()
      throws IOException {
    final GitBranchSync sync = new GitBranchCli();
    final GitTicketWorkspace tickets = new GitTicketCli();
    final Path data = Files.createDirectories(board.resolve(CanaiDirectory.NAME))
        .resolve("board-settings.yml");
    Files.writeString(data, "local settings");
    final String original = refs.target();
    git(board, "push", server.toString(), "main:refs/heads/deploy",
        "canai/ticket:refs/heads/test");
    final GitBranchSync.Heads heads = sync.refresh(board, remote, "test");
    assertThat(heads.testing()).contains(refs.source());
    assertThat(git(board, "rev-parse", "refs/remotes/origin/test")).isEqualTo(refs.source());
    final String branch = "canai/CA-261216-ABC123";
    final GitTicketWorkspace.Checkout design = tickets.open(board, workspace, branch,
        heads.testing().orElseThrow(), true);
    assertThat(design.base()).isEqualTo(refs.source());
    assertThat(Files.readAllLines(workspace.resolve("feature.txt"))).containsExactly("new");
    assertThat(git(board, "rev-parse", "HEAD")).isEqualTo(original);
    assertThat(Files.readString(data)).isEqualTo("local settings");
    assertThat(Files.readAllLines(board.resolve("feature.txt"))).containsExactly("old");

    git(server, "update-ref", "refs/heads/test", original);
    final String newer = sync.refresh(board, remote, "test")
        .testing().orElseThrow();
    assertThat(newer).isEqualTo(original);
    assertThat(tickets.open(board, workspace, branch, newer, false)).isEqualTo(design);
    assertThatThrownBy(() -> tickets.open(board, workspace, branch, newer, true))
        .isInstanceOf(GitCheckoutException.class);
    assertThat(tickets.open(board, root.resolve("another"), "canai/next", newer, true).head())
        .isEqualTo(newer);
    git(server, "update-ref", "-d", "refs/heads/deploy");
    assertThat(sync.refresh(board, remote, "test").testing()).contains(newer);
    assertThat(sync.refresh(board, remote, "absent").testing()).isEmpty();
  }

  @Test
  void reworkRetainsBothHistoriesAndPublishesThroughNormalVerification() throws IOException {
    final GitTicketWorkspace tickets = new GitTicketCli();
    final String branch = refs.sourceBranch();
    final Checkout source = tickets.open(board, workspace, branch, refs.target(), false);
    Files.writeString(board.resolve("feature.txt"), "testing\n");
    git(board, "commit", "-am", "Another ticket");
    git(board, "push", server.toString(), "HEAD:refs/heads/test");
    final String target = merges.fetch(board, remote, "test");

    Files.writeString(workspace.resolve("feature.txt"), "uncommitted");
    assertThatThrownBy(() -> tickets.rework(board, source, refs, target))
        .isInstanceOf(GitCheckoutException.class);
    assertThat(Files.readString(workspace.resolve("feature.txt"))).isEqualTo("uncommitted");
    git(workspace, "restore", "feature.txt");
    final Checkout pending = tickets.rework(board, source, refs, target);
    assertThat(pending.reworkTarget()).contains(target);
    assertThat(git(workspace, "rev-parse", "MERGE_HEAD")).isEqualTo(target);
    assertThatThrownBy(() -> tickets.publish(board, pending, "Still unresolved"))
        .isInstanceOf(GitCheckoutException.class).hasMessageContaining("conflict markers");
    assertThat(git(workspace, "rev-parse", "HEAD")).isEqualTo(refs.source());
    Files.writeString(workspace.resolve("feature.txt"), "combined\n");
    final Checkout resumed = tickets.rework(board, source, refs, refs.target());
    assertThat(resumed).isEqualTo(pending);
    final String corrected = tickets.publish(board, resumed, "Resolve build conflict");
    assertThat(git(board, "show", "-s", "--format=%P", corrected))
        .isEqualTo(refs.source() + " " + target);
    assertThat(git(server, "rev-parse", "test")).isEqualTo(target);

    final MergeRefs retry = new MergeRefs(branch, corrected, "test", target, Optional.empty());
    final Path fresh = root.resolve("reworked merge");
    merges.open(board, fresh, retry);
    final String verified = merges.verify(board, fresh, retry, List.of());
    merges.publish(board, remote, retry, verified);
    assertThat(git(server, "show", "test:feature.txt")).isEqualTo("combined");
    assertThat(git(server, "rev-parse", "main")).isEqualTo(refs.target());
  }

  @Test
  void onlyImplementationReworkCanAdaptAnUnconflictedTestFixture() throws IOException {
    final String fixture = "test.properties";
    Files.writeString(board.resolve(fixture), "old=enabled\n");
    assertFeatureEnabled(board);
    git(board, "add", fixture);
    git(board, "commit", "-m", "Test that the configured feature is enabled");
    git(board, "push", server.toString(), "HEAD:refs/heads/test");
    final String target = merges.fetch(board, remote, "test");
    final MergeRefs failed = new MergeRefs(refs.sourceBranch(), refs.source(), "test", target,
        Optional.empty());
    merges.open(board, workspace, failed);
    assertThat(git(workspace, "ls-files", "-u")).isEmpty();
    assertThatThrownBy(() -> assertFeatureEnabled(workspace)).isInstanceOf(AssertionError.class);

    Files.writeString(workspace.resolve(fixture), "new=enabled\n");
    assertFeatureEnabled(workspace);
    assertThatThrownBy(() -> merges.verify(board, workspace, failed, List.of()))
        .isInstanceOf(GitCheckoutException.class).hasMessageContaining("conflict set");
    assertThat(git(server, "rev-parse", "test")).isEqualTo(target);

    final GitTicketWorkspace tickets = new GitTicketCli();
    final Path implementation = root.resolve("ticket");
    final Checkout source = tickets.open(board, implementation, refs.sourceBranch(), target, false);
    final Checkout rework = tickets.rework(board, source, failed, target);
    Files.writeString(implementation.resolve(fixture), "new=enabled\n");
    assertFeatureEnabled(implementation);
    final String corrected = tickets.publish(board, rework, "Adapt fixture to renamed feature");
    final MergeRefs retry = new MergeRefs(refs.sourceBranch(), corrected, "test", target,
        Optional.empty());
    final Path fresh = root.resolve("retry");
    merges.open(board, fresh, retry);
    assertFeatureEnabled(fresh);
    merges.publish(board, remote, retry, merges.verify(board, fresh, retry, List.of()));
    assertThat(git(server, "show", "test:" + fixture)).isEqualTo("new=enabled");
  }

  private static void assertFeatureEnabled(Path directory) throws IOException {
    final Properties fixture = new Properties();
    try (final Reader reader = Files.newBufferedReader(directory.resolve("test.properties"))) {
      fixture.load(reader);
    }
    final String feature = Files.readString(directory.resolve("feature.txt")).strip();
    assertThat(fixture.getProperty(feature)).isEqualTo("enabled");
  }

  @Test
  void fetchesOnlyTheTestingBranchOnNewAndResumedMerges() {
    merges.open(board, workspace, refs);
    checkAgentFetch(workspace, refs.target());

    // A checkout prepared by an older Canai may still follow the remote's default branch.
    git(workspace, "config", "remote.origin.followRemoteHEAD", "always");
    merges.open(board, workspace, refs);
    checkAgentFetch(workspace, refs.target());
    assertThat(git(workspace, "rev-parse", "MERGE_HEAD")).isEqualTo(refs.source());
  }

  private void checkAgentFetch(Path directory, String target) {
    git(directory, "-c", "fetch.followRemoteHEAD=always", "fetch", "--no-tags",
        "--no-auto-maintenance", "--no-write-fetch-head", "origin");
    assertThat(git(directory, "rev-parse", "refs/remotes/origin/test")).isEqualTo(target);
    assertThat(git(directory, "for-each-ref", "refs/remotes/origin/HEAD")).isEmpty();
  }

  @Test
  void refreshesTheSharedBoardWithoutDeploymentOrOverwritingLocalWork() throws IOException {
    final GitInvestigation refresh = new GitTestingCheckout();
    final Path data = Files.createDirectories(board.resolve(CanaiDirectory.NAME));
    Files.writeString(data.resolve("keep.md"), "local ticket");
    final PreparationTimer timer = new PreparationTimer();
    assertThat(refresh.refresh(board, remote, "test", timer)).isEqualTo(refs.target());
    assertThat(timer.snapshot("INVESTIGATION", Optional.empty()).milliseconds())
        .containsKeys(Phase.FETCH, Phase.SYNC);
    assertThat(git(board, "branch", "--show-current")).isEqualTo("test");
    git(board, "push", server.toString(), "canai/ticket:refs/heads/test");
    Files.writeString(board.resolve("feature.txt"), "local change");
    assertThatThrownBy(() -> refresh.refresh(board, remote, "test"))
        .isInstanceOf(GitCheckoutException.class);
    assertThat(Files.readString(board.resolve("feature.txt"))).isEqualTo("local change");
    git(board, "restore", "feature.txt");
    assertThat(refresh.refresh(board, remote, "test")).isEqualTo(refs.source());
    assertThat(Files.readString(board.resolve("feature.txt")).strip()).isEqualTo("new");
    assertThat(Files.readString(data.resolve("keep.md"))).isEqualTo("local ticket");
  }

  @Test
  void scopesWorkflowAccessToTheVerifiedTreeDifference() throws IOException {
    assertThat(merges.changesWorkflows(board, refs.target(), refs.source())).isFalse();
    final Path directory = Files.createDirectories(board.resolve(".github/workflows"));
    final Path workflow = directory.resolve("build.yml");
    Files.writeString(workflow, "name: fixture\n");
    git(board, "add", ".");
    git(board, "commit", "-m", "Add workflow");
    final String added = git(board, "rev-parse", "HEAD");
    assertThat(merges.changesWorkflows(board, refs.target(), added)).isTrue();
    Files.writeString(workflow, "name: verify\n");
    git(board, "commit", "-am", "Edit workflow");
    final String edited = git(board, "rev-parse", "HEAD");
    assertThat(merges.changesWorkflows(board, added, edited)).isTrue();
    git(board, "mv", ".github/workflows/build.yml", ".github/workflows/check.yaml");
    git(board, "commit", "-m", "Rename workflow");
    final String renamed = git(board, "rev-parse", "HEAD");
    assertThat(merges.changesWorkflows(board, edited, renamed)).isTrue();
    git(board, "mv", ".github/workflows/check.yaml", ".github/check.yaml");
    git(board, "commit", "-m", "Move out of workflows");
    final String moved = git(board, "rev-parse", "HEAD");
    assertThat(merges.changesWorkflows(board, renamed, moved)).isTrue();
    assertThat(merges.changesWorkflows(board, moved, renamed)).isTrue();
    assertThat(merges.changesWorkflows(board, refs.target(), moved)).isFalse();
    assertThat(merges.changesWorkflows(board, added, refs.target())).isTrue();
    assertThatThrownBy(() -> merges.changesWorkflows(board, renamed, "0".repeat(40)))
        .isInstanceOf(GitCommandException.class);
  }

  @Test
  void confirmationRechecksTheMergeAndNeverWritesToTheRemote() {
    merges.open(board, workspace, refs);
    final String verified = merges.verify(board, workspace, refs, List.of());
    assertThatThrownBy(() -> merges.confirm(board, remote, refs, verified))
        .isInstanceOf(GitOperationException.class);
    assertThat(git(server, "rev-parse", "test")).isEqualTo(refs.target());
    merges.publish(board, remote, refs, verified);
    merges.confirm(board, remote, refs, verified);
    git(board, "commit", "--allow-empty", "-m", "Newer testing");
    git(board, "push", server.toString(), "HEAD:refs/heads/test");
    merges.confirm(board, remote, refs, verified);
    assertThat(git(server, "rev-parse", "test^")).isEqualTo(verified);
    git(board, "branch", "-f", refs.sourceBranch(), "HEAD");
    assertThatThrownBy(() -> merges.confirm(board, remote, refs, verified))
        .isInstanceOfSatisfying(GitOperationException.class,
            error -> assertThat(error.failure()).isEqualTo(GitFailure.SOURCE_CHANGED));
    assertThatThrownBy(() -> merges.publish(board, remote, refs, verified))
        .isInstanceOf(GitOperationException.class);
  }

  @Test
  void publishesOnlyVerifiedCommitsAndCanRecoverAfterAnAtomicRelease() {
    merges.open(board, workspace, refs);
    git(workspace, "fetch", "--no-tags", "--no-auto-maintenance", "--no-write-fetch-head",
        "origin");
    assertThat(git(workspace, "rev-parse", "origin/test")).isEqualTo(refs.target());
    assertThat(git(workspace, "remote", "get-url", "--push", "origin"))
        .isEqualTo("disabled://read-only");
    final String merged = merges.verify(board, workspace, refs, List.of());
    assertThat(merges.verify(board, workspace, refs, List.of())).isEqualTo(merged);
    merges.publish(board, remote, refs, merged);
    merges.publish(board, remote, refs, merged);
    assertThat(git(board, "branch", "--show-current")).isEqualTo("test");
    assertThat(git(board, "rev-parse", "HEAD")).isEqualTo(merged);
    assertThat(git(server, "show", "test:feature.txt")).isEqualTo("new");
    assertThat(git(server, "rev-parse", "main")).isEqualTo(refs.target());
    final MergeRefs release = new MergeRefs("test", merged, "canai-rc/one", merged,
        Optional.of("v1"));
    final Path promotion = root.resolve("promotion");
    merges.open(board, promotion, release);
    assertThat(merges.verify(board, promotion, release, List.of(merged))).isEqualTo(merged);
    merges.candidate(board, remote, release);
    merges.candidate(board, remote, release);
    assertThat(git(server, "rev-parse", "main")).isEqualTo(refs.target());
    assertThat(git(server, "rev-parse", "canai-rc/one")).isEqualTo(merged);
    assertThat(git(server, "tag", "--list")).isEmpty();
    git(board, "switch", "-c", "next", merged);
    git(board, "commit", "--allow-empty", "-m", "Later ticket");
    git(board, "push", server.toString(), "HEAD:refs/heads/test");
    merges.publish(board, remote, refs, merged);
    assertThat(git(board, "rev-parse", "origin/test")).isEqualTo(git(board, "rev-parse", "HEAD"));
    final String note = "canai_release_note_v1.md";
    merges.report(board, remote, release, true, note, "Approved\n");
    merges.report(board, remote, release, true, note, "Approved\n");
    final String first = git(server, "rev-parse", "canai-reports");
    assertThatThrownBy(() -> merges.report(board, remote, release, true, note, "Changed"))
        .isInstanceOf(GitCheckoutException.class);
    final MergeRefs rejected = new MergeRefs("test", merged, "canai-rc/two", merged,
        Optional.of("v2"));
    merges.candidate(board, remote, rejected);
    merges.report(board, remote, rejected, false, "rejected_rc_two.md", "Rejected\n");
    assertThat(git(server, "rev-parse", "canai-reports^")).isEqualTo(first);
    assertThat(git(server, "show", "canai-reports:" + note)).isEqualTo("Approved");
    assertThat(git(server, "show", "canai-reports:rejected_rc_two.md")).isEqualTo("Rejected");
    assertThat(git(server, "tag", "--list", "v2*")).isEmpty();
    assertThat(git(server, "rev-parse", "canai-rc/two")).isEqualTo(merged);
    assertThat(git(server, "rev-parse", "test")).isEqualTo(git(board, "rev-parse", "HEAD"));
    for (final String name : List.of("canai-rc/one", "refs/tags/v1", "refs/tags/v1-source")) {
      assertThat(git(server, "rev-parse", name)).isEqualTo(merged);
    }
    assertThat(git(board, "status", "--porcelain")).isEmpty();
  }

  @Test
  void rejectsFalseEvidenceDroppedChangesAndStalePublication() throws IOException {
    merges.open(board, workspace, refs);
    assertThatThrownBy(() -> merges.verify(board, workspace, refs, List.of(refs.target())))
        .isInstanceOf(GitCheckoutException.class);
    Files.writeString(workspace.resolve("feature.txt"), "old\n");
    git(workspace, "commit", "-am", "Pretend to merge");
    final String falseHead = git(workspace, "rev-parse", "HEAD");
    assertThatThrownBy(() -> merges.verify(board, workspace, refs, List.of(falseHead)))
        .isInstanceOfSatisfying(GitOperationException.class,
            error -> assertThat(error.failure()).isEqualTo(GitFailure.EMPTY_MERGE));
    final Path next = root.resolve("next");
    merges.open(board, next, refs);
    git(next, "commit", "-m", "Real merge");
    final String verified = merges.verify(board, next, refs,
        List.of(git(next, "rev-parse", "HEAD")));
    Files.writeString(board.resolve("other.txt"), "competing change\n");
    git(board, "add", "other.txt");
    git(board, "commit", "-m", "Someone else pushed");
    git(board, "push", server.toString(), "HEAD:refs/heads/test");
    assertThatThrownBy(() -> merges.publish(board, remote, refs, verified))
        .isInstanceOfSatisfying(GitOperationException.class, error -> {
          assertThat(error.failure()).isEqualTo(GitFailure.TARGET_CHANGED);
          assertThat(error.confirmedTargetChange(refs.target(), verified)).isTrue();
          assertThat(error.expectedRevision()).contains(refs.target());
          assertThat(error.observedRevision()).contains(git(server, "rev-parse", "test"));
        });
    assertThat(git(server, "rev-parse", "test")).isEqualTo(git(board, "rev-parse", "HEAD"));
    final MergeRefs latest = new MergeRefs(refs.sourceBranch(), refs.source(), "test",
        merges.fetch(board, remote, "test"), Optional.empty());
    final Path retry = root.resolve("retry");
    merges.open(board, retry, latest);
    final String updated = merges.verify(board, retry, latest, List.of());
    merges.publish(board, remote, latest, updated);
    assertThat(git(server, "show", "test:feature.txt")).isEqualTo("new");
    assertThat(git(server, "show", "test:other.txt")).isEqualTo("competing change");
  }

  @Test
  void rejectsExtraFilesEvenWhenTheExpectedChangesArePresent() throws IOException {
    merges.open(board, workspace, refs);
    Files.writeString(workspace.resolve("unrelated.txt"), "Surprise");
    git(workspace, "add", "unrelated.txt");
    git(workspace, "commit", "-m", "Unexpected content");
    assertThatThrownBy(() -> merges.verify(board, workspace, refs,
        List.of(git(workspace, "rev-parse", "HEAD"))))
        .isInstanceOf(GitCheckoutException.class).hasMessageContaining("conflict set");
    assertThat(git(server, "rev-parse", "test")).isEqualTo(refs.target());
  }

  @Test
  void allowsResolutionOnlyOnConflictedPathsAndRefusesMovedDeploymentHead() throws IOException {
    Files.writeString(board.resolve("feature.txt"), "other\n");
    git(board, "commit", "-am", "Conflicting test change");
    git(board, "push", server.toString(), "HEAD:refs/heads/test");
    final MergeRefs conflict = new MergeRefs(refs.sourceBranch(), refs.source(), "test",
        merges.fetch(board, remote, "test"), Optional.empty());
    merges.open(board, workspace, conflict);
    assertThat(merges.hasConflicts(workspace)).isTrue();
    Files.writeString(workspace.resolve("feature.txt"), "combined\n");
    final String verified = merges.verify(board, workspace, conflict, List.of());
    merges.publish(board, remote, conflict, verified);
    assertThat(git(server, "show", "test:feature.txt")).isEqualTo("combined");
    final MergeRefs stale = new MergeRefs("test", conflict.target(), "canai-rc/stale", conflict.target(),
        Optional.of("v2"));
    merges.candidate(board, remote, stale);
    git(board, "push", server.toString(), verified + ":refs/heads/canai-rc/stale");
    assertThatThrownBy(() -> merges.tag(board, remote, stale))
        .isInstanceOf(GitCheckoutException.class).hasMessageContaining("candidate");
    assertThat(git(server, "rev-parse", "canai-rc/stale")).isEqualTo(verified);
    assertThat(git(server, "tag", "--list")).isEmpty();
  }

  @Test
  void revertsAllIterationsWithoutDiscardingOtherTickets() throws IOException {
    merges.open(board, workspace, refs);
    final String first = merges.verify(board, workspace, refs, List.of());
    merges.publish(board, remote, refs, first);
    git(board, "switch", "canai/ticket");
    Files.writeString(board.resolve("feature.txt"), "corrected\n");
    git(board, "commit", "-am", "Correction");
    final MergeRefs fix = new MergeRefs(refs.sourceBranch(), git(board, "rev-parse", "HEAD"),
        "test", first, Optional.empty());
    final Path second = root.resolve("fix");
    merges.open(board, second, fix);
    final String corrected = merges.verify(board, second, fix, List.of());
    merges.publish(board, remote, fix, corrected);
    git(board, "switch", "-c", "other", corrected);
    Files.writeString(board.resolve("other.txt"), "keep\n");
    git(board, "add", ".");
    git(board, "commit", "-m", "Unrelated");
    git(board, "push", server.toString(), "HEAD:refs/heads/test");
    final MergeRefs undo = new MergeRefs(refs.sourceBranch(), corrected,
        "test", merges.fetch(board, remote, "test"), Optional.empty());
    final Path isolated = root.resolve("undo");
    final List<String> iterations = List.of(corrected, first);
    merges.openRevert(board, isolated, undo, iterations);
    checkAgentFetch(isolated, undo.target());
    final String reverted = merges.verifyRevert(board, isolated, undo, iterations, List.of());
    merges.publishRevert(board, remote, undo, reverted, iterations);
    assertThat(git(board, "rev-parse", "HEAD")).isEqualTo(reverted);
    assertThat(git(server, "show", "test:feature.txt")).isEqualTo("old");
    assertThat(git(server, "show", "test:other.txt")).isEqualTo("keep");
    assertThat(git(server, "rev-parse", "test^")).isEqualTo(undo.target());
  }

  private static String git(Path directory, String... args) {
    return LocalGitCommand.run(directory, args).require("Fixture");
  }
}
