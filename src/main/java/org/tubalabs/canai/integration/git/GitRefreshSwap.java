package org.tubalabs.canai.integration.git;

import static java.nio.file.LinkOption.NOFOLLOW_LINKS;
import static org.tubalabs.canai.integration.git.GitTicketCli.ref;
import static org.tubalabs.canai.integration.git.LocalGitCommand.run;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Optional;
import org.tubalabs.canai.integration.git.GitTicketWorkspace.Refresh;

/** The persisted attempt ID locates both sides of an interrupted directory swap. */
record GitRefreshSwap(Path board, Path directory, String branch, Refresh request) {
  Path stage() {
    return directory.resolveSibling("refresh-" + request.id());
  }

  private Path backup() {
    return directory.resolveSibling("previous-" + request.id());
  }

  String marker() {
    return "refs/canai/refresh/" + request.id();
  }

  private String previous() {
    return "refs/canai/previous/" + request.id();
  }

  private String pin() {
    return GitRefNames.TICKET_BASES + branch;
  }

  void install(boolean exists, Optional<String> base, String prepared, Runnable restart) {
    final String absent = "0".repeat(request.testing().length());
    base.ifPresent(old -> run(board, "update-ref", previous(), old, absent)
        .require("Back up the previous base"));
    try {
      if (exists) {
        Files.move(directory, backup());
      }
      Files.move(stage(), directory);
      run(board, "update-ref", pin(), request.testing(), base.orElse(absent))
          .require("Advance the ticket base");
      if (!prepared.equals(GitTicketCli.verifyBranch(directory, branch))
          || !ref(directory, GitTicketCli.BASE).equals(ref(board, pin()))
          || ref(board, pin()).filter(request.testing()::equals).isEmpty()
          || GitTicketRefresh.blocker(directory).isPresent()) {
        throw new GitCheckoutException("The installed checkout changed.");
      }
      restart.run();
    } catch (final IOException | RuntimeException failure) {
      // An uncertain ticket write may already have committed. Keep the installed pair intact.
      if (failure instanceof GitRefreshException problem && problem.interrupted()) {
        throw problem;
      }
      try {
        recover();
      } catch (final RuntimeException rollback) {
        failure.addSuppressed(rollback);
        throw GitRefreshException.interrupted(failure);
      }
      throw new GitCheckoutException("Refresh failed. Check the preserved checkout.", failure);
    }
  }

  void recover() {
    try {
      if (Files.isDirectory(directory, NOFOLLOW_LINKS)) {
        final Optional<String> installed = ref(directory, marker());
        if (installed.isEmpty()) {
          return;
        }
        if (GitTicketRefresh.blocker(directory).isPresent()
            || !installed.get().equals(GitTicketCli.verifyBranch(directory, branch))) {
          throw new GitCheckoutException("Review edits to the interrupted checkout first.");
        }
        restoreBase();
        Files.move(directory, stage());
      }
      if (Files.isDirectory(backup(), NOFOLLOW_LINKS)) {
        Files.move(backup(), directory);
      }
    } catch (final IOException e) {
      throw GitRefreshException.interrupted(e);
    }
  }

  private void restoreBase() {
    final Optional<String> old = ref(board, previous());
    if (ref(board, pin()).filter(request.testing()::equals).isPresent()
        && old.filter(request.testing()::equals).isEmpty()) {
      run(board, "update-ref", pin(), old.orElse("0".repeat(request.testing().length())),
          request.testing()).require("Restore the previous ticket base");
    }
  }
}
