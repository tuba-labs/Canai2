package org.tubalabs.canai.board.investigation;

import java.io.IOException;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.function.BooleanSupplier;
import org.tubalabs.canai.board.investigation.CreationBatch.Draft;
import org.tubalabs.canai.board.investigation.CreationStateDbo.Status;
import org.tubalabs.canai.board.investigation.InvestigationPromotion.Selection;
import org.tubalabs.canai.board.investigation.PromotionAttempt.Item;
import org.tubalabs.canai.board.investigation.TicketCreation.Coverage;
import org.tubalabs.canai.board.ticket.BacklogChange;
import org.tubalabs.canai.board.ticket.TicketId;
import org.tubalabs.canai.board.ticket.TicketType;
import org.tubalabs.canai.board.ticket.TicketWork;
import org.tubalabs.canai.board.ticket.evidence.EvidenceText;
import org.tubalabs.canai.board.ticket.persistence.TicketGitRepoStorage;

/** One writer per order. A saved review always takes precedence over another generation. */
public final class CreationLedger {
  private final TicketCreation creation;
  private final TicketGitRepoStorage tickets;
  private final Map<Integer, PromotionDbo> receipts = new HashMap<>();
  private final CreationAssignments assignments;
  private PromotionAttempt staged;

  CreationLedger(TicketCreation creation, TicketGitRepoStorage tickets, List<PromotionDbo> history) {
    this.creation = creation;
    this.tickets = tickets;
    assignments = new CreationAssignments(creation.turn.assignments(), creation.maximum());
    for (final PromotionDbo receipt : history) {
      if (!receipt.published() || receipts.put(receipt.number(), receipt) != null) {
        throw new InvestigationConflict("Resolve conflicting registration receipts.");
      }
    }
  }

  public record Entry(int number, TicketId id, String title, List<TicketId> prerequisites) {
  }

  public List<Entry> page(int first) {
    if (first < 1) {
      throw new IllegalArgumentException("Use a positive ticket number.");
    }
    final List<Entry> page = new ArrayList<>();
    for (int n = first; n <= receipts.size() && page.size() < CreationBatch.SIZE; n++) {
      final TicketId id = receipts.get(n).ticketId();
      final String title = tickets.metadata(id).type() == TicketType.YOLO
          ? "Private ticket" : EvidenceText.safe(tickets.metadata(id).title());
      page.add(new Entry(n, id, title, tickets.dependencies().list(id).stream()
          .filter(link -> tickets.metadata(link).type() != TicketType.YOLO).toList()));
    }
    return page;
  }

  public Optional<BacklogPlan> plan() {
    return creation.plan();
  }

  public List<PlanOperationDbo> edits() throws IOException {
    return creation.operations.history();
  }

  public synchronized PlanOperationDbo edit(CreationStateDbo state, BacklogChange change)
      throws IOException {
    if (state.status() != Status.RUNNING || !state.equals(creation.read())
        || staged != null || pending().isPresent() || state.registered() != receipts.size()) {
      throw new InvestigationConflict("Review the current plan before editing.");
    }
    return creation.operations.apply(tickets, state, change);
  }

  public boolean reviewPending() throws IOException {
    return staged != null && creation.needsReview(staged.id());
  }

  public List<Selection> stagedSelections() {
    return staged.items().stream().map(Item::selection).toList();
  }

  public synchronized void revise(CreationStateDbo state, List<Selection> revisions)
      throws IOException {
    if (state.status() != Status.RUNNING || !state.equals(creation.read()) || !reviewPending()
        || revisions.size() != staged.items().size()
        || pending().filter(staged::equals).isEmpty()) {
      throw new InvestigationConflict("The staged batch changed.");
    }
    final List<Item> items = new ArrayList<>();
    for (final Selection copy : revisions) {
      final Item item = staged.items().get(items.size());
      if (copy.number() != item.selection().number()) {
        throw new InvestigationConflict("The reviewed ticket order changed.");
      }
      final Selection edit = item.selection().toBuilder().title(copy.title()).text(copy.text())
          .goals(copy.goals()).build();
      items.add(new Item(item.receipt(), edit));
    }
    final PromotionAttempt revised = new PromotionAttempt(staged.id(), List.copyOf(items));
    verifySaved(revised, state.registered());
    creation.store.attempts.revise(creation.turn.message(), revised);
    staged = revised;
  }

  public void stage(CreationStateDbo state, CreationBatch batch) throws IOException {
    stage(state, batch, false);
  }

