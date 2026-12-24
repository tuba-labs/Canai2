package org.tubalabs.canai.board.ticket.persistence;

import java.util.ArrayList;
import java.util.List;
import java.util.NoSuchElementException;
import java.util.Optional;
import java.util.function.Predicate;
import org.tubalabs.canai.board.ticket.TicketId;
import org.tubalabs.canai.board.ticket.TicketMetadata;
import org.tubalabs.canai.board.ticket.TicketOptimisticLockingException;
import org.tubalabs.canai.board.ticket.work.ReleaseMemberDbo;
import org.tubalabs.canai.board.ticket.work.TicketMergeDbo;

/** Includes only published changes reachable from the candidate at the instant of capture. */
record ReleaseMembership(TicketBoard board, TicketGitRepoStorage store) {
  List<ReleaseMemberDbo> capture(TicketId release, Predicate<String> included) {
    final List<ReleaseMemberDbo> members = new ArrayList<>();
    for (final TicketId id : board.indexed(board.locations::activeIds)) {
      try {
        store.readConsistently(id, () -> member(release, store.metadata(id), included))
            .ifPresent(members::add);
      } catch (final NoSuchElementException e) {
        // The ticket was deleted after the scan collected its ID.
      }
    }
    return List.copyOf(members);
  }

  private Optional<ReleaseMemberDbo> member(TicketId release, TicketMetadata ticket,
      Predicate<String> included) {
    if (!ticket.type().implementation() || ticket.health().filter(state -> state.noChanges())
        .isPresent()) {
      return Optional.empty();
    }
    final TicketId id = ticket.id();
    final int iteration = ticket.responseVersion();
    if (store.reviewOnly(id, iteration)) {
      return Optional.empty();
    }
    if (iteration == 0) {
      if (store.merges().find(id, TicketMergeDbo.key(id)).flatMap(TicketMergeDbo::verified)
          .filter(included).isPresent()) {
        throw new TicketOptimisticLockingException(id + " is finishing its first merge.");
      }
      return Optional.empty();
    }
    final String commit = store.tested(id, iteration).flatMap(TicketMergeDbo::verified)
        .orElseThrow(() -> new TicketOptimisticLockingException(id
            + " has no confirmed testing commit. Check its history."));
    if (!included.test(commit)) {
      throw new TicketOptimisticLockingException(id
          + " has a tested commit missing from the testing branch. Check its history.");
    }
    return Optional.of(new ReleaseMemberDbo(release, ReleaseMemberDbo.key(release, id),
        id, iteration, commit));
  }
}
