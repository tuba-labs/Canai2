package org.tubalabs.canai.board.ticket.persistence;

import java.io.IOException;
import java.nio.file.Path;
import java.util.Optional;
import lombok.AccessLevel;
import lombok.RequiredArgsConstructor;
import org.tubalabs.canai.board.ticket.TicketId;
import org.tubalabs.canai.board.ticket.TicketMetadata;
import org.tubalabs.canai.board.ticket.TicketOptimisticLockingException;
import org.tubalabs.canai.board.ticket.TicketType;
import org.tubalabs.canai.board.ticket.boardstate.TicketStatus;

/** Transfer a ticket without replaying registration or changing a pending decision. */
@RequiredArgsConstructor(access = AccessLevel.PACKAGE)
public final class TicketMoves {
  private final TicketBoard board;
  private final TicketGitRepoStorage store;

  public record Review(TicketMetadata ticket, long sequence, Optional<String> blocker) {
  }

  public Review inspect(TicketId id) {
    synchronized (store.dependencies()) {
      return board.readAt(id, directory -> review(id, directory));
    }
  }

  private Review review(TicketId id, Path directory) throws IOException {
    final TicketMetadata ticket = board.metadata(directory);
    return new Review(ticket, board.files().sequence(directory), blocker(ticket));
  }

  public void move(TicketId id, long version, long sequence, TicketMoves target) {
    final int order = board.files().root().compareTo(target.board.files().root());
    if (order == 0) {
      throw new TicketOptimisticLockingException("Choose a different board.");
    }
    // Take both scheduling monitors in checkout order, including for opposite moves.
    final TicketDependencies first = (order < 0 ? store : target.store).dependencies();
    final TicketDependencies second = (order < 0 ? target.store : store).dependencies();
    synchronized (first) {
      synchronized (second) {
        transfer(id, version, sequence, target);
      }
    }
  }

  private void transfer(TicketId id, long version, long sequence, TicketMoves target) {
    board.at(id, directory -> {
      final Review current = review(id, directory);
      if (current.ticket().version() != version || current.sequence() != sequence) {
        throw new TicketOptimisticLockingException("The ticket changed. Reopen Move ticket.");
      }
      if (current.blocker().isPresent()) {
        throw new TicketOptimisticLockingException(current.blocker().orElseThrow());
      }
      return target.board.locked(id, () -> {
        target.requireAvailable(id);
        board.writes().moveTo(id, target.board.writes());
        return null;
      });
    });
  }

  private void requireAvailable(TicketId id) throws IOException {
    if (board.locations.occupied(id) || board.writes().unfinished(id)
        || store.leases().reserved(id)) {
      throw new TicketOptimisticLockingException(
          "That board already has this ticket ID or unfinished work for it. Choose another board.");
    }
  }

  private Optional<String> blocker(TicketMetadata ticket) {
    final TicketId id = ticket.id();
    if (store.leases().current(id).isPresent()) {
      return Optional.of("A worker has claimed this ticket. Wait for it to finish.");
    }
    final boolean blocked = ticket.status() == TicketStatus.RUNNING
        && store.blocker(id).isPresent();
    if (!ticket.canMove(blocked) || store.cancellations().current(id).isPresent()) {
      return Optional.of("Move a ticket from To do before marking it ready, or while it needs "
          + "input before handoff. Board-specific work must stay on its original board.");
    }
    if (!store.merges().requireAll(id).isEmpty() || ticket.type() == TicketType.SEQUENTIAL
        && store.subtasks().progress(id).completed() > 0) {
      return Optional.of("This ticket has saved changes tied to the original repository.");
    }
    if (!store.recoveries().history(id).isEmpty()) {
      return Optional.of("Keep the recovery and the failed ticket together on this board.");
    }
    if (!store.origins().requireAll(id).isEmpty()) {
      return Optional.of("This ticket belongs to an investigation on this board. Its creation "
          + "record must stay linked to the ticket.");
    }
    if (!store.dependencies().list(id).isEmpty() || !store.references().list(id).isEmpty()) {
      return Optional.of("Remove prerequisites and See references before moving this ticket.");
    }
    return store.dependencies().removalBlocker(id);
  }
}