  public synchronized void stage(CreationStateDbo state, CreationBatch batch, boolean editPending)
      throws IOException {
    accept(state, Optional.of(batch), List.of(), editPending, () -> true);
  }

  public synchronized void accept(CreationStateDbo state, Optional<CreationBatch> batch,
      List<BacklogChange> edits, boolean editPending, BooleanSupplier active) throws IOException {
    if (state.status() != Status.RUNNING || !state.equals(creation.read()) || staged != null
        || receipts.size() != state.registered() || pending().isPresent()) {
      throw new InvestigationConflict("Check the current order before submitting another batch.");
    }
    final PlanOperations.Checked checked = edits.isEmpty()
        ? new PlanOperations.Checked(creation.maximum() - state.registered()
            - creation.operations.settled().size(), Map.of())
        : creation.operations.validate(state, edits);
    final PromotionAttempt attempt;
    if (batch.isPresent()) {
      attempt = prepare(state, batch.get(), checked.remaining());
    } else {
      assignments.coverage(state.registered(), true);
      attempt = null;
    }
    for (final BacklogChange change : edits) {
      if (!active.getAsBoolean()) {
        return;
      }
      if (!state.equals(creation.read())) {
        throw new InvestigationConflict("Review the current plan before editing.");
      }
      creation.operations.apply(tickets, state, change, checked);
    }
    if (attempt != null && active.getAsBoolean()) {
      final CreationBatch value = batch.orElseThrow();
      creation.files.save(creation.directory().resolve("coverage.yml"),
          new Coverage(attempt.id(), value.remaining(), value.complete(), editPending));
      creation.store.attempts.begin(creation.turn.message(), attempt);
      staged = attempt;
    }
  }

  private PromotionAttempt prepare(CreationStateDbo state, CreationBatch batch, int remaining)
      throws IOException {
    if (batch.tickets().size() > remaining) {
      throw new IllegalArgumentException("Maximum tickets exceeded. Submit at most "
          + remaining + " more tickets including prerequisites.");
    }
    final List<Item> items = new ArrayList<>();
    final Set<TicketId> required = new HashSet<>();
    assignments.coverage(state.registered() + batch.tickets().size(), batch.complete());
    for (final Draft draft : batch.tickets()) {
      final Selection edit = draft.selection(creation.order, receipts.size() + items.size() + 1);
      requireType(edit);
      edit.validate(creation.context, List.of());
      assignments.check(edit);
      required.addAll(edit.dependsOnTicketIds());
      for (final int number : edit.dependsOn()) {
        if (number <= receipts.size()) {
          final TicketId earlier = receipts.get(number).ticketId();
          if (edit.dependsOnTicketIds().contains(earlier)) {
            throw new InvestigationConflict("Use only the proposal number for " + earlier + ".");
          }
          required.add(earlier);
        }
      }
      final PromotionDbo receipt = new PromotionDbo(creation.turn.message().id(), UUID.randomUUID(),
          edit.number(), tickets.tickets().newDraftId(), false);
      items.add(new Item(receipt, edit));
    }
    PromotionDrafts.validate(creation.turn, items, tickets, creation.store, creation.context);
    CreationAssignments.validate(tickets.dependencies(), List.copyOf(required));
    return new PromotionAttempt(UUID.randomUUID(), items);
  }

  private void requireType(Selection edit) {
    final TicketWork work = Optional.ofNullable(edit.work()).orElse(TicketWork.IMPLEMENTATION);
    if (plan().filter(value -> !value.scope().create().contains(work.type())).isPresent()) {
      throw new InvestigationConflict("Ticket type outside the approved plan.");
    }
  }

  private Optional<PromotionAttempt> pending() throws IOException {
    return creation.store.attempts.pending(creation.turn.message());
  }

  public synchronized boolean recover(CreationStateDbo state) throws IOException {
    creation.operations.reconcile(tickets);
    final Optional<PromotionAttempt> saved = pending();
    if (saved.isEmpty()
        || saved.get().items().getLast().selection().number() <= state.registered()) {
      if (saved.isPresent()) {
        finish(saved.get());
      }
      if (receipts.size() != state.registered()) {
        throw new InvestigationConflict("Restore missing registration receipts before resuming.");
      }
      return false;
    }
    final PromotionAttempt attempt = saved.get();
    if (creation.needsReview(attempt.id())) {
      verifyUnregistered(state, attempt);
      staged = attempt;
      return false;
    }
    publish(state, attempt, true);
    staged = null;
    return true;
  }

