package org.tubalabs.canai.app.investigation;

import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import java.util.function.BooleanSupplier;
import lombok.AccessLevel;
import lombok.RequiredArgsConstructor;
import org.tubalabs.canai.app.board.registration.BoardBaseDbo;
import org.tubalabs.canai.app.ticket.edit.DraftEditing;
import org.tubalabs.canai.app.ticket.edit.DraftText;
import org.tubalabs.canai.board.investigation.Conversation;
import org.tubalabs.canai.board.investigation.CreationBatch;
import org.tubalabs.canai.board.investigation.CreationLedger;
import org.tubalabs.canai.board.investigation.CreationStateDbo;
import org.tubalabs.canai.board.investigation.InvestigationConflict;
import org.tubalabs.canai.board.investigation.InvestigationPromotion.Selection;
import org.tubalabs.canai.board.investigation.InvestigationStore;
import org.tubalabs.canai.board.investigation.PlanOperationDbo;
import org.tubalabs.canai.board.investigation.PlanTargetDbo;
import org.tubalabs.canai.board.ticket.TicketType;
import org.tubalabs.canai.integration.ai.EngineChoice;
import org.tubalabs.canai.integration.ai.prompts.contract.PromptReply;

/** One execution attempt can edit reviewed targets and submit at most one batch. */
@RequiredArgsConstructor(access = AccessLevel.PACKAGE)
public final class CreationSession implements AutoCloseable {
  private final BoardBaseDbo board;
  private final CreationStateDbo state;
  private final int maximum;
  private final CreationLedger ledger;
  private final BooleanSupplier active;
  private boolean closed;
  private boolean edit;

  void prepareStructuredReply(boolean enabled) {
    edit = enabled;
  }

  List<CreationLedger.Entry> registered() {
    final List<CreationLedger.Entry> entries = new ArrayList<>();
    for (int first = 1; first <= state.registered(); first += CreationBatch.SIZE) {
      entries.addAll(ledger.page(first));
    }
    return List.copyOf(entries);
  }

  List<PlanOperationDbo> edits() throws IOException {
    return ledger.edits();
  }

  synchronized void accept(PromptReply.Batch reply) throws IOException {
    close();
    if (active.getAsBoolean() && !Thread.currentThread().isInterrupted()) {
      ledger.accept(state, reply.batch(), reply.edits(), edit, active);
    }
  }

  boolean reviewPending() throws IOException {
    return ledger.reviewPending();
  }

  // Release the generating harness and close its MCP session before admitting another reader.
  void editDrafts(DraftEditing editing, InvestigationStore store, Conversation chat,
      EngineChoice engine, Optional<UUID> investigator, String response) throws IOException {
    close();
    if (!active.getAsBoolean() || !reviewPending()) {
      return;
    }
    final List<Selection> originals = ledger.stagedSelections();
    final List<DraftText> text = originals.stream().map(item -> new DraftText(item.number(),
        item.title(), item.text(), item.goals(), item.templateValues(),
        item.work() != null && item.work().type() == TicketType.SEQUENTIAL)).toList();
    final DraftEditing.Result reviewed = editing.investigation(board, store, chat, engine,
        investigator, response, text, originals);
    if (reviewed.failed() || !active.getAsBoolean() || Thread.currentThread().isInterrupted()) {
      throw new InvestigationConflict(DraftEditing.WARNING);
    }
    final List<Selection> revised = new ArrayList<>();
    for (final DraftText copy : reviewed.drafts()) {
      revised.add(originals.get(revised.size()).toBuilder().title(copy.title())
          .text(copy.text()).goals(copy.goals()).build());
    }
    ledger.revise(state, revised);
  }

  public synchronized boolean available(BoardBaseDbo target) {
    return board.equals(target) && !closed && active.getAsBoolean()
        && ledger.plan().map(plan -> plan.board().equals(target.id())
            && plan.exchange().equals(state.attempt())).orElse(true);
  }

  public synchronized boolean permits(BoardBaseDbo target, String tool) {
    return "inspect_creation".equals(tool) && available(target);
  }

  public record Coverage(int registered, int maximum, String remaining, boolean submitted,
                         List<CreationLedger.Entry> tickets, List<PlanTargetDbo> eligible,
                         List<PlanOperationDbo> edits, int remainingLimit) {
  }

  public synchronized Coverage inspect(BoardBaseDbo target, int first) throws IOException {
    check(target);
    final List<PlanOperationDbo> edits = ledger.edits();
    return new Coverage(state.registered(), maximum, state.remaining(), false,
        ledger.page(first), ledger.plan().stream().flatMap(plan -> plan.candidates().stream())
            .skip(first - 1L).limit(CreationBatch.SIZE).toList(),
        edits.stream().skip(first - 1L).limit(CreationBatch.SIZE).toList(),
        maximum - state.registered() - edits.size());
  }

  private void check(BoardBaseDbo target) {
    if (!available(target)) {
      throw new InvestigationConflict("Creation session closed.");
    }
  }

  @Override
  public synchronized void close() {
    closed = true;
  }
}
