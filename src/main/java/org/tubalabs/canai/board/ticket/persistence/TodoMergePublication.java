package org.tubalabs.canai.board.ticket.persistence;

import java.io.IOException;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import org.tubalabs.canai.board.ticket.TicketDbo;
import org.tubalabs.canai.board.ticket.TicketId;
import org.tubalabs.canai.board.ticket.TicketOptimisticLockingException;
import org.tubalabs.canai.board.ticket.TicketReferenceDbo;
import org.tubalabs.canai.board.ticket.TicketType;
import org.tubalabs.canai.board.ticket.boardstate.TicketStatus;
import org.tubalabs.canai.board.ticket.cancellation.TicketCancellationDbo;
import org.tubalabs.canai.board.ticket.cancellation.TicketCancellationDbo.State;
import org.tubalabs.canai.board.ticket.persistence.TodoMergeDbo.Dependent;
import org.tubalabs.canai.board.ticket.persistence.TodoMergeDbo.Original;
import org.tubalabs.canai.board.ticket.persistence.files.TicketWrite;
import org.tubalabs.canai.board.ticket.persistence.records.ChildRecords;

record TodoMergePublication(TicketBoard board, TicketGitRepoStorage store, FileTickets core,
                            ChildRecords<TicketReferenceDbo> references,
                            ChildRecords<TicketCancellationDbo> cancellations) {
  void stage(TodoMergeDbo plan, TicketWrite write) throws IOException {
    for (final Original source : plan.originals()) {
      references.stage(write, source.reference(plan.replacement()), Optional.empty());
    }
  }

  void finish(TodoMergeDbo plan) {
    final TicketId replacement = plan.replacement();
    final Set<TicketId> sources = new LinkedHashSet<>();
    for (final Original source : plan.originals()) {
      if (references.find(replacement, source.link())
          .filter(source.reference(replacement)::equals).isEmpty()) {
        throw changed(replacement);
      }
      sources.add(source.id());
    }
    for (final Dependent dependent : plan.dependents()) {
      redirect(dependent, sources, replacement);
    }
    for (final Original source : plan.originals()) {
      archive(source, plan);
    }
  }

  private void redirect(Dependent dependent, Set<TicketId> sources, TicketId replacement) {
    final TicketId id = dependent.id();
    final List<TicketId> before = store.dependencies().list(id);
    if (before.contains(replacement) && before.stream().noneMatch(sources::contains)) {
      return;
    }
    requireUnchanged(id, dependent.sequence());
    final Set<TicketId> after = new LinkedHashSet<>(before);
    if (!after.removeAll(sources)) {
      throw changed(id);
    }
    after.add(replacement);
    final List<TicketId> parents = List.copyOf(after);
    store.dependencies().validate(id, parents);
    core.saveWithChildren(core.find(id).orElseThrow(),
        (ticket, write) -> store.dependencies().stage(write, id, before, parents));
  }

  private void archive(Original source, TodoMergeDbo plan) {
    final TicketId id = source.id();
    final TicketId replacement = plan.replacement();
    final TicketDbo ticket = core.find(id).orElseThrow();
    if (ticket.status() == TicketStatus.DONE && store.cancellations().current(id)
        .flatMap(TicketCancellationDbo::replacement).filter(replacement::equals).isPresent()) {
      return;
    }
    requireUnchanged(id, source.sequence());
    if (ticket.status() != TicketStatus.TODO || ticket.type() != TicketType.IMPLEMENTATION) {
      throw changed(id);
    }
    final TicketDbo archived = ticket.toBuilder().ready(false).status(TicketStatus.DONE)
        .ticketSubState(Optional.empty()).build();
    core.saveWithChildren(archived, (saved, write) -> {
      final TicketCancellationDbo cancellation = new TicketCancellationDbo(id, UUID.randomUUID(),
          saved.version(), plan.user(), board.now(), Optional.empty(), State.CANCELED,
          Optional.empty(), "Merged into " + replacement + ". Work continues there.",
          Optional.empty(), Optional.of(replacement));
      cancellations.stage(write, cancellation, Optional.empty());
      references.stage(write, source.reference(replacement).reverse(), Optional.empty());
    });
  }

  private void requireUnchanged(TicketId id, long expected) {
    if (board.readAt(id, board.files()::sequence) != expected
        || store.leases().current(id).isPresent()) {
      throw changed(id);
    }
  }

  private static TicketOptimisticLockingException changed(TicketId id) {
    return new TicketOptimisticLockingException("Check interrupted merge for " + id + ".");
  }
}
