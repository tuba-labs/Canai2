package org.tubalabs.canai.integration.git;

import java.nio.file.Path;
import java.util.Optional;
import java.util.Set;
import java.util.function.Predicate;
import java.util.function.Supplier;

/** Queries for ticket work without fetching objects or changing refs. */
public interface GitTicketRefs {
  Optional<Match> find(Path board, Path workspace, Supplier<GitRemote> remote,
      Predicate<String> ownsBranch, Set<String> sharedBranches);

  enum Origin {
    BOARD, WORKSPACE, REMOTE, RESERVATION
  }

  record Match(String branch, Origin origin) {
  }
}
