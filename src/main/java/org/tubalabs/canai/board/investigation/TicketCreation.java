package org.tubalabs.canai.board.investigation;

import java.io.IOException;
import java.nio.file.Path;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.tubalabs.canai.board.investigation.Conversation.Turn;
import org.tubalabs.canai.board.ticket.persistence.TicketGitRepoStorage;

/** A completed plan turn pins the conversation, files and settings for all later batches. */
public final class TicketCreation {
  final InvestigationStore store;
  final InvestigationFiles files;
  final Turn turn;
  final TicketOrder order;
  final Conversation context;
  final PlanOperations operations = new PlanOperations(this);

  TicketCreation(InvestigationStore store, InvestigationFiles files, Conversation chat, UUID id) {
    this.store = store;
    this.files = files;
    turn = chat.turns().stream().filter(t -> t.message().id().equals(id)
        && t.message().automatic() && t.attempt().status() == ExchangeDbo.Status.COMPLETED)
        .findFirst().orElseThrow();
    order = turn.message().order().orElseThrow();
    context = new Conversation(chat.header(),
        List.copyOf(chat.turns().subList(0, chat.turns().indexOf(turn) + 1)));
  }

  public Conversation context() {
    return context;
  }

  public Optional<BacklogPlan> plan() {
    return turn.backlogPlan();
  }

  public int maximum() {
    return turn.message().kind() == TurnDbo.Kind.SINGLE ? 1 : order.maximum();
  }

  Path directory() {
    return files.turn(turn.message());
  }

  public CreationStateDbo read() throws IOException {
    final Optional<InvestigationSuggestions.Snapshot> snapshot = plan().isEmpty()
        ? Optional.empty() : new InvestigationSuggestions(files).snapshot(
            files.attempt(turn.message(), turn.attempt()), turn.message(), turn.attempt().id());
    if (!plan().equals(snapshot.map(InvestigationSuggestions.Snapshot::plan))) {
      throw new IOException("The approved plan changed.");
    }
    final Path file = directory().resolve("creation.yml");
    if (!files.regular(file)) {
      return CreationStateDbo.plan(turn);
    }
    final CreationStateDbo saved = files.read(file, CreationStateDbo.class);
    if (plan().isPresent() && saved.planRevision() != null
        && !saved.planRevision().equals(plan().orElseThrow().revision())
        && saved.planRevision().equals(snapshot.orElseThrow().revision())) {
      // The snapshot above was verified against its original typed names.
      return checked(saved.toBuilder().planRevision(plan().orElseThrow().revision()).build());
    }
    return checked(saved);
  }

  private CreationStateDbo checked(CreationStateDbo saved) throws IOException {
    if (!saved.attempt().equals(turn.attempt().id())
        || saved.planRevision() != null && !saved.planRevision().equals(
            plan().map(BacklogPlan::revision).orElse(turn.attempt().id()))
        || plan().isPresent() && saved.planRevision() == null) {
      throw new IOException("Mismatched creation plan.");
    }
    return saved;
  }

  public void decide(CreationStateDbo state, String command, String user, String feedback)
      throws IOException {
    final PlanDecisionDbo decision = new PlanDecisionDbo(state.attempt(), state.revision(),
        UUID.randomUUID(), Instant.now(), command, user, feedback);
    files.save(directory().resolve("decisions").resolve(decision.id().toString())
        .resolve("metadata.yml"), decision);
  }

  public record History(List<PlanDecisionDbo> decisions, List<PlanOperationDbo> edits,
                        List<PromotionDbo> created) {
  }

  public History history() throws IOException {
    final List<PlanDecisionDbo> decisions = new ArrayList<>();
    for (final Path dir : files.children(directory().resolve("decisions"))) {
      decisions.add(files.read(dir.resolve("metadata.yml"), PlanDecisionDbo.class));
    }
    decisions.sort(Comparator.comparing(PlanDecisionDbo::at));
    return new History(List.copyOf(decisions), operations.history(), receipts().stream()
        .filter(PromotionDbo::published).sorted(Comparator.comparingInt(PromotionDbo::number))
        .toList());
  }

  public CreationStateDbo save(CreationStateDbo state) throws IOException {
    final CreationStateDbo updated = state.toBuilder().revision(UUID.randomUUID()).build();
    files.save(directory().resolve("creation.yml"), updated);
    return updated;
  }

  public CreationLedger ledger(TicketGitRepoStorage tickets) throws IOException {
    return new CreationLedger(this, tickets, receipts());
  }

  record Coverage(UUID batch, String remaining, boolean complete, boolean editPending) {
  }

  Coverage coverage(UUID batch) throws IOException {
    final Coverage coverage = files.read(directory().resolve("coverage.yml"), Coverage.class);
    if (!batch.equals(coverage.batch())) {
      throw new InvestigationConflict("The staged batch changed.");
    }
    return coverage;
  }

  boolean needsReview(UUID batch) throws IOException {
    return coverage(batch).editPending() && !store.attempts.edited(turn.message(), batch);
  }

  public boolean reviewPending() throws IOException {
    final Optional<PromotionAttempt> pending = store.attempts.pending(turn.message());
    return pending.isPresent() && needsReview(pending.get().id());
  }

  List<PromotionDbo> receipts() throws IOException {
    return store.receipts.list(turn.message());
  }
}
