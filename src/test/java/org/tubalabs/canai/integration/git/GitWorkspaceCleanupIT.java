package org.tubalabs.canai.integration.git;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.spy;
import static org.mockito.Mockito.when;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.util.HashSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledOnOs;
import org.junit.jupiter.api.condition.OS;
import org.tubalabs.canai.app.board.registration.BoardBaseDbo;
import org.tubalabs.canai.app.board.registration.BoardBaseService;
import org.tubalabs.canai.app.restart.RestartAdmission;
import org.tubalabs.canai.app.runtime.CanaiRuntimeDirectory;
import org.tubalabs.canai.app.ticket.cleanup.TicketWorkspaceCleanup;
import org.tubalabs.canai.board.ticket.TicketBranchName;
import org.tubalabs.canai.board.ticket.TicketDbo;
import org.tubalabs.canai.board.ticket.TicketId;
import org.tubalabs.canai.board.ticket.boardstate.TicketStatus;
import org.tubalabs.canai.board.ticket.persistence.TestResolution;
import org.tubalabs.canai.board.ticket.persistence.TicketRepositoryFixture;
import org.tubalabs.canai.board.ticket.testablegoal.TicketTestableGoalTestDbo.TestResult;
import org.tubalabs.canai.board.ticket.work.TicketLeaseDbo;
import org.tubalabs.canai.board.ticket.work.TicketMergeDbo;
import org.tubalabs.canai.board.ticket.work.TicketRefreshDbo;
import org.tubalabs.canai.integration.git.GitTicketWorkspace.Checkout;

@Tag("manual-integration")
class GitWorkspaceCleanupIT extends TicketRepositoryFixture {
  private final GitMerges merges = new GitMergeCli();
  private final GitTicketWorkspace tickets = new GitTicketCli();
  private final BoardBaseDbo board = new BoardBaseDbo("team", "Team", "local", null);
  private final Set<TicketId> workers = new HashSet<>();
  private final GitWorkspaceCleanup removal = spy(new GitWorkspaceCleanupCli());
  private TicketWorkspaceCleanup cleanup;
  private Path source;
  private Path server;
  private GitRemote remote;
  private Path root;
  private Path workspace;
  private TicketId id;
  private UUID goal;
  private MergeRefs refs;

  @BeforeEach
  void prepare() throws IOException {
    final CanaiRuntimeDirectory runtime = new CanaiRuntimeDirectory(checkout.toString(), "");
    final BoardBaseService boards = mock(BoardBaseService.class);
    source = Files.createDirectory(checkout.resolve("source"));
    when(boards.sourceCheckoutDirectory(board)).thenReturn(source);
    cleanup = new TicketWorkspaceCleanup(runtime, boards, Optional.of(name -> workers),
        new RestartAdmission(), removal);
    server = Files.createDirectory(checkout.resolve("server.git"));
    git(server, "init", "--bare");
    remote = new GitRemote(server.toString(), Optional.empty(), Optional.empty());
    git(source, "init", "-b", "test");
    git(source, "config", "user.email", "tester@example.invalid");
    git(source, "config", "user.name", "Tester");
    Files.writeString(source.resolve(".gitignore"), "target/\n.env\n");
    git(source, "add", ".");
    git(source, "commit", "-m", "Initial");
    git(source, "push", server.toString(), "test");
    final TicketDbo ticket = create();
    id = ticket.id();
    goal = store.goals().add(id, 1, "Tester", "Check feature").id();
    root = runtime.runs().resolve(board.id()).resolve(id.value());
    workspace = root.resolve("workspace");
    final String base = merges.fetch(source, remote, "test");
    final String branch = TicketBranchName.forTicket(ticket.metadata());
    final Checkout start = tickets.open(source, workspace, branch, base, true);
    Files.writeString(workspace.resolve("feature"), "first");
    final String head = tickets.publish(source, start, "Implement");
    refs = new MergeRefs(branch, head, "test", base, Optional.empty());
    build(workspace);
  }

  @Test
  void cancellationDiscardsOnlyTheOwnedWorkspace() throws IOException {
    removal.discard(root.resolve("absent/workspace"), refs.sourceBranch());
    final Path log = Files.writeString(root.resolve("run.log"), "preserve history");
    Files.writeString(workspace.resolve("unpublished.txt"), "discard");
    removal.discard(source, refs.sourceBranch());
    assertThat(source.resolve(".git")).isDirectory();
    removal.discard(workspace, refs.sourceBranch());
    removal.discard(workspace, refs.sourceBranch());
    assertThat(workspace).doesNotExist();
    assertThat(log).hasContent("preserve history");
    assertThat(merges.fetch(source, remote, "test")).isEqualTo(refs.target());
  }

