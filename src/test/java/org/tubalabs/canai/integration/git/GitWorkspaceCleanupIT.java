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
import java.nio.file.attribute.FileTime;
import java.time.Instant;
import java.util.HashSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.stream.Stream;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledOnOs;
import org.junit.jupiter.api.condition.OS;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.tubalabs.canai.app.board.registration.BoardBaseDbo;
import org.tubalabs.canai.app.board.registration.BoardBaseService;
import org.tubalabs.canai.app.restart.RestartAdmission;
import org.tubalabs.canai.app.runtime.CanaiRuntimeDirectory;
import org.tubalabs.canai.app.settings.BoardProjectTrust;
import org.tubalabs.canai.app.ticket.cleanup.TicketWorkspaceCleanup;
import org.tubalabs.canai.app.ticket.cleanup.WorkspacePools;
import org.tubalabs.canai.app.ticket.execution.TicketWorkerFinished;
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
import org.tubalabs.canai.integration.ai.codex.trust.CodexTrust;
import org.tubalabs.canai.integration.git.GitTicketWorkspace.Checkout;
import org.tubalabs.canai.tools.RepositoryFiles;

@Tag("manual-integration")
class GitWorkspaceCleanupIT extends TicketRepositoryFixture {
  private final GitMerges merges = new GitMergeCli();
  private final GitTicketWorkspace tickets = new GitTicketCli();
  private final BoardBaseDbo board = new BoardBaseDbo("team", "Team", "local", null);
  private final Set<TicketId> workers = new HashSet<>();
  private final GitWorkspaceCleanup removal = spy(new GitWorkspaceCleanupCli());
  private TicketWorkspaceCleanup cleanup;
  private WorkspacePool pool;
  private BoardProjectTrust trust;
  private Path config;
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
    source = Files.createDirectories(runtime.path().resolve("boards/team/checkout"));
    when(boards.sourceCheckoutDirectory(board)).thenReturn(source);
    final WorkspacePools pools = mock(WorkspacePools.class);
    final Path home = checkout.resolve("codex");
    config = home.resolve("config.toml");
    trust = new BoardProjectTrust(runtime, boards, new CodexTrust(home.toString(), ""));
    pool = new WorkspacePool(runtime.runs().resolve(board.id()), source, board.gitPath(), 1, trust);
    when(pools.forBoard(board, source)).thenAnswer(invocation -> pool);
    cleanup = new TicketWorkspaceCleanup(runtime, boards, Optional.of(name -> workers),
        new RestartAdmission(), removal, pools);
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
    cleanup.finished(new TicketWorkerFinished(board, store, id));
    assertThat(idle()).hasSize(1);
    final Path claimed = next("second", first, pool).directory();
    assertThat(claimed.resolve("feature")).hasContent("first");
    assertThat(idle()).isEmpty();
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

  @ParameterizedTest
  @ValueSource(booleans = {true, false})
  void appliesLocalTrustAtTheFinalPathOfPooledAndFreshCheckouts(boolean revokeBeforeClaim)
      throws IOException {
    final String result = handoff();
    final Path parked = idle().getFirst();
    final String before = git(source, "rev-parse", "HEAD");
    assertThat(trust.change(board, true)).isTrue();
    assertThat(Files.readString(config)).contains(parked.getFileName().toString());
    if (revokeBeforeClaim) {
      assertThat(trust.change(board, false)).isTrue();
      assertThat(Files.readString(config)).doesNotContain(".pool-");
    }
    final Path reused = next("CA-261225-ABC234", result, pool).directory();
    assertThat(parked).doesNotExist();
    final Path fresh = next("CA-261225-DEF234", result, pool).directory();
    trust.inherit(source, reused);
    trust.inherit(source, fresh);
    if (!revokeBeforeClaim) {
      assertThat(Files.readString(config)).contains("ABC234", "DEF234").doesNotContain(".pool-");
      assertThat(trust.change(board, false)).isTrue();
    }
    trust.inherit(source, reused);
    trust.inherit(source, next("CA-261225-GHJ234", result, pool).directory());
    assertThat(Files.readString(config)).doesNotContain("trust_level");
    assertThat(git(source, "rev-parse", "HEAD")).isEqualTo(before);
    for (final Path path : List.of(source, reused, fresh)) {
      assertThat(git(path, "status", "--porcelain")).isEmpty();
    }
  }

