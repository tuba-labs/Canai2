package org.tubalabs.canai.http;

import java.util.ArrayList;
import java.util.List;
import java.util.NoSuchElementException;
import java.util.Optional;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.tubalabs.canai.app.board.registration.BoardBaseDbo;
import org.tubalabs.canai.app.ticket.execution.DependencyGate;
import org.tubalabs.canai.app.ticket.execution.TicketWorkerActivity;
import org.tubalabs.canai.board.ticket.TicketId;
import org.tubalabs.canai.board.ticket.TicketMetadata;
import org.tubalabs.canai.board.ticket.TicketOptimisticLockingException;
import org.tubalabs.canai.board.ticket.persistence.TicketGitRepoStorage;
import org.tubalabs.canai.tools.ProgressReporter;

@Slf4j
@RequiredArgsConstructor
final class RetryFailedBatch {
  private final BoardBaseDbo board;
  private final TicketGitRepoStorage store;
  private final DependencyGate dependencies;
  private final Optional<TicketWorkerActivity> activity;

  Result run(List<RetrySelection> checks, ProgressReporter updates) {
    return run(checks, Optional.empty(), updates);
  }

  Result single(RetrySelection check, String confirmation, ProgressReporter updates) {
    return run(List.of(check), Optional.of(confirmation), updates);
  }

  private Result run(List<RetrySelection> checks, Optional<String> singleConfirmation,
      ProgressReporter updates) {
    final List<String> queued = new ArrayList<>();
    final List<String> issues = new ArrayList<>();
    int skipped = 0;
    int failed = 0;
    for (int done = 0; done < checks.size(); done++) {
      final RetrySelection check = checks.get(done);
      final TicketId id = check.id();
      BoardBatchResponse.checking(updates, done, checks.size(), id.value());
      try {
        synchronized (store.dependencies()) {
          store.readConsistently(id, () -> queue(check, singleConfirmation));
        }
        queued.add(id.value());
      } catch (final TicketOptimisticLockingException e) {
        skipped++;
        issues.add(id + " skipped. " + e.getMessage());
      } catch (final NoSuchElementException e) {
        skipped++;
        issues.add(id + " skipped. The ticket or failure is no longer available.");
      } catch (final RuntimeException e) {
        failed++;
        log.error("Could not retry {} on board {}", id, board.id(), e);
        issues.add(id + " failed. Could not verify or save the retry. Check Problems.");
      }
    }
    return new Result(checks.size(), queued, skipped, failed, issues);
  }

  private Void queue(RetrySelection check, Optional<String> singleConfirmation) {
    final TicketId id = check.id();
    final TicketMetadata ticket = store.metadata(id);
    if (ticket.ready() || store.leases().current(id).isPresent()
        || activity.filter(workers -> workers.activeTickets(board.id()).contains(id)).isPresent()) {
      throw new TicketOptimisticLockingException("Work is already queued or active.");
    }
    if (RetrySelection.current(store, ticket).filter(check::equals).isEmpty()
        || singleConfirmation.isEmpty() && (!check.batchEligible(store, ticket)
            || store.recoveries().linked(id, check.attempt()))) {
      throw new TicketOptimisticLockingException("The ticket changed or needs individual review.");
    }
    if (!dependencies.snapshot(board, store).check(ticket).allowed()) {
      throw new TicketOptimisticLockingException("Check the ticket's prerequisites.");
    }
    check.queue(store, singleConfirmation.orElse(""));
    return null;
  }

  record Result(int total, List<String> queued, int skipped, int failed, List<String> issues) {
  }
}