  @Test
  void integratedPublicationSurvivesCleanupFixAndRevert() throws IOException {
    final String first = merges.integrated(source, refs);
    final TicketDbo running = checkpoint(refs, first);
    scan();
    assertThat(workspace).isDirectory();
    merges.publish(source, remote, refs, first);
    scan();
    assertThat(workspace).isDirectory();
    final TicketLeaseDbo lease = store.leases().claim(running.metadata(), UUID.randomUUID(),
        Instant.EPOCH).orElseThrow();
    final TicketDbo testing = store.beginManualTest(running);
    scan();
    assertThat(workspace.resolve("target/output")).hasContent("build");
    workers.add(id);
    store.leases().release(lease);
    scan();
    assertThat(workspace).isDirectory();
    workers.clear();
    scan();
    assertThat(workspace).doesNotExist();
    assertThat(store.metadata(id)).isEqualTo(testing.metadata());
    store.testResponses().record(id, goal, 1, "Tester", TestResult.FAILED, "Fix");
    TestResolution.FIX.queue(store, id, testing.version(), 1);
    final Checkout fix = tickets.open(source, workspace, refs.sourceBranch(), first, false);
    assertThat(fix.head()).isEqualTo(refs.source());
    assertThat(fix.base()).isEqualTo(refs.target());
    Files.writeString(workspace.resolve("feature"), "fixed");
    final String corrected = tickets.publish(source, fix, "Correction");
    final MergeRefs next = new MergeRefs(fix.branch(), corrected, "test", first, Optional.empty());
    final Path merge = root.resolve("merge-" + first);
    merges.open(source, merge, next);
    final String second = merges.verify(source, merge, next, List.of());
    merges.publish(source, remote, next, second);
    final TicketDbo again = store.beginManualTest(checkpoint(next, second));
    scan();
    assertThat(workspace).doesNotExist();
    assertThat(merge).doesNotExist();
    assertThat(again.responseVersion()).isEqualTo(2);
    store.testResponses().record(id, goal, 2, "Tester", TestResult.FAILED, "Undo");
    TestResolution.REVERT.queue(store, id, again.version(), 2);
    final List<String> commits = List.of(tested(2), tested(1));
    final MergeRefs undo = new MergeRefs(fix.branch(), second, "test", second, Optional.empty());
    final Path revert = root.resolve("revert-" + second);
    merges.openRevert(source, revert, undo, commits);
    final String result = merges.verifyRevert(source, revert, undo, commits, List.of());
    merges.publishRevert(source, remote, undo, result, commits);
    assertThat(source.resolve("feature")).doesNotExist();
  }

  @Test
  void separateMergeReclaimsOnlyItsOwnMirrorAndRetainsReleaseInputs() throws IOException {
    final Path merge = root.resolve("merge-" + refs.target());
    merges.open(source, merge, refs);
    final Path mirror = Path.of(git(merge, "config", "remote.origin.url"));
    final String result = merges.verify(source, merge, refs, List.of());
    build(merge);
    final TicketDbo running = checkpoint(refs, result);
    final TicketDbo testing = store.beginManualTest(running);
    scan();
    assertThat(merge).isDirectory();
    assertThat(workspace).isDirectory();
    merges.publish(source, remote, refs, result);
    final List<String> retained = List.of("hooks/test.log", "run/events.log", "run/report/a.png",
        "run/report/notes", ".testing-123/keep", "revert-" + refs.target() + "/keep");
    for (final String name : retained) {
      Files.createDirectories(root.resolve(name).getParent());
      Files.writeString(root.resolve(name), "keep");
    }
    scan();
    scan();
    assertThat(workspace).doesNotExist();
    assertThat(merge).doesNotExist();
    assertThat(mirror).doesNotExist();
    for (final String name : retained) {
      assertThat(root.resolve(name)).hasContent("keep");
    }
    assertThat(store.metadata(id)).isEqualTo(testing.metadata());
    assertThat(tested(1)).isEqualTo(result);
    final MergeRefs release = new MergeRefs("test", tested(1), "canai-rc/one", tested(1),
        Optional.of("v1"));
    merges.candidate(source, remote, release);
    merges.tag(source, remote, release);
    assertThat(git(server, "rev-parse", "v1")).isEqualTo(result);
  }