  @Test
  void exactLocalAdvanceReusesObjectsAndUnchangedFiles() throws IOException {
    final FileTime stamp = FileTime.from(Instant.parse("2010-01-01T00:00:00Z"));
    Files.setLastModifiedTime(workspace.resolve(".gitignore"), stamp);
    git(workspace, "repack", "-ad");
    git(workspace, "tag", "private-tag");
    git(workspace, "config", "ticket.secret", "private-value");
    Files.createDirectories(workspace.resolve(".git/hooks"));
    Files.writeString(workspace.resolve(".git/hooks/post-checkout"), "exit 1");
    final String result = handoff();
    final Path parked = idle().getFirst();
    assertThat(git(parked, "rev-parse", "HEAD")).isEqualTo(result);
    assertThat(git(parked, "for-each-ref")).isEmpty();
    assertThat(parked.resolve("target")).doesNotExist();
    assertThat(parked.resolve(".git/hooks/post-checkout")).doesNotExist();
    assertThat(git(parked, "config", "--local", "--list")).doesNotContain("private-value");
    assertThat(git(parked, "status", "--porcelain", "--ignored")).isEmpty();
    final long before = looseObjects(parked);
    final Path pack;
    try (final Stream<Path> packs = Files.list(parked.resolve(".git/objects/pack"))) {
      pack = packs.filter(path -> path.toString().endsWith(".pack")).findFirst().orElseThrow();
    }
    Files.setLastModifiedTime(pack, stamp);
    Files.writeString(source.resolve("advance"), "next");
    git(source, "add", "advance");
    git(source, "commit", "-m", "Advance testing");
    git(source, "push", server.toString(), "test");
    final String fetched = merges.fetch(source, remote, "test");
    git(source, "commit", "--allow-empty", "-m", "Later");
    Files.move(server, server.resolveSibling("offline.git"));
    final long start = System.nanoTime();
    final Checkout reused = next("reuse", fetched, pool);
    final long middle = System.nanoTime();
    final Checkout fresh = next("fresh", fetched, pool);
    final long end = System.nanoTime();
    System.out.printf("Local fixture fresh %d ms, reused %d ms%n",
        TimeUnit.NANOSECONDS.toMillis(end - middle), TimeUnit.NANOSECONDS.toMillis(middle - start));
    assertThat(reused.head()).isEqualTo(fetched).isEqualTo(fresh.head());
    assertThat(reused.base()).isEqualTo(fetched);
    final Path path = reused.directory();
    assertThat(git(path, "branch", "--show-current")).isEqualTo("canai/reuse");
    assertThat(git(path, "for-each-ref", "--format=%(refname)")).isEqualTo(
        "refs/canai/base\nrefs/heads/canai/reuse");
    assertThat(git(path, "status", "--porcelain", "--ignored")).isEmpty();
    assertThat(path.resolve("advance")).hasContent("next");
    assertThat(Files.getLastModifiedTime(path.resolve(".gitignore"))).isEqualTo(stamp);
    assertThat(Files.getLastModifiedTime(path.resolve(parked.relativize(pack)))).isEqualTo(stamp);
    assertThat(looseObjects(path)).isEqualTo(before + 3);
    assertThat(git(path, "count-objects", "-v")).contains("packs: 1\n");
    assertThat(idle()).isEmpty();
  }

  @Test
  void concurrentClaimsAndTrimmingStayWithinTheRegistration() throws Exception {
    final FileTime stamp = FileTime.from(Instant.EPOCH);
    Files.setLastModifiedTime(workspace.resolve("feature"), stamp);
    final String result = handoff();
    final WorkspacePool other = new WorkspacePool(pool.runs(), source, "elsewhere", 1, trust);
    next("other", result, other);
    final Path boardRuns = pool.runs().resolveSibling("other-board");
    next("elsewhere", result, new WorkspacePool(boardRuns, source, board.gitPath(), 1, trust));
    assertThat(idle()).hasSize(1);
    final CyclicBarrier gate = new CyclicBarrier(2);
    try (final ExecutorService tasks = Executors.newVirtualThreadPerTaskExecutor()) {
      final List<Future<Checkout>> claims = Stream.of("one", "two").map(name -> tasks.submit(() -> {
        gate.await(5, TimeUnit.SECONDS);
        return next(name, result, pool);
      })).toList();
      final Checkout one = claims.getFirst().get(30, TimeUnit.SECONDS);
      final Checkout two = claims.getLast().get(30, TimeUnit.SECONDS);
      assertThat(one.directory()).isNotEqualTo(two.directory());
      assertThat(List.of(Files.getLastModifiedTime(one.directory().resolve("feature")),
          Files.getLastModifiedTime(two.directory().resolve("feature"))))
          .filteredOn(stamp::equals).hasSize(1);
      assertThat(idle()).isEmpty();
      Files.writeString(one.directory().resolve("draft"), "active");
      pool = new WorkspacePool(pool.runs(), source, board.gitPath(), 0, trust);
      scan();
      assertThat(one.directory().resolve("draft")).hasContent("active");
      assertThat(two.directory()).isDirectory();
    }
  }

