package org.tubalabs.canai.integration.git;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Optional;
import org.springframework.stereotype.Component;
import org.tubalabs.canai.integration.git.LocalGitCommand.Result;
import org.tubalabs.canai.tools.CanaiDirectory;

@Component
final class GitTicketCli implements GitTicketWorkspace {
  static final String BASE = "refs/canai/base";

  @Override
  public Checkout open(Path board, Path directory, String branch, String testingCommit,
      boolean starting, Optional<WorkspacePool> pool) {
    if (!GitRefNames.validBranch(branch) || !MergeRefs.validCommit(testingCommit)) {
      throw new GitCheckoutException("An exact testing commit and ticket branch are required.");
    }
    final String pin = GitRefNames.TICKET_BASES + branch;
    final Optional<String> pinned = ref(board, pin);
    final boolean exists = Files.isDirectory(directory, LinkOption.NOFOLLOW_LINKS);
    if (starting && (exists || pinned.isPresent()
        || ref(board, "refs/heads/" + branch).isPresent())) {
      throw GitFailure.CHECKOUT_EXISTS.failure();
    }
    if (!exists) {
      final String initial = pinned.or(() -> ref(board, "refs/heads/" + branch))
          .orElse(testingCommit);
      if (pinned.isEmpty()) {
        LocalGitCommand.run(board, "update-ref", pin, initial, "0".repeat(initial.length()))
            .require("Pin the ticket's starting commit");
      }
      final String head = starting ? testingCommit : ref(board, "refs/heads/" + branch)
          .orElse(initial);
      new TicketCheckoutSetup(board, directory, branch, initial, head)
          .create(pool.filter(value -> starting && value.accepts(board, directory.getParent())));
      if (!ref(board, pin).equals(Optional.of(initial))) {
        throw GitFailure.BASE_CHANGED.failure();
      }
    }
    final String baseline = ref(directory, BASE)
        .orElseThrow(() -> GitFailure.BASE_MISSING.failure());
    if (pinned.isPresent() && !pinned.orElseThrow().equals(baseline)) {
      throw GitFailure.BASE_CHANGED.mismatch(pinned.orElseThrow(), baseline);
    }
    final Checkout checkout = new Checkout(directory, branch, verifyBranch(directory, branch),
        baseline);
    if (starting && (!checkout.head().equals(testingCommit) || !baseline.equals(testingCommit))) {
      throw GitFailure.HEAD_MISMATCH.mismatch(testingCommit, checkout.head());
    }
    return checkout;
  }

  @Override
  public void configureOrigin(Path directory, String url, Optional<Path> key, String testing) {
    if (!GitRefNames.validBranch(testing) || url.isBlank() || url.startsWith("-")
        || url.matches("(?i)https?://[^/]*@.*")) {
      throw new GitCheckoutException("Expected a credential-free board origin and testing branch.");
    }
    final String ref = "refs/heads/" + testing;
    config(directory, "remote.origin.url", url);
    config(directory, "remote.origin.pushurl", url);
    config(directory, "remote.origin.fetch", "+" + ref + ":refs/remotes/origin/" + testing);
    config(directory, "remote.origin.push", "HEAD:" + ref);
    if (key.isPresent()) {
      config(directory, "core.sshCommand", GitCli.sshCommand(key));
    }
  }

  private static void config(Path directory, String field, String value) {
    LocalGitCommand.run(directory, "config", "--local", "--replace-all", field, value)
        .require("Configure the ticket checkout origin");
  }

  @Override
  public Checkout rework(Path board, Checkout checkout, MergeRefs previous, String testingCommit) {
    return new GitTicketRework(board, checkout, previous).prepare(testingCommit);
  }

