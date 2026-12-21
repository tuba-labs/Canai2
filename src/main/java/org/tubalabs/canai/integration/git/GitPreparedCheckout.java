package org.tubalabs.canai.integration.git;

import static org.tubalabs.canai.integration.git.GitTicketCli.ref;
import static org.tubalabs.canai.integration.git.LocalGitCommand.run;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.util.Optional;
import org.tubalabs.canai.integration.git.GitTicketWorkspace.Checkout;
import org.tubalabs.canai.integration.git.LocalGitCommand.Result;

/** Compare with the snapshot taken before setup, independently of the current testing tip. */
record GitPreparedCheckout(Path board, Checkout checkout) {
  void verifyIdentity() {
    final String head = GitTicketCli.verifyBranch(checkout.directory(), checkout.branch());
    if (!head.equals(checkout.head())) {
      throw GitFailure.IMPLEMENTATION_HEAD_CHANGED.mismatch(checkout.head(), head);
    }
    verifyBase(ref(checkout.directory(), GitTicketCli.BASE));
    verifyBase(ref(board, GitRefNames.TICKET_BASES + checkout.branch()));
    requireAncestor(checkout.base(), GitFailure.BASE_NOT_INCLUDED);
  }

  private void verifyBase(Optional<String> pin) {
    final String actual = pin.orElseThrow(GitFailure.BASE_MISSING::failure);
    if (!actual.equals(checkout.base())) {
      throw GitFailure.BASE_CHANGED.mismatch(checkout.base(), actual);
    }
  }

  void verifyMerge(Optional<String> pending) {
    verifyMergeHead(pending);
    if (pending.isPresent() && !pending.equals(checkout.reworkTarget())) {
      throw GitFailure.REWORK_PENDING.mismatch(checkout.reworkTarget().orElse(null),
          pending.orElseThrow());
    }
    if (pending.isEmpty()) {
      checkout.reworkTarget().ifPresent(target ->
          requireAncestor(target, GitFailure.REWORK_MISSING));
    }
  }

  // A revision lookup alone can resolve just the first parent of a multi-head merge.
  private void verifyMergeHead(Optional<String> pending) {
    final Path file = checkout.directory().resolve(".git/MERGE_HEAD");
    if (pending.isEmpty() && Files.notExists(file, LinkOption.NOFOLLOW_LINKS)) {
      return;
    }
    final String target = pending.orElseThrow(GitFailure.REWORK_PENDING::failure);
    try {
      if (!Files.isRegularFile(file, LinkOption.NOFOLLOW_LINKS)
          || Files.size(file) > target.length() + 2
          || !target.equals(Files.readString(file).strip())) {
        throw GitFailure.REWORK_PENDING.failure();
      }
    } catch (final IOException e) {
      throw GitFailure.REWORK_PENDING.causedBy(e);
    }
  }

  private void requireAncestor(String revision, GitFailure missing) {
    final Result result = run(checkout.directory(), "merge-base", "--is-ancestor", revision,
        checkout.head());
    if (result.exit() == 1) {
      throw missing.mismatch(revision, checkout.head());
    }
    result.require("Check pinned ticket history");
  }
}
