package org.tubalabs.canai.board.ticket.persistence;

import java.util.Optional;
import java.util.UUID;
import org.tubalabs.canai.board.ticket.TicketDbo;
import org.tubalabs.canai.board.ticket.TicketId;
import org.tubalabs.canai.board.ticket.TicketOptimisticLockingException;
import org.tubalabs.canai.board.ticket.TicketType;
import org.tubalabs.canai.board.ticket.boardstate.TicketStatus;
import org.tubalabs.canai.board.ticket.boardstate.TicketSubState;
import org.tubalabs.canai.board.ticket.testablegoal.ManualTestReadiness;
import org.tubalabs.canai.board.ticket.work.TicketMergeDbo;

/** Both decisions close the tested iteration and retain the exact published merge. */
public enum TestResolution {
  FIX(TicketStatus.RUNNING.substate().IMPLEMENTING),
  REVERT(TicketStatus.RUNNING.substate().REVERTING);

  private final TicketSubState step;

  TestResolution(TicketSubState step) {
    this.step = step;
  }

  public void queue(TicketGitRepoStorage store, TicketId id, long version, int iteration) {
    queue(store, id, version, iteration, Optional.empty());
  }

  public void queue(TicketGitRepoStorage store, TicketId id, long version, int iteration,
      Optional<TicketId> replacement) {
    synchronized (store.dependencies()) {
      replacement.ifPresent(other -> {
        if (this != REVERT || other.equals(id) || store.tickets().find(other)
            .filter(ticket -> ticket.type() == TicketType.IMPLEMENTATION).isEmpty()) {
          throw new IllegalArgumentException("Choose another implementation ticket on this board.");
        }
      });
      resolve(store, id, version, iteration, replacement);
    }
  }

  private void resolve(TicketGitRepoStorage store, TicketId id, long version, int iteration,
      Optional<TicketId> replacement) {
    store.readConsistently(id, () -> {
      final TicketDbo ticket = store.tickets().find(id).orElseThrow();
      if (ticket.version() != version || ticket.responseVersion() != iteration
          || ticket.status() != TicketStatus.TEST
          || ManualTestReadiness.check(store, ticket.metadata()) != ManualTestReadiness.FAILED) {
        throw new TicketOptimisticLockingException("The failed test changed.");
      }
      final TicketMergeDbo tested = store.tested(id, iteration).orElseThrow(() ->
          new TicketOptimisticLockingException("The tested commit is missing."));
      final UUID key = TicketMergeDbo.testedKey(id, iteration);
      if (!tested.id().equals(key)) {
        store.merges().create(id, () -> tested.toBuilder().id(key).build());
      }
      final TicketDbo next = ticket.toBuilder().status(TicketStatus.RUNNING)
          .ticketSubState(Optional.of(step)).ready(true).build();
      if (this == REVERT) {
        final TicketMergeDbo revert = new TicketMergeDbo(id, TicketMergeDbo.key(id),
            tested.verified().orElseThrow(), Optional.empty(), Optional.empty())
            .toBuilder().replacement(replacement).build();
        return store.beginIntegration(next, revert);
      }
      return store.tickets().saveTicket(next);
    });
  }
}
