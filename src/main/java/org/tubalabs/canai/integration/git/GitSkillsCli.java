package org.tubalabs.canai.integration.git;

import static org.tubalabs.canai.integration.git.LocalGitCommand.exact;
import static org.tubalabs.canai.integration.git.LocalGitCommand.run;

import java.nio.file.Path;
import java.util.function.Supplier;
import org.springframework.stereotype.Component;

@Component
final class GitSkillsCli implements GitSkills {
  @Override
  public Snapshot read(Target target) {
    synchronized (GitTestingCheckout.lock(target.checkout())) {
      final String tip = new GitPublication(target.checkout(), target.remote())
          .fetch(target.branch());
      return new SkillTree(target.checkout(), tip).read();
    }
  }

  @Override
  public Publication publish(Target target, Change change, Supplier<GitRemote> writer) {
    final Path checkout = target.checkout();
    synchronized (GitTestingCheckout.lock(checkout)) {
      final String parent = new GitPublication(checkout, target.remote()).fetch(target.branch());
      if (!parent.equals(change.revision())) {
        throw GitFailure.TARGET_CHANGED.mismatch(change.revision(), parent);
      }
      final String mode = new SkillTree(checkout, parent).mode(change);
      final String commit = new SingleFileCommit(checkout, parent).create(change.path(), mode,
          change.after(), "Update repository skill " + change.directory());
      verify(checkout, change, commit);
      final GitRemote remote = writer.get();
      if (!target.remote().url().equals(remote.url())) {
        throw new GitCheckoutException("Registered repository changed.");
      }
      new GitPublication(checkout, remote).advance(target.branch(), parent, commit, false);
      try {
        GitTestingCheckout.update(checkout, target.branch(), commit);
        return new Publication(commit, true);
      } catch (final GitCheckoutException e) {
        return new Publication(commit, false);
      }
    }
  }

  private void verify(Path checkout, Change change, String commit) {
    if (!MergeRefs.validCommit(commit)
        || !change.revision().equals(run(checkout, "show", "-s", "--format=%P", commit)
            .require("Verify skill commit parent"))
        || !(change.path() + "\0").equals(exact(checkout, "diff-tree", "-r", "--no-renames",
            "--ignore-submodules=none", "--name-only", "--no-commit-id", "-z",
            change.revision(), commit, "--"))
        || !change.after().equals(exact(checkout, "cat-file", "blob",
            commit + ":" + change.path()))) {
      throw new GitCheckoutException("Cannot verify the reviewed skill commit.");
    }
  }
}
