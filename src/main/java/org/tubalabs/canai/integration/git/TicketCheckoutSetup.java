package org.tubalabs.canai.integration.git;

import static org.tubalabs.canai.integration.git.LocalGitCommand.run;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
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
      try (final Stage stage = staging.stage()) {
        final ReusableCheckout checkout = new ReusableCheckout(Files.createDirectory(stage.tree()));
        checkout.initialize(base);
        prepare(checkout);
        Files.move(stage.tree(), directory, StandardCopyOption.ATOMIC_MOVE);
      }
    } catch (final IOException e) {
      throw GitFailure.CHECKOUT_CREATE_FAILED.causedBy(e);
    }
  }

  private boolean reuse(RetiredWorkspace staging, WorkspacePool pool) throws IOException {
    try (final Stage stage = staging.stage()) {
      final ReusableCheckout checkout = new ReusableCheckout(stage.tree());
      try {
        final Optional<String> claimed = pool.claim(stage.tree());
        if (claimed.isEmpty()) {
          return false;
        }
        checkout.reclaim(claimed.orElseThrow());
        prepare(checkout);
      } catch (final GitCheckoutException | IOException failure) {
        if (Thread.currentThread().isInterrupted()) {
          throw failure;
        }
        log.debug("Discarding an unusable idle checkout", failure);
        return false;
      }
      Files.move(stage.tree(), directory, StandardCopyOption.ATOMIC_MOVE);
      return true;
    }
  }

  private void prepare(ReusableCheckout checkout) {
    final Path path = checkout.tree();
    checkout.fetch(board, head);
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
