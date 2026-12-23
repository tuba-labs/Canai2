package org.tubalabs.canai.board.investigation;

import java.io.IOException;
import java.nio.file.Path;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.NoSuchElementException;
import java.util.Optional;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import org.tubalabs.canai.board.investigation.PlanOperationDbo.Outcome;
import org.tubalabs.canai.board.ticket.BacklogChange;
import org.tubalabs.canai.board.ticket.PlanReceiptDbo;
import org.tubalabs.canai.board.ticket.TicketOptimisticLockingException;
import org.tubalabs.canai.board.ticket.TicketPriority;
import org.tubalabs.canai.board.ticket.persistence.TicketGitRepoStorage;

/** A target is reserved once per plan. Only a matching ticket journal receipt proves success. */
@RequiredArgsConstructor
final class PlanOperations {
  private final TicketCreation creation;

  private Path directory() {
    return creation.directory().resolve("operations");
  }

  List<PlanOperationDbo> history() throws IOException {
    final List<PlanOperationDbo> entries = new ArrayList<>();
    for (final Path dir : creation.files.children(directory())) {
      final PlanOperationDbo item = creation.files.read(dir.resolve("metadata.yml"),
          PlanOperationDbo.class);
      if (!item.plan().equals(creation.turn.attempt().id())
          || !dir.getFileName().toString().equals(item.id().toString())) {
        throw new IOException("Invalid operation identity.");
      }
      entries.add(item);
    }
    entries.sort(Comparator.comparing(PlanOperationDbo::started));
    return List.copyOf(entries);
  }

  private PlanOperationDbo record(PlanOperationDbo item, Outcome outcome, String detail)
      throws IOException {
    final PlanOperationDbo result = item.toBuilder().outcome(outcome).detail(detail).build();
    creation.files.save(directory().resolve(item.id().toString()).resolve("metadata.yml"), result);
    return result;
  }

  void reconcile(TicketGitRepoStorage tickets) throws IOException {
    for (final PlanOperationDbo item : history()) {
      if (item.outcome() == Outcome.PENDING) {
        final Optional<PlanReceiptDbo> saved = tickets.planReceipts()
            .find(item.change().ticket(), item.id());
        if (saved.isEmpty()) {
          record(item, Outcome.SKIPPED, "Interrupted before commit. No changes replayed.");
        } else if (saved.get().equals(item.receipt())) {
          record(item, Outcome.COMPLETED, "Confirmed by ticket history.");
        } else {
          throw new InvestigationConflict("Resolve the conflicting edit receipt before resuming.");
        }
      }
    }
  }

  List<PlanOperationDbo> settled() throws IOException {
    final List<PlanOperationDbo> results = history();
    if (results.stream().anyMatch(item -> item.outcome() == Outcome.PENDING)) {
      throw new InvestigationConflict("Reconcile interrupted edits before continuing.");
    }
    return results;
  }

  PlanOperationDbo apply(TicketGitRepoStorage tickets, CreationStateDbo state, BacklogChange change)
      throws IOException {
    final BacklogPlan plan = creation.plan().orElseThrow();
    final PlanTargetDbo target = plan.candidates().stream()
        .filter(item -> item.id().equals(change.ticket())).findFirst()
        .orElseThrow(PlanOperations::outside);
    requireValues(plan.scope(), change);
    final List<PlanOperationDbo> entries = settled();
    for (final PlanOperationDbo item : entries) {
      if (item.change().ticket().equals(change.ticket())) {
        if (item.change().equals(change)) {
          return item;
        }
        throw new InvestigationConflict("A different change already reserved this ticket.");
      }
    }
    if (entries.size() >= creation.maximum() - state.registered()) {
      throw new InvestigationConflict("Maximum reached for this plan.");
    }
    final int available = creation.maximum() - entries.size() - 1;
    if (plan.assignments().stream().anyMatch(item -> item.number() > available)) {
      throw new InvestigationConflict("Keep enough slots for approved prerequisite assignments.");
    }
    final PlanOperationDbo item = new PlanOperationDbo(plan.exchange(), UUID.randomUUID(),
        Instant.now(), change, target.version(), Outcome.PENDING, "Checking ticket");
    record(item, Outcome.PENDING, item.detail());
    try {
      final boolean saved = tickets.editBacklog(change, item.receipt(), target.childrenRevision(),
          state.user());
      return saved ? record(item, Outcome.COMPLETED, "Updated")
          : record(item, Outcome.SKIPPED, "Already matches");
    } catch (final TicketOptimisticLockingException | NoSuchElementException changed) {
      return record(item, Outcome.SKIPPED, "Ticket changed or is no longer eligible");
    } catch (final IllegalArgumentException invalid) {
      return record(item, Outcome.FAILED, "Invalid category or dependency. Check for cycles.");
    }
  }

  private static InvestigationConflict outside() {
    return new InvestigationConflict("Outside the approved operations, values or targets.");
  }

  private static void requireValues(PlanScope scope, BacklogChange change) {
    if (!change.priority().isEmpty()
        && !scope.priorities().contains(TicketPriority.valueOf(change.priority()))
        || !scope.categories().containsAll(change.addCategories())
        || !scope.categories().containsAll(change.removeCategories())
        || !scope.dependencies().containsAll(change.addDependencies())
        || !scope.dependencies().containsAll(change.removeDependencies())) {
      throw outside();
    }
  }
}