  @Override
  public List<Pin> pins(Path board, Path directory, String branch, Optional<String> reworkSource) {
    final List<Pin> pins = new ArrayList<>();
    final Optional<String> saved = ref(board, GitRefNames.TICKET_BASES + branch);
    saved.ifPresent(base -> pins.add(Pin.testing(board, base)));
    if (Files.isDirectory(directory, LinkOption.NOFOLLOW_LINKS)) {
      final String base = ref(directory, BASE).orElseThrow(() ->
          new GitCheckoutException("Missing workspace base."));
      if (saved.isPresent() && !saved.get().equals(base)) {
        throw GitFailure.BASE_CHANGED.mismatch(saved.get(), base);
      }
      if (saved.isEmpty()) {
        pins.add(Pin.testing(directory, base));
      }
      final String head = verifyBranch(directory, branch);
      LocalGitCommand.run(directory, "merge-base", "--is-ancestor", base, head)
          .require("Check the workspace still contains its base");
      if (!head.equals(base)) {
        pins.add(new Pin(directory, head));
      }
      reworkSource.flatMap(id -> ref(directory, "refs/canai/rework/" + id))
          .ifPresent(target -> pins.add(Pin.testing(directory, target)));
    } else if (Files.notExists(directory, LinkOption.NOFOLLOW_LINKS)) {
      ref(board, "refs/heads/" + branch).ifPresent(head -> pins.add(new Pin(board, head)));
    } else {
      throw new GitCheckoutException("Cannot read the ticket workspace.");
    }
    return List.copyOf(pins);
  }

  @Override
  public void restoreBase(Path board, Path directory, String branch) {
    final String head = verifyBranch(directory, branch);
    final String base = ref(board, GitRefNames.TICKET_BASES + branch)
        .orElseThrow(GitFailure.BASE_MISSING::failure);
    LocalGitCommand.run(directory, "merge-base", "--is-ancestor", base, head)
        .require("Check the original ticket base");
    LocalGitCommand.run(directory, "update-ref", "--no-deref", BASE, base,
        "0".repeat(base.length())).require("Restore the missing ticket base");
  }

  @Override
  public void verifyImplementation(Path board, Checkout checkout) {
    final GitPreparedCheckout prepared = new GitPreparedCheckout(board, checkout);
    prepared.verifyIdentity();
    prepared.verifyMerge(pending(checkout.directory()));
  }

  @Override
  public void verifyRepair(Path board, Checkout checkout) {
    final Path directory = checkout.directory();
    final String branch = checkout.branch();
    new GitPreparedCheckout(board, checkout).verifyIdentity();
    final Optional<String> pending = ref(directory, "MERGE_HEAD");
    if (checkout.reworkTarget().isEmpty()) {
      if (refreshBlocker(directory).isPresent()) {
        throw GitFailure.REWORK_DIRTY.failure();
      }
      return;
    }
    final String target = checkout.reworkTarget().orElseThrow();
    if (!LocalGitCommand.run(directory, "ls-files", "-u").require("Check conflicts").isEmpty()
        || pending.isPresent() && !pending.get().equals(target)
        || !ref(board, "refs/heads/" + branch).equals(Optional.of(checkout.head()))) {
      throw GitFailure.REWORK_INPUT_CHANGED.failure();
    }
    if (pending.isEmpty()) {
      LocalGitCommand.run(directory, "merge-base", "--is-ancestor", target, checkout.head())
          .require("Verify testing in the ticket history");
    }
    checkResolution(directory, "--cached", target);
    LocalGitCommand.run(directory, "diff", "--check").require("Check the repair diff");
  }

  @Override
  public String repairIndex(Path directory) {
    return LocalGitCommand.run(directory, "write-tree").require("Read the prepared merge tree");
  }

  @Override
  public void requireTicketSource(Checkout checkout, String path) {
    LocalGitCommand.run(checkout.directory(), "ls-files", "--error-unmatch", "--", path)
        .require("Check tracked repair source");
    final String changes = LocalGitCommand.run(checkout.directory(), "diff", "--name-only",
        checkout.reworkTarget().orElseThrow() + "..." + checkout.head(), "--", path)
        .require("Check that the ticket changed this source");
    if (!path.equals(changes)) {
      throw GitFailure.MERGE_CONFLICT_SCOPE.failure();
    }
  }