  @Test
  void retentionGrowsOnDemandAndShrinksOnlyIdleTrees() throws IOException {
    pool = new WorkspacePool(pool.runs(), source, board.gitPath(), 2, trust);
    assertThat(trust.change(board, true)).isTrue();
    final String result = handoff();
    assertThat(Files.readString(config)).contains(idle().getFirst().getFileName().toString());
    tickets.open(source, workspace, refs.sourceBranch(), result, false);
    scan();
    assertThat(idle()).hasSize(2);
    pool = new WorkspacePool(pool.runs(), source, board.gitPath(), 1, trust);
    scan();
    assertThat(idle()).hasSize(1);
    final Path active = next("live", result, pool).directory();
    tickets.open(source, workspace, refs.sourceBranch(), result, false);
    scan();
    assertThat(idle()).hasSize(1);
    pool = new WorkspacePool(pool.runs(), source, board.gitPath(), 0, trust);
    scan();
    assertThat(idle()).isEmpty();
    assertThat(Files.readString(config)).contains("checkout").doesNotContain(".pool-");
    assertThat(active.resolve("feature")).hasContent("first");
  }

  @Test
  void corruptIdleCheckoutFallsBackAndZeroRetiresWithoutParking() throws IOException {
    final String result = handoff();
    Files.writeString(idle().getFirst().resolve("untracked"), "leftover");
    final Checkout clean = next("fallback", result, pool);
    assertThat(clean.directory().resolve("untracked")).doesNotExist();
    assertThat(idle()).isEmpty();
    tickets.open(source, workspace, refs.sourceBranch(), result, false);
    pool = new WorkspacePool(pool.runs(), source, board.gitPath(), 0, trust);
    scan();
    assertThat(workspace).doesNotExist();
    assertThat(idle()).isEmpty();
  }

  private static long looseObjects(Path checkout) {
    return Long.parseLong(git(checkout, "count-objects").split(" ")[0]);
  }

  private String handoff() throws IOException {
    assertThat(pool.directory()).doesNotExist();
    final String result = merges.integrated(source, refs);
    merges.publish(source, remote, refs, result);
    store.beginManualTest(checkpoint(refs, result));
    cleanup.finished(new TicketWorkerFinished(board, store, id));
    assertThat(workspace).doesNotExist();
    assertThat(idle()).hasSize(1);
    return result;
  }

  private Checkout next(String name, String commit, WorkspacePool scope) {
    final Path path = scope.runs().resolve(name).resolve("workspace");
    return new GitTicketCli().open(source, path, "canai/" + name, commit, true, Optional.of(scope));
  }

  private List<Path> idle() throws IOException {
    try (final Stream<Path> entries = Files.list(pool.directory())) {
      return entries.toList();
    }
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
    // A parked checkout leaves its ticket root immediately. Seed an older pending disposal.
    new RetiredWorkspace(root, new RepositoryFiles(root))
        .move(Files.createDirectory(root.resolve("older-output")));
    doThrow(new IOException("Busy filesystem")).doCallRealMethod().when(removal).purge(any());
    scan();
    assertThat(workspace).doesNotExist();
    assertThat(root).isNotEmptyDirectory();
    assertThat(store.metadata(id)).isEqualTo(done.metadata());
    scan();
    assertThat(root).isEmptyDirectory();
    assertThat(store.metadata(id)).isEqualTo(done.metadata());
    assertThat(idle()).hasSize(1);
    // Model a restart immediately after a claim, before installing or closing its stage.
    final Path bin = Files.createDirectory(root.resolve(".canai-retired-" + UUID.randomUUID()));
    Files.writeString(bin.resolve("owner"), id.value() + "/" + bin.getFileName());
    Files.move(idle().getFirst(), bin.resolve("tree"));
    final Path fresh = next("after-restart", result, pool).directory();
    scan();
    assertThat(bin).doesNotExist();
    assertThat(idle()).isEmpty();
    assertThat(fresh.resolve("feature")).hasContent("first");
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
    final LocalGitCommand.Result result = LocalGitCommand.run(path, args);
    assertThat(result.ok()).as("Local fixture %s: %s", args[0], result.output()).isTrue();
    return result.output();
  }
}
