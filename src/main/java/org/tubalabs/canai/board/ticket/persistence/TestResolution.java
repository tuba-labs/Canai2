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

/** Resolve one human test iteration under the scheduling and ticket locks. */
public enum TestResolution {
  ACCEPT, FIX, REVERT;

  public void queue(TicketGitRepoStorage store, TicketId id, long version, int iteration) {
    queue(store, id, version, iteration, Optional.empty());
  }

  public void queue(TicketGitRepoStorage store, TicketId id, long version, int iteration,
      Optional<TicketId> replacement) {
    synchronized (store.dependencies()) {
      replacement.ifPresent(other -> {
        if (this != REVERT || other.equals(id) || store.tickets().find(other)
            .filter(ticket -> ticket.type().implementation()).isEmpty()) {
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
          || ticket.status() != TicketStatus.TEST) {
        throw new TicketOptimisticLockingException("The test results changed.");
      }
      if (ticket.type() == TicketType.TEST_FEATURE) {
        final ManualTestReadiness state = ManualTestReadiness.check(store, ticket.metadata());
        if (this == ACCEPT && (state == ManualTestReadiness.PASSED
            || state == ManualTestReadiness.NO_GOALS)) {
          return store.tickets().saveTicket(ticket.toBuilder().status(TicketStatus.DONE).build());
        }
        if (this == FIX && state == ManualTestReadiness.FAILED) {
          return store.tickets().saveTicket(ticket.toBuilder().status(TicketStatus.RUNNING)
              .ticketSubState(Optional.of(TicketStatus.RUNNING.substate().IMPLEMENTING))
              .ready(true).build());
        }
        throw new TicketOptimisticLockingException("Review the current feature checks.");
      }
      if (ticket.type().implementation() && store.reviewOnly(id, iteration)) {
        final ManualTestReadiness state = ManualTestReadiness.check(store, ticket.metadata());
        if (this == ACCEPT && (store.testing().aiOnly(ticket.metadata())
            || state == ManualTestReadiness.PASSED || state == ManualTestReadiness.NO_GOALS)) {
          return store.tickets().saveTicket(ticket.toBuilder().status(TicketStatus.DONE).build());
        }
        if (this == FIX && state == ManualTestReadiness.FAILED) {
          return store.tickets().saveTicket(ticket.toBuilder().status(TicketStatus.RUNNING)
              .ticketSubState(Optional.of(TicketStatus.RUNNING.substate().IMPLEMENTING))
              .ready(true).build());
        }
        throw new TicketOptimisticLockingException("Review the current implementation results.");
      }
      final boolean acceptReview = this == ACCEPT
          && ticket.health().filter(state -> state.noChanges()).isPresent();
      final boolean aiOnly = store.testing().aiOnly(ticket.metadata());
      final ManualTestReadiness required = this == ACCEPT
          ? ManualTestReadiness.PASSED : ManualTestReadiness.FAILED;
      final boolean allowed = aiOnly ? acceptReview
          : ManualTestReadiness.check(store, ticket.metadata()) == required;
      if (!allowed) {
        throw new TicketOptimisticLockingException("The test results changed.");
      }
      if (acceptReview) {
        return store.tickets().saveTicket(ticket.toBuilder().status(TicketStatus.DONE).build());
      }
      if (ticket.type() == TicketType.YOLO) {
        if (this == ACCEPT) {
          store.acceptYolo(ticket);
          return ticket;
        }
        if (this == FIX) {
          return store.tickets().saveTicket(ticket.toBuilder().status(TicketStatus.TODO)
              .ticketSubState(Optional.empty()).ready(false).build());
        }
        throw new IllegalArgumentException("YOLO actions cannot be reverted by Git.");
      }
      if (ticket.maintenance().isPresent()) {
        if (this == FIX) {
          return store.tickets().saveTicket(ticket.toBuilder().status(TicketStatus.RUNNING)
              .ticketSubState(Optional.of(TicketStatus.RUNNING.substate().MAINTENANCE_PLAN))
              .ready(true).build());
        }
        if (this == ACCEPT) {
          return new MaintenanceResults(store).accept(ticket);
        }
        throw new IllegalArgumentException("Maintenance rework requires a new plan.");
      }
      if (this == ACCEPT) {
        throw new IllegalArgumentException("Only maintenance can be accepted here.");
      }
      final TicketMergeDbo tested = store.tested(id, iteration).orElseThrow(() ->
          new TicketOptimisticLockingException("The tested commit is missing."));
      final UUID key = TicketMergeDbo.testedKey(id, iteration);
      if (!tested.id().equals(key)) {
        store.merges().create(id, () -> tested.toBuilder().id(key).build());
      }
      final TicketSubState step = this == FIX ? TicketStatus.RUNNING.substate().IMPLEMENTING
          : TicketStatus.RUNNING.substate().REVERTING;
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