  private void verifyUnregistered(CreationStateDbo state, PromotionAttempt attempt)
      throws IOException {
    if (state.status() != Status.RUNNING || !state.equals(creation.read())
        || receipts.size() != state.registered()) {
      throw new InvestigationConflict("Check the interrupted review before resuming.");
    }
    assignments.coverage(state.registered() + attempt.items().size(),
        creation.coverage(attempt.id()).complete());
    verifySaved(attempt, state.registered());
    final PromotionTargets targets = new PromotionTargets(tickets,
        creation.turn.message().investigationId());
    for (final Item item : attempt.items()) {
      if (targets.resolve(item.receipt(), Optional.of(attempt.id())).isPresent()) {
        throw new InvestigationConflict("Check the existing ticket before retrying review.");
      }
    }
  }

  public synchronized void publish(CreationStateDbo state) throws IOException {
    if (staged == null) {
      if (plan().filter(value -> value.scope().edits()).isPresent() && !edits().isEmpty()
          && state.equals(creation.read()) && pending().isEmpty()) {
        assignments.coverage(state.registered(), true);
        creation.operations.reconcile(tickets);
        creation.save(state.toBuilder().status(Status.COMPLETE).build());
        return;
      }
      throw new InvestigationConflict("No operations received. Check the engine and resume.");
    }
    publish(state, staged, false);
    staged = null;
  }

  private void publish(CreationStateDbo state, PromotionAttempt attempt, boolean recovery)
      throws IOException {
    final Coverage coverage = creation.coverage(attempt.id());
    final int count = Math.addExact(state.registered(), attempt.items().size());
    final int total = Math.addExact(count, edits().size());
    if (state.status() != Status.RUNNING || !state.equals(creation.read())
        || total > creation.maximum()
        || attempt.items().size() > CreationBatch.SIZE) {
      throw new InvestigationConflict("Check the interrupted registration against its plan.");
    }
    if (coverage.editPending() && (!creation.store.attempts.edited(creation.turn.message(),
        attempt.id()) || pending().filter(attempt::equals).isEmpty())) {
      throw new InvestigationConflict("Finish automatic AI review before registering this batch.");
    }
    if (recovery) {
      assignments.coverage(count, coverage.complete());
      verifySaved(attempt, state.registered());
    }
    synchronized (tickets.dependencies()) {
      for (final Item item : attempt.items()) {
        final List<TicketId> links = item.selection().dependsOnTicketIds();
        if (!links.isEmpty()) {
          CreationAssignments.validate(tickets.dependencies(), links);
        }
      }
      final UUID id = creation.turn.message().investigationId();
      final List<PromotionDbo> earlier = attempt.items().stream()
          .flatMap(item -> item.selection().dependsOn().stream()).distinct()
          .filter(number -> number <= state.registered()).map(receipts::get).toList();
      final PromotionTargets targets = recovery ? new PromotionTargets(tickets, id)
          : new PromotionTargets(tickets, id, earlier);
      new PromotionPublisher(creation.store, tickets, targets).publish(creation.context,
          creation.turn, attempt, receipts, state.user());
    }
    final Status next = coverage.complete() ? Status.COMPLETE
        : total == creation.maximum() ? Status.LIMIT : Status.RUNNING;
    final String error = next == Status.LIMIT
        ? "Maximum reached. Start a new order for the remaining work." : "";
    creation.save(state.toBuilder().registered(count).remaining(coverage.remaining())
        .status(next).error(error).build());
    finish(attempt);
  }

  private void verifySaved(PromotionAttempt attempt, int registered) {
    int expected = registered + 1;
    for (final Item item : attempt.items()) {
      final Selection edit = item.selection();
      final Draft draft = new Draft(edit.number(), edit.title(), edit.text(), edit.goals(),
          edit.categories(), List.copyOf(edit.attachmentIds()), edit.dependsOn(), edit.work(),
          edit.dependsOnTicketIds(), edit.templateValues());
      assignments.check(edit);
      if (item.editor().isPresent() || !draft.selection(creation.order, expected++).equals(edit)) {
        throw new InvestigationConflict("Review changed registration options before resuming.");
      }
      requireType(edit);
      edit.validate(creation.context, List.of());
    }
  }

  private void finish(PromotionAttempt attempt) throws IOException {
    creation.store.attempts.finish(creation.turn.message(), attempt.id());
  }
}
