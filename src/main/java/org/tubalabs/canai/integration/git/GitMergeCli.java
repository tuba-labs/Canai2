package org.tubalabs.canai.integration.git;

import static org.tubalabs.canai.integration.git.LocalGitCommand.run;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.springframework.stereotype.Component;
import org.tubalabs.canai.integration.git.LocalGitCommand.Result;

@Component
final class GitMergeCli implements GitMerges {
  @Override
  public String fetch(Path board, GitRemote remote, String branch) {
    try {
      synchronized (GitTestingCheckout.lock(board)) {
        return new GitPublication(board, remote).fetch(branch);
      }
    } catch (final GitCheckoutException e) {
      throw GitFailure.TESTING_FETCH_FAILED.causedBy(e);
    }
  }

  @Override
  public Membership testing(Path repository, String tip, String before, String verified) {
    return compare(repository, GitTicketWorkspace.Pin.testing(repository, tip), before, verified,
        true);
  }

  @Override
  public Membership inspect(Path board, GitTicketWorkspace.Pin pin, String before,
      String verified) {
    return compare(board, pin, before, verified, false);
  }

  private Membership compare(Path board, GitTicketWorkspace.Pin pin, String before,
      String verified, boolean testing) {
    if (!MergeRefs.validCommit(pin.revision()) || !MergeRefs.validCommit(verified)
        || !MergeRefs.validCommit(before) || verified.equals(before)) {
      return Membership.INVALID;
    }
    try {
      if (testing && !includes(board, verified, before)) {
        return Membership.INVALID;
      }
      final Result base = LocalGitCommand.commonAncestor(board, pin.repository(),
          pin.revision(), verified);
      if (!base.ok() || !MergeRefs.validCommit(base.output())) {
        return Membership.UNAVAILABLE;
      }
      if (base.output().equals(verified)) {
        return Membership.RETAINED;
      }
      if (testing) {
        return Membership.MISSING;
      }
      if (pin.testingBase() && !base.output().equals(pin.revision())) {
        return Membership.INVALID;
      }
      return includes(board, before, base.output()) ? Membership.OUTDATED : Membership.MISSING;
    } catch (final GitCommandException failure) {
      return Membership.UNAVAILABLE;
    } catch (final GitCheckoutException failure) {
      return Membership.FAILED;
    }
  }

  @Override
  public boolean includes(Path board, String tip, String commit) {
    if (!MergeRefs.validCommit(tip) || !MergeRefs.validCommit(commit)) {
      throw new GitCheckoutException("Invalid commit for release membership.");
    }
    final Result result = run(board, "merge-base", "--is-ancestor", commit, tip);
    if (result.exit() != 1) {
      result.require("Check ticket membership");
    }
    return result.ok();
  }

  @Override
  public boolean changesWorkflows(Path board, String target, String result) {
    if (!MergeRefs.validCommit(target) || !MergeRefs.validCommit(result)) {
      throw GitFailure.CHECKPOINT_CHANGED.failure();
    }
    final Result changes = run(board, "diff", "--no-ext-diff", "--no-renames", "--quiet",
        target, result, "--", ":(top,literal).github/workflows/");
    if (changes.exit() != 1) {
      changes.require("Inspect workflow changes");
    }
    return !changes.ok();
  }

  @Override
  public void confirm(Path board, GitRemote reader, MergeRefs refs, String result) {
    if (refs.tag().isPresent()) {
      throw GitFailure.BRANCHES_CHANGED.failure();
    }
    new MergeVerification(board, refs).check(result);
    synchronized (GitTestingCheckout.lock(board)) {
      final String tip = fetch(board, reader, refs.targetBranch());
      if (!includes(board, tip, result)) {
        throw GitFailure.PRIOR_PUBLICATION_UNCONFIRMED.mismatch(result, tip);
      }
      GitTestingCheckout.updatePublished(board, refs.targetBranch());
    }
  }

  @Override
  public void candidate(Path board, GitRemote remote, MergeRefs refs) {
    requireRelease(board, refs);
    final GitPublication publication = new GitPublication(board, remote);
    final String ref = "refs/heads/" + refs.targetBranch();
    final String current = publication.read(Set.of(ref)).get(ref);
    if (current == null && refs.targetBranch().startsWith("canai-rc/")) {
      try {
        publication.create(Map.of(ref, refs.source()));
      } catch (final IllegalArgumentException e) {
        throw new GitCheckoutException("Candidate branch already exists.", e);
      }
    } else if (!refs.source().equals(current)) {
      throw new GitCheckoutException("Candidate branch changed.");
    }
  }