  @Test
  void archivedWorkIsRetriedOnlyAfterRecoveryAndGitChecksPass() throws IOException {
    final String result = merges.integrated(source, refs);
    merges.publish(source, remote, refs, result);
    final TicketDbo testing = store.beginManualTest(checkpoint(refs, result));
    final TicketDbo done = store.tickets().saveTicket(testing.toBuilder()
        .status(TicketStatus.DONE).build());
    final TicketRefreshDbo attempt = store.refreshes().reserve(done.metadata(), false, "check",
        result);
    scan();
    assertThat(workspace).isDirectory();
    store.refreshes().fail(attempt, TicketRefreshDbo.Outcome.INTERRUPTED);
    final String pin = GitRefNames.TICKET_BASES + refs.sourceBranch();
    git(source, "update-ref", "-d", pin);
    scan();
    assertThat(workspace).isDirectory();
    git(source, "update-ref", pin, refs.target());
    final String branch = "refs/heads/" + refs.sourceBranch();
    git(source, "update-ref", "-d", branch);
    scan();
    assertThat(workspace).isDirectory();
    git(source, "update-ref", branch, refs.source());
    final Path draft = Files.writeString(workspace.resolve("draft"), "unsaved");
    scan();
    assertThat(draft).hasContent("unsaved");
    Files.delete(draft);
    final Path settings = Files.writeString(workspace.resolve(".env"), "local settings");
    scan();
    assertThat(settings).hasContent("local settings");
    Files.delete(settings);
    final Path pending = Files.writeString(workspace.resolve(".git/MERGE_HEAD"), result);
    scan();
    assertThat(pending).exists();
    Files.delete(pending);
    doThrow(new IOException("Busy filesystem")).doCallRealMethod().when(removal).purge(any());
    scan();
    assertThat(workspace).doesNotExist();
    assertThat(root).isNotEmptyDirectory();
    assertThat(store.metadata(id)).isEqualTo(done.metadata());
    scan();
    assertThat(root).isEmptyDirectory();
    assertThat(store.metadata(id)).isEqualTo(done.metadata());
    assertThat(tested(1)).isEqualTo(result);
  }

  @Test
  void protectsUnpublishedCommitsAndStagedEdits() throws IOException {
    final String result = merges.integrated(source, refs);
    merges.publish(source, remote, refs, result);
    store.beginManualTest(checkpoint(refs, result));
    Files.writeString(workspace.resolve("feature"), "local");
    git(workspace, "add", "feature");
    scan();
    assertThat(workspace.resolve("feature")).hasContent("local");
    git(workspace, "commit", "-m", "Local");
    scan();
    assertThat(git(workspace, "show", "HEAD:feature")).isEqualTo("local");
  }

  @Test
  @EnabledOnOs(OS.WINDOWS)
  void rejectsJunctionInsideIgnoredOutput() throws Exception {
    final String result = merges.integrated(source, refs);
    merges.publish(source, remote, refs, result);
    store.beginManualTest(checkpoint(refs, result));
    final Path outside = Files.createDirectory(root.resolve("outside"));
    final Path sentinel = Files.writeString(outside.resolve("keep"), "keep");
    final Path link = workspace.resolve("target/link");
    final Process process = new ProcessBuilder("cmd.exe", "/d", "/c", "mklink", "/J",
        "link", "..\\..\\outside").directory(link.getParent().toFile()).start();
    assertThat(process.waitFor()).isZero();
    try {
      scan();
      assertThat(sentinel).hasContent("keep");
      assertThat(workspace).isDirectory();
    } finally {
      Files.delete(link);
    }
    scan();
    assertThat(workspace).doesNotExist();
  }

  private String tested(int iteration) {
    return store.tested(id, iteration).orElseThrow().verified().orElseThrow();
  }

  private TicketDbo checkpoint(MergeRefs inputs, String result) {
    final TicketDbo running = store.tickets().find(id).orElseThrow().toBuilder()
        .status(TicketStatus.RUNNING).ticketSubState(Optional.of(TicketStatus.RUNNING.substate()
            .MERGING)).ready(false).build();
    final TicketMergeDbo merge = new TicketMergeDbo(id, TicketMergeDbo.key(id), inputs.source(),
        Optional.of(inputs), Optional.of(result));
    return store.beginIntegration(running, merge);
  }

  private void scan() throws IOException {
    cleanup.scan(board, store);
  }

  private static void build(Path path) throws IOException {
    Files.writeString(Files.createDirectory(path.resolve("target")).resolve("output"), "build");
  }

  private static String git(Path path, String... args) {
    return LocalGitCommand.run(path, args).require("Fixture");
  }
}
