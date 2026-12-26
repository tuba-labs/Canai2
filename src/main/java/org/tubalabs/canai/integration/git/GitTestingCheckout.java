package org.tubalabs.canai.integration.git;

import static org.tubalabs.canai.integration.git.LocalGitCommand.run;

import java.nio.file.Path;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentMap;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;
import org.tubalabs.canai.integration.ai.preparation.Preparation.Phase;
import org.tubalabs.canai.integration.ai.preparation.PreparationTimer;
import org.tubalabs.canai.integration.ai.preparation.PreparationTimer.Span;
import org.tubalabs.canai.tools.CanaiDirectory;

@Component
@Slf4j
final class GitTestingCheckout implements GitInvestigation {
  private static final ConcurrentMap<Path, Object> LOCKS = new ConcurrentHashMap<>();

  @Override
  public String refresh(Path board, GitRemote remote, String testing, PreparationTimer timer) {
    synchronized (lock(board)) {
      final String commit;
      try (final Span ignored = timer.measure(Phase.FETCH)) {
        commit = new GitPublication(board, remote).fetch(testing);
      }
      try (final Span ignored = timer.measure(Phase.SYNC)) {
        update(board, testing, commit);
      }
      return commit;
    }
  }

  static void publish(Path board, GitRemote remote, MergeRefs refs, String result) {
    synchronized (lock(board)) {
      new GitPublication(board, remote).advance(refs, result);
      updatePublished(board, refs.targetBranch());
    }
  }

  static void updatePublished(Path board, String branch) {
    try {
      final String tip = run(board, "rev-parse", "--verify", "refs/remotes/origin/" + branch)
          .require("Check published testing branch");
      update(board, branch, tip);
    } catch (final GitCheckoutException e) {
      // The push succeeded. A local conflict must never trigger a second publication.
      log.warn("Testing published but the board checkout could not fast-forward.");
    }
  }

  static Object lock(Path board) {
    return LOCKS.computeIfAbsent(board.toAbsolutePath().normalize(), ignored -> new Object());
  }

  static void update(Path board, String branch, String commit) {
    final String current = run(board, "branch", "--show-current").require("Read board branch");
    final String target = "refs/heads/" + branch;
    final boolean exists = run(board, "show-ref", "--verify", "--quiet", target).ok();
    if (!MergeRefs.validCommit(commit) || !GitRefNames.validBranch(branch)
        || exists && !run(board, "merge-base", "--is-ancestor", target, commit).ok()) {
      throw new GitCheckoutException("Local testing branch cannot fast-forward.");
    }
    if (!current.isEmpty()
        && run(board, "show-ref", "--verify", "--quiet", "refs/heads/" + current).exit() == 1) {
      firstCheckout(board, branch, commit, exists);
      return;
    }
    final String data = ":(icase)" + CanaiDirectory.NAME;
    run(board, "diff", "--quiet", "HEAD", commit, "--", data).require("Protect board data");
    if (exists) {
      run(board, "diff", "--quiet", target, commit, "--", data).require("Protect board data");
    }
    final String exclude = ":(exclude,icase)" + CanaiDirectory.NAME;
    if (!run(board, "status", "--porcelain", "--", ".", exclude)
        .require("Check local changes").isBlank()) {
      throw new GitCheckoutException("The board has local source changes.");
    }
    if (!branch.equals(current)) {
      select(board, branch, commit, exists);
    }
    if (!run(board, "rev-parse", "HEAD").require("Read testing").equals(commit)) {
      run(board, "merge", "--ff-only", "--no-autostash", "--no-overwrite-ignore", commit)
          .require("Update testing");
    }
    verify(board, commit);
  }

  private static void firstCheckout(Path board, String branch, String commit, boolean exists) {
    // An unborn HEAD has no tree to diff. Let checkout guard untracked and ignored files.
    if (exists || run(board, "ls-tree", "--name-only", commit)
        .require("Protect board data").lines().anyMatch(CanaiDirectory.NAME::equalsIgnoreCase)) {
      throw new GitCheckoutException("Check the local testing branch and board data.");
    }
    select(board, branch, commit, false);
    verify(board, commit);
  }

  private static void select(Path board, String branch, String commit, boolean exists) {
    if (exists) {
      run(board, "checkout", "--no-overwrite-ignore", branch).require("Select testing");
    } else {
      run(board, "checkout", "--no-overwrite-ignore", "-b", branch, commit)
          .require("Select testing");
    }
  }

  private static void verify(Path board, String commit) {
    if (!run(board, "rev-parse", "HEAD").require("Verify testing").equals(commit)) {
      throw new GitCheckoutException("Testing changed during refresh.");
    }
  }
}