  @Override
  public void report(Path board, GitRemote remote, MergeRefs refs, boolean approved,
      String filename, String markdown) {
    requireRelease(board, refs);
    synchronized (GitTestingCheckout.lock(board)) {
      new GitDecision(board, new GitPublication(board, remote))
          .publish(refs, approved, filename, markdown);
    }
  }

  @Override
  public void tag(Path board, GitRemote remote, MergeRefs refs) {
    requireRelease(board, refs);
    new GitPublication(board, remote).tag(refs);
  }

  private static void requireRelease(Path board, MergeRefs refs) {
    if (refs.tag().isEmpty()) {
      throw new GitCheckoutException("Missing release tag.");
    }
    new MergeVerification(board, refs).check(refs.source());
  }

  @Override
  public String integrated(Path board, MergeRefs refs) {
    if (refs.tag().isPresent() || !includes(board, refs.source(), refs.target())) {
      throw GitFailure.REWORK_INPUT_CHANGED.failure();
    }
    final String tree = run(board, "rev-parse", refs.source() + "^{tree}")
        .require("Read the reviewed ticket tree");
    final String head = run(board, "commit-tree", tree, "-p", refs.target(), "-p", refs.source(),
        "-m", "Merge " + refs.sourceBranch() + " into " + refs.targetBranch())
        .require("Commit the integrated ticket");
    new MergeVerification(board, refs).check(head);
    return head;
  }

  @Override
  public void open(Path board, Path workspace, MergeRefs refs) {
    prepare(board, workspace, refs, List.of());
  }

  @Override
  public boolean hasConflicts(Path workspace) {
    return !run(workspace, "ls-files", "-u").require("Read merge conflicts").isEmpty();
  }

  @Override
  public void repairCheckout(Path board, Path workspace, MergeRefs refs) {
    if (refs.tag().isPresent() || !Files.notExists(workspace, LinkOption.NOFOLLOW_LINKS)
        || GitTicketCli.ref(board, "refs/heads/" + refs.sourceBranch())
            .filter(refs.source()::equals).isEmpty()) {
      throw GitFailure.CHECKPOINT_CHANGED.failure();
    }
    open(board, workspace, refs);
    if (!GitTicketCli.verifyBranch(workspace, refs.targetBranch()).equals(refs.target())
        || GitTicketCli.ref(workspace, "MERGE_HEAD").filter(refs.source()::equals).isEmpty()) {
      throw GitFailure.MERGE_SOURCE_CHANGED.failure();
    }
  }

  @Override
  public void openRevert(Path board, Path workspace, MergeRefs refs, List<String> commits) {
    prepare(board, workspace, refs, commits);
  }

  private void prepare(Path board, Path workspace, MergeRefs refs, List<String> revert) {
    final GitFetchOrigin origin = new GitFetchOrigin(workspace.getParent(), refs);
    if (Files.isDirectory(workspace, LinkOption.NOFOLLOW_LINKS)) {
      if (refs.tag().isEmpty()) {
        origin.disableHeadUpdates(workspace);
      }
      return;
    }
    try {
      final Path stage = Files.createTempDirectory(Files.createDirectories(workspace.getParent()),
          ".preparing-");
      run(stage, "init", "--object-format=" + (refs.source().length() == 64 ? "sha256" : "sha1"))
          .require("Initialize merge checkout");
      run(stage, "fetch", "--no-tags", "--no-recurse-submodules", "--", board.toString(),
          refs.source(), refs.target()).require("Read the selected commits");
      for (final String key : List.of("user.name", "user.email")) {
        final Result identity = run(board, "config", "--get", key);
        if (identity.ok()) {
          run(stage, "config", "--local", key, identity.output()).require("Set merge identity");
        }
      }
      run(stage, "switch", "-c", refs.targetBranch(), refs.target()).require("Open merge target");
      run(stage, "branch", refs.sourceBranch(), refs.source()).require("Record merge source");
      if (refs.tag().isPresent()) {
        run(stage, "merge", "--ff-only", refs.source()).require("Prepare exact release");
      } else {
        origin.configure(board, stage);
        if (revert.isEmpty()) {
          final Result merge = run(stage, "merge", "--no-commit", "--no-ff", refs.source());
          if (!merge.ok() && run(stage, "ls-files", "-u").require("Read conflicts").isEmpty()) {
            merge.require("Prepare ticket merge");
          }
        } else {
          new RevertVerification(stage, refs, revert).prepare();
        }
      }
      Files.move(stage, workspace);
    } catch (final IOException e) {
      throw GitFailure.MERGE_CHECKOUT_FAILED.causedBy(e);
    }
  }