  @Override
  public void verifyEdits(Path directory, List<String> expected) {
    final String changes = LocalGitCommand.run(directory, "diff", "--name-only")
        .require("Inspect the build repair");
    if (!changes.lines().sorted().toList().equals(expected.stream().sorted().toList())
        || !LocalGitCommand.run(directory, "ls-files", "--others", "--exclude-standard")
            .require("Inspect untracked files").isEmpty()) {
      throw GitFailure.REWORK_DIRTY.failure();
    }
  }

  @Override
  public Optional<String> refreshBlocker(Path directory) {
    return GitTicketRefresh.blocker(directory);
  }

  @Override
  public void recoverRefresh(Path board, Path directory, String branch, Refresh interrupted) {
    new GitRefreshSwap(board, directory, branch, interrupted).recover();
  }

  @Override
  public void refresh(Path board, Path directory, String branch, Refresh request,
      Runnable restart) {
    new GitTicketRefresh(board, directory, branch).refresh(request, restart);
  }

  @Override
  public List<String> changedFiles(Path board, String base, String source) {
    final String changes = LocalGitCommand.exact(board, "diff", "--name-only", "--no-renames",
        "-z", base, source, "--");
    return changes.isEmpty() ? List.of() : Arrays.asList(changes.split("\0"));
  }

  @Override
  public Optional<String> pending(Path directory) {
    final Optional<String> pending = ref(directory, "MERGE_HEAD");
    if (pending.isPresent()) {
      final String head = ref(directory, "HEAD")
          .orElseThrow(GitFailure.REWORK_INPUT_CHANGED::failure);
      final Optional<String> pinned = ref(directory, "refs/canai/rework/" + head);
      if (!pending.equals(pinned)) {
        throw GitFailure.REWORK_PENDING.mismatch(pinned.orElse(null), pending.orElseThrow());
      }
    }
    return pending;
  }

  @Override
  public void requireReviewed(Checkout checkout) {
    final Path directory = checkout.directory();
    if (!checkout.head().equals(verifyBranch(directory, checkout.branch()))
        || pending(directory).isPresent()
        || !LocalGitCommand.run(directory, "status", "--porcelain")
        .require("Inspect the reviewed checkout").isEmpty()) {
      throw GitFailure.DIRTY_RESULT.failure();
    }
  }

  @Override
  public String checkpoint(Path board, Checkout checkout, String message) {
    final Path directory = checkout.directory();
    final String actual = verifyBranch(directory, checkout.branch());
    final Checkout current = checkout.toBuilder().head(actual).build();
    verifyImplementation(board, current);
    if (!actual.equals(checkout.head())) {
      // The commit may have completed just before the process stopped. Accept only our
      // exact receipt and never stage later edits into the recovered checkpoint.
      requireReviewed(current);
      final String receipt = LocalGitCommand.run(directory, "log", "-1", "--format=%P %s")
          .require("Read the item checkpoint");
      if (!receipt.equals(checkout.head() + " " + message)) {
        throw GitFailure.SOURCE_CHANGED.failure();
      }
    }
    final String saved = publish(board, checkout, message);
    if (saved.equals(checkout.head())) {
      throw GitFailure.NO_TICKET_COMMIT.failure();
    }
    requireReviewed(current.toBuilder().head(saved).build());
    return saved;
  }

  @Override
  public void isolateFailedItem(Path board, Checkout checkout) {
    verifyImplementation(board, checkout);
    LocalGitCommand.run(checkout.directory(), "stash", "push", "--include-untracked",
        "--message", "Incomplete sequential subtask").require("Isolate incomplete work");
    requireReviewed(checkout);
  }

