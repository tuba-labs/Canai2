package org.tubalabs.canai.app.dream;

import java.io.IOException;
import java.nio.file.Path;
import java.util.Optional;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;
import org.tubalabs.canai.app.board.data.BoardMemoryManager;
import org.tubalabs.canai.app.board.registration.BoardBaseDbo;
import org.tubalabs.canai.app.board.registration.BoardBaseService;
import org.tubalabs.canai.app.prompts.BoardPromptManager;
import org.tubalabs.canai.board.ticket.TicketId;
import org.tubalabs.canai.integration.ai.prompts.PromptInput;
import org.tubalabs.canai.integration.ai.prompts.PromptType;
import org.tubalabs.canai.integration.ai.prompts.RenderedPrompt;
import org.tubalabs.canai.integration.ai.prompts.contract.PromptReply.Dream;

@Component
@RequiredArgsConstructor
public final class DreamAgent {
  private final BoardBaseService boards;
  private final BoardMemoryManager memories;
  private final BoardPromptManager prompts;
  private final DreamPlanner planner;
  private final DreamReports reports;

  /** A completed journal can outlive an interruption before ticket archival. */
  public Optional<Review> open(BoardBaseDbo board, TicketId ticket) throws IOException {
    memories.requireEnabled(board);
    final DreamJournal journal = new DreamJournal(reports.directory(board));
    final DreamPlanDbo plan = journal.plan(ticket);
    reports.recover(board, journal);
    if (journal.complete(plan.run())) {
      return Optional.empty();
    }
    final DreamScope scope = planner.scope(journal, boards.sourceCheckoutDirectory(board),
        boards.boardCheckoutDirectory(board), plan.testing(),
        memories.revision(board, plan.knowledge()), plan.at(), Optional.of(plan));
    return Optional.of(new Review(board, journal, scope, plan.autoApprove(),
        scope.discovery().isPresent() ? Optional.of(new DreamPages(scope, journal,
            plan.alternateNames()))
            : Optional.empty()));
  }

  @RequiredArgsConstructor
  public final class Review {
    private final BoardBaseDbo board;
    private final DreamJournal journal;
    private final DreamScope scope;
    private final boolean automatic;

    private final Optional<DreamPages> pages;

    private DreamScope batch() {
      return pages.map(DreamPages::current).orElse(scope);
    }

    public Path source() throws IOException {
      memories.requireEnabled(board);
      final Path workspace = journal.workspace(scope.id());
      planner.export(batch(), workspace);
      if (pages.isPresent()) {
        pages.orElseThrow().overview(planner, workspace);
      }
      return workspace;
    }

    public boolean recorded(UUID exchange) {
      return pages.filter(value -> value.recorded(exchange)).isPresent();
    }

    public boolean stage(UUID exchange, Dream reply) throws IOException {
      if (pages.isEmpty() || !pages.get().more()) {
        return false;
      }
      memories.requireEnabled(board);
      pages.get().combined(reply);
      pages.get().save(exchange, reply);
      journal.clearSnapshots(scope.id());
      return true;
    }

    public RenderedPrompt render() throws IOException {
      final RenderedPrompt prompt = prompts.forBoard(board).render(PromptType.DREAMING,
          new PromptInput.Dream(batch().prompt() + pages.map(DreamPages::categories).orElse(""),
              scope.discovery().isPresent()));
      return new RenderedPrompt(prompt.type(), prompt.text(), prompt.contract(),
          prompt.knowledgeRevisions(), Optional.of(scope.catalog().revision()));
    }

    public void record(Dream reply) throws IOException {
      reports.record(board, journal, scope,
          pages.map(value -> value.combined(reply)).orElse(reply), automatic);
      journal.clearSnapshots(scope.id());
      reports.succeeded(board);
    }
  }
}