  @Override
  public String verify(Path board, Path workspace, MergeRefs refs, List<String> reported) {
    if (reported.isEmpty() && refs.tag().isEmpty()
        && run(workspace, "rev-parse", "-q", "--verify", "MERGE_HEAD").ok()) {
      finishPending(workspace, refs);
    }
    final String head = importResult(board, workspace, refs, reported);
    new MergeVerification(board, refs).check(head);
    return head;
  }

  private static String importResult(Path board, Path workspace, MergeRefs refs,
      List<String> reported) {
    final String branch = run(workspace, "symbolic-ref", "HEAD").require("Read target");
    if (!branch.equals("refs/heads/" + refs.targetBranch())) {
      throw GitFailure.WRONG_TARGET_BRANCH.failure();
    }
    final String head = run(workspace, "rev-parse", "HEAD").require("Read merge result");
    if (!MergeRefs.validCommit(head) || (!reported.isEmpty() && !reported.equals(List.of(head)))) {
      throw GitFailure.HEAD_MISMATCH.mismatch(reported.size() == 1 ? reported.getFirst() : null,
          head);
    }
    if (!run(workspace, "status", "--porcelain").require("Inspect merge").isEmpty()) {
      throw GitFailure.DIRTY_RESULT.failure();
    }
    if (run(workspace, "rev-parse", "-q", "--verify", "MERGE_HEAD").ok()) {
      throw GitFailure.MERGE_PENDING.failure();
    }
    run(board, "fetch", "--no-tags", "--no-recurse-submodules", "--no-write-fetch-head",
        "--", workspace.toString(), head).require("Import the merge for verification");
    return head;
  }

  private static void finishPending(Path workspace, MergeRefs refs) {
    final String pending = run(workspace, "rev-parse", "--verify", "MERGE_HEAD")
        .require("Verify the pending merge");
    if (!refs.source().equals(pending)) {
      throw GitFailure.MERGE_SOURCE_CHANGED.mismatch(refs.source(), pending);
    }
    run(workspace, "add", "-u").require("Stage resolved conflicts");
    run(workspace, "-c", "core.whitespace=-trailing-space,-space-before-tab",
        "diff", "--cached", "--check").require("Check for conflict markers");
    run(workspace, "commit", "-m", "Merge " + refs.sourceBranch() + " into " + refs.targetBranch())
        .require("Commit reviewed merge");
  }

  @Override
  public void publish(Path board, GitRemote remote, MergeRefs refs, String result) {
    if (refs.tag().isPresent()) {
      throw new GitCheckoutException("Use candidate preparation and approval for releases.");
    }
    new MergeVerification(board, refs).check(result);
    GitTestingCheckout.publish(board, remote, refs, result);
  }

  @Override
  public String verifyRevert(Path board, Path workspace, MergeRefs refs, List<String> commits,
      List<String> reported) {
    if (reported.isEmpty() && run(workspace, "rev-parse", "HEAD").output().equals(refs.target())) {
      run(workspace, "add", "-u").require("Stage the reviewed revert");
      run(workspace, "commit", "-m", "Revert " + refs.sourceBranch())
          .require("Commit the reviewed revert");
    }
    final String head = importResult(board, workspace, refs, reported);
    new RevertVerification(board, refs, commits).check(head);
    return head;
  }

  @Override
  public void publishRevert(Path board, GitRemote remote, MergeRefs refs, String result,
      List<String> commits) {
    new RevertVerification(board, refs, commits).check(result);
    GitTestingCheckout.publish(board, remote, refs, result);
  }
}
