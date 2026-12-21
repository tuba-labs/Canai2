package org.tubalabs.canai.board.ticket.persistence;

import java.util.Optional;
import java.util.function.Consumer;
import lombok.AccessLevel;
import lombok.RequiredArgsConstructor;
import org.tubalabs.canai.board.ticket.TicketId;
import org.tubalabs.canai.board.ticket.TicketMetadata;
import org.tubalabs.canai.board.ticket.TicketOptimisticLockingException;
import org.tubalabs.canai.board.ticket.TicketType;
import org.tubalabs.canai.board.ticket.boardstate.TicketStatus;

@RequiredArgsConstructor(access = AccessLevel.PACKAGE)
public final class FileTicketDeletion {
  private final TicketBoard board;
  private final FileTicketLeases leases;
  private final FileReleases releases;
  private final TicketDependencies dependencies;

  public Confirmation inspect(TicketId id) {
    synchronized (dependencies) {
      final TicketMetadata ticket = board.at(id, board::metadata);
      return new Confirmation(ticket, blocker(ticket));
    }
  }

  public void delete(TicketId id, long version, Consumer<TicketMetadata> verifyBranches) {
    synchronized (dependencies) {
      deleteLocked(id, version, verifyBranches);
    }
  }

  private void deleteLocked(TicketId id, long version, Consumer<TicketMetadata> verifyBranches) {
    // Ticket type is immutable. Take the release lock before reacquiring the ticket lock.
    if (board.at(id, board::metadata).type() == TicketType.RELEASE_CANDIDATE) {
      synchronized (releases) {
        deleteDraft(id, version, verifyBranches);
      }
      return;
    }
    deleteDraft(id, version, verifyBranches);
  }

  private void deleteDraft(TicketId id, long version, Consumer<TicketMetadata> verifyBranches) {
    board.at(id, directory -> {
      final TicketMetadata ticket = board.metadata(directory);
      final Optional<String> blocker = blocker(ticket);
      if (blocker.isPresent()) {
        throw new TicketOptimisticLockingException(blocker.orElseThrow());
      }
      if (ticket.version() != version) {
        throw new TicketOptimisticLockingException("The ticket changed. Reopen the confirmation.");
      }
      verifyBranches.accept(ticket);
      if (ticket.type() == TicketType.RELEASE_CANDIDATE) {
        releases.clearDraftPointer(id);
      }
      if (ticket.type() == TicketType.YOLO) {
        board.writes().clearRuns(id);
      }
      board.writes().deleteTicket(id, directory, () -> {
        board.locations.deleted(id);
        board.headers.invalidate(id);
        board.timeLog().deleted(ticket);
      });
      return null;
    });
  }

  private Optional<String> blocker(TicketMetadata ticket) {
    if (ticket.status() != TicketStatus.TODO) {
      return Optional.of("Only To do tickets can be deleted.");
    }
    if (leases.current(ticket.id()).isPresent()) {
      return Optional.of("A worker has claimed this ticket.");
    }
    return dependencies.deletionBlocker(ticket.id());
  }

  public record Confirmation(TicketMetadata ticket, Optional<String> blocker) {
  }
}
