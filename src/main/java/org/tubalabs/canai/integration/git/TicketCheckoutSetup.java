package org.tubalabs.canai.integration.git;

import static org.tubalabs.canai.integration.git.LocalGitCommand.run;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Optional;
import lombok.extern.slf4j.Slf4j;
import org.tubalabs.canai.integration.git.LocalGitCommand.Result;
import org.tubalabs.canai.integration.git.RetiredWorkspace.Stage;
import org.tubalabs.canai.tools.RepositoryFiles;

@Slf4j
record TicketCheckoutSetup(Path board, Path directory, String branch, String base, String head) {
  void create(Optional<WorkspacePool> pool) {
    try {
      final Path parent = Files.createDirectories(directory.getParent());
      final RetiredWorkspace staging = new RetiredWorkspace(parent, new RepositoryFiles(parent));
      if (pool.isPresent() && reuse(staging, pool.orElseThrow())) {
        return;
      }
      // A same-volume move without replacement preserves even a non-directory obstruction.
      try (final Stage stage = staging.stage()) {
        final ReusableCheckout checkout = new ReusableCheckout(Files.createDirectory(stage.tree()));
        checkout.initialize(base);
        prepare(checkout, false);
        Files.move(stage.tree(), directory);
      }
    } catch (final IOException e) {
      throw GitFailure.CHECKOUT_CREATE_FAILED.causedBy(e);
    }
  }

  private boolean reuse(RetiredWorkspace staging, WorkspacePool pool) throws IOException {
    try (final Stage stage = staging.stage()) {
      final Optional<String> claimed = pool.claim(stage.tree());
      if (claimed.isEmpty()) {
        return false;
      }
      final ReusableCheckout checkout = new ReusableCheckout(stage.tree());
      checkout.reclaim(claimed.orElseThrow());
      prepare(checkout, true);
      Files.move(stage.tree(), directory);
      return true;
    } catch (final GitCheckoutException | IOException failure) {
      if (Thread.currentThread().isInterrupted() || !Files.notExists(directory)
          || failure instanceof GitOperationException operation
          && operation.failure() == GitFailure.TRANSFER_STALLED) {
        throw failure;
      }
      log.debug("Discarding an unusable idle checkout", failure);
      return false;
    }
  }

  private void prepare(ReusableCheckout checkout, boolean detached) {
    final Path path = checkout.tree();
    checkout.fetch(board, head, detached);
    run(path, "update-ref", GitTicketCli.BASE, base).require("Record the ticket base");
    for (final String field : List.of("user.name", "user.email")) {
      final Result identity = run(board, "config", "--get", field);
      if (identity.ok()) {
        run(path, "config", "--local", field, identity.output())
            .require("Configure the ticket checkout identity");
      }
    }
    LocalGitCommand.transfer(path, "switch", "-c", branch, head);
    if (!GitTicketCli.verifyBranch(path, branch).equals(head)
        || !GitTicketCli.ref(path, GitTicketCli.BASE).equals(Optional.of(base))) {
      throw GitFailure.HEAD_MISMATCH.failure();
    }
    checkout.requireClean();
  }
}