  @Override
  public String publish(Path board, Checkout checkout, String commitMessage) {
    final Path directory = checkout.directory();
    final String head = verifyBranch(directory, checkout.branch());
    LocalGitCommand.run(directory, "merge-base", "--is-ancestor", checkout.base(), head)
        .require("Verify the ticket branch retained its starting commit");
    final String reserved = ":(icase)" + CanaiDirectory.NAME;
    if (!LocalGitCommand.run(directory, "diff", "--name-only", checkout.base(), head, "--", reserved)
        .require("Inspect the committed ticket changes").isEmpty()
        || !LocalGitCommand.run(directory, "status", "--porcelain", "--", reserved)
        .require("Inspect board files in the ticket checkout").isEmpty()) {
      throw GitFailure.PROTECTED_DATA_CHANGED.failure();
    }
    final Optional<String> pending = pending(directory);
    if (pending.isPresent() && !pending.equals(checkout.reworkTarget())) {
      throw GitFailure.REWORK_INPUT_CHANGED.failure();
    }
    if (pending.isPresent() || !LocalGitCommand.run(directory, "status", "--porcelain")
        .require("Inspect the implementation checkout").isEmpty()) {
      LocalGitCommand.run(directory, "add", "--all").require("Stage the ticket changes");
      checkout.reworkTarget().ifPresent(target -> checkResolution(directory, "--cached", target));
      final Result staged = LocalGitCommand.run(directory, "diff", "--cached", "--quiet");
      if (staged.exit() == 1 || pending.isPresent() && staged.ok()) {
        LocalGitCommand.run(directory, "commit", "-m", commitMessage)
            .require("Checkpoint the ticket changes");
      } else {
        staged.require("Inspect the staged changes");
      }
    }
    final String saved = verifyBranch(directory, checkout.branch());
    checkout.reworkTarget().ifPresent(target -> {
      LocalGitCommand.run(directory, "merge-base", "--is-ancestor", target, saved)
          .require("Verify that rework includes testing");
      checkResolution(directory, target, saved);
    });
    if (saved.equals(checkout.base())) {
      throw GitFailure.NO_TICKET_COMMIT.failure();
    }
    LocalGitCommand.run(directory, "diff", "--quiet", checkout.base(), saved, "--", reserved)
        .require("Protect board data in the staged result");
    final String branchRef = "refs/heads/" + checkout.branch();
    LocalGitCommand.run(directory, "merge-base", "--is-ancestor", checkout.head(), branchRef)
        .require("Verify the ticket checkout retained its saved checkpoint");
    try {
      LocalGitCommand.transfer(board, "fetch", "--no-tags", "--no-recurse-submodules",
          "--no-write-fetch-head", "--", directory.toString(), saved + ":" + branchRef);
    } catch (final GitCheckoutException e) {
      throw GitFailure.TICKET_PUBLICATION_FAILED.causedBy(e, saved, null);
    }
    final Optional<String> published;
    try {
      published = ref(board, branchRef);
    } catch (final GitCheckoutException e) {
      throw GitFailure.TICKET_PUBLICATION_UNCONFIRMED.causedBy(e, saved, null);
    }
    if (published.filter(saved::equals).isEmpty()) {
      throw GitFailure.TICKET_PUBLICATION_UNCONFIRMED.mismatch(saved, published.orElse(null));
    }
    return saved;
  }

  private static void checkResolution(Path directory, String from, String to) {
    LocalGitCommand.run(directory, "-c", "core.whitespace=-trailing-space,-space-before-tab",
        "diff", "--check", from, to).require("Check the reworked files for conflict markers");
  }

  static String verifyBranch(Path directory, String branch) {
    final Result actual = LocalGitCommand.run(directory, "symbolic-ref", "--quiet", "HEAD");
    if (actual.exit() == 1) {
      throw GitFailure.DETACHED_HEAD.failure();
    }
    if (!actual.require("Read the ticket checkout branch").equals("refs/heads/" + branch)) {
      throw GitFailure.WRONG_BRANCH.failure();
    }
    return LocalGitCommand.run(directory, "rev-parse", "--verify", "HEAD")
        .require("Read the ticket checkout revision");
  }

  static Optional<String> ref(Path directory, String ref) {
    final Result result = LocalGitCommand.run(directory, "rev-parse", "--verify", "--quiet",
        ref + "^{commit}");
    if (result.exit() != 1) {
      result.require("Read ticket reference");
    }
    return result.ok() ? Optional.of(result.output()) : Optional.empty();
  }
}
