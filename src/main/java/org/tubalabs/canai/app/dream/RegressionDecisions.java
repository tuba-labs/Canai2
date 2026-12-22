package org.tubalabs.canai.app.dream;

import java.io.IOException;
import java.util.Optional;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.tubalabs.canai.app.board.data.BoardMemoryManager;
import org.tubalabs.canai.app.board.registration.BoardBaseDbo;
import org.tubalabs.canai.app.dream.DreamReviewDbo.Dismissal;
import org.tubalabs.canai.app.dream.DreamReviewDbo.Result;
import org.tubalabs.canai.app.dream.DreamReviewDbo.State;
import org.tubalabs.canai.board.knowledge.DreamFinding;
import org.tubalabs.canai.board.memories.DreamCatalog;
import org.tubalabs.canai.board.memories.MemoryDbo;
import org.tubalabs.canai.board.memories.MemoryReviewConflict;
import org.tubalabs.canai.board.memories.MemoryService;
import org.tubalabs.canai.board.ticket.TicketId;
import org.tubalabs.canai.integration.ai.prompts.contract.PromptReply.DreamUpdate;

@Service
@RequiredArgsConstructor
@Slf4j
public final class RegressionDecisions {
  private final DreamReports reports;
  private final RegressionTicket tickets;
  private final RegressionUpdate updates;
  private final BoardMemoryManager memories;

  public DreamUpdate preview(BoardBaseDbo board, UUID run, UUID review, String summary,
      String content, String guidance) throws IOException {
    final DreamInvestigation source = reports.investigation(board, run, review);
    final DreamReviewDbo item = source.review();
    if (!item.editable()) {
      throw new IllegalStateException("This finding cannot be rewritten.");
    }
    final DreamUpdate suggestion = updates.preview(board, source.run(),
        item.edit(item.category(), summary, content), guidance);
    if (!reports.investigation(board, run, review).review().equals(item)) {
      throw new IllegalStateException("This finding changed.");
    }
    return suggestion;
  }

  public void resolve(BoardBaseDbo board, UUID run, UUID review, State outcome,
      Optional<Dismissal> reason) throws IOException {
    final DreamJournal journal = new DreamJournal(reports.directory(board));
    final DreamRunDbo source = journal.run(run);
    final DreamReviewDbo decision = reports.resolve(board, journal, run, review, outcome, reason);
    if (outcome == State.DISMISSED) {
      return;
    }
    final DreamReviewDbo receipt;
    try {
      if (outcome == State.FIX_REGRESSION) {
        final TicketId id = tickets.register(board, source, decision, reserved ->
            journal.save(decision.toBuilder().ticket(Optional.of(reserved)).build()));
        receipt = decision.toBuilder().ticket(Optional.of(id)).result(Optional.of(Result.SAVED))
            .build();
      } else {
        receipt = update(board, source, decision);
      }
    } catch (final IOException | RuntimeException error) {
      log.warn("Could not confirm {} for Dreaming finding {}", outcome, review, error);
      journal.save(journal.review(run, review).toBuilder().result(Optional.of(Result.FAILED))
          .build());
      return;
    }
    journal.save(receipt);
  }

  private DreamReviewDbo update(BoardBaseDbo board, DreamRunDbo run, DreamReviewDbo decision)
      throws IOException {
    final MemoryService products = memories.forBoard(board);
    products.refreshProducts();
    final Optional<MemoryDbo> current = products.find(decision.entry())
        .filter(entry -> entry.revision().equals(decision.expected()));
    if (current.isEmpty()) {
      return decision.toBuilder().result(Optional.of(Result.CONFLICT)).build();
    }
    final MemoryDbo entry = current.orElseThrow();
    final DreamUpdate replacement = updates.generate(board, run, decision);
    final DreamFinding finding = decision.finding();
    final DreamFinding change = new DreamFinding(DreamFinding.Action.UPDATE, finding.kind(),
        finding.target(), Optional.empty(), replacement.summary(), entry.category().getFirst(),
        replacement.content(), finding.citation(), finding.evidence(), finding.reason());
    if (entry.memory().strip().equals(change.content().strip())) {
      return decision.toBuilder().result(Optional.of(Result.UNCHANGED)).build();
    }
    final DreamCatalog catalog = new DreamCatalog(products, memories.lessonsForBoard(board));
    try {
      memories.requireEnabled(board);
      final boolean saved = catalog.apply(change, decision.id(), decision.expected(), "", false,
          () -> {});
      return decision.toBuilder().result(Optional.of(saved ? Result.SAVED : Result.CONFLICT))
          .original(Optional.of(finding)).finding(saved ? change : finding).build();
    } catch (final MemoryReviewConflict conflict) {
      return decision.toBuilder().result(Optional.of(Result.CONFLICT)).build();
    }
  }
}
