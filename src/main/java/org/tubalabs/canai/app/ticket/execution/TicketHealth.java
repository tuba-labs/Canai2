package org.tubalabs.canai.app.ticket.execution;

import java.io.IOException;
import java.util.Optional;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;
import org.tubalabs.canai.app.board.registration.BoardBaseService;
import org.tubalabs.canai.app.health.HealthInvestigation;
import org.tubalabs.canai.app.health.HealthReport;
import org.tubalabs.canai.app.prompts.BoardPromptManager;
import org.tubalabs.canai.app.settings.BoardSettingsManager;
import org.tubalabs.canai.app.ticket.execution.TicketStepAttempts.Invocation;
import org.tubalabs.canai.app.ticket.execution.TicketStepAttempts.Result;
import org.tubalabs.canai.board.ticket.TicketDbo;
import org.tubalabs.canai.board.ticket.health.CodeHealthDbo;
import org.tubalabs.canai.board.ticket.health.CodeHealthDbo.Phase;
import org.tubalabs.canai.board.ticket.prompts.TicketDiagnosticDbo;
import org.tubalabs.canai.board.ticket.prompts.TicketDiagnosticDbo.Origin;
import org.tubalabs.canai.integration.ai.prompts.PromptInput;
import org.tubalabs.canai.integration.ai.prompts.PromptType;
import org.tubalabs.canai.integration.ai.prompts.PromptWork;
import org.tubalabs.canai.integration.ai.prompts.RenderedPrompt;
import org.tubalabs.canai.integration.ai.prompts.contract.PromptReply.Health;

@Component
@RequiredArgsConstructor
class TicketHealth {
  private final TicketStepAttempts attempts;
  private final BoardPromptManager prompts;
  private final BoardBaseService boards;
  private final BoardSettingsManager settings;

  void run(TicketExecution execution, TicketDbo ticket) throws IOException {
    final CodeHealthDbo state = ticket.health().orElseThrow();
    if (state.paused() || settings.knowledgeDisabled(execution.board())) {
      return;
    }
    final HealthInvestigation review = HealthInvestigation.load(execution.store(), ticket, prompts);
    if (state.phase() == Phase.SELECT) {
      HealthSelection.decide(execution, ticket, new HealthReport(state, review.batches()));
      return;
    }
    if (state.consumed() >= state.allowance() && execution.recovered().isEmpty()
        && TicketStepHistory.reusableReply(execution, ticket).isEmpty()) {
      final CodeHealthDbo paused = state.pause(execution.store().timeLog().now().toInstant());
      execution.owned(() -> execution.store().tickets().saveTicket(ticket.toBuilder()
          .health(Optional.of(paused)).ready(false)
          .text(new HealthReport(paused, review.batches()).description()).build()));
      return;
    }
    final Invocation invocation = new Invocation(PromptType.CODE_HEALTH, PromptWork.empty(),
        ticket.suggestedDesignEngine(), boards.sourceCheckoutDirectory(execution.board()));
    final Optional<Result> result = attempts.obtain(execution, ticket, invocation, () -> {
      final RenderedPrompt prompt = prompts.forBoard(execution.board()).render(
          PromptType.CODE_HEALTH, new PromptInput.Dream(review.evidence()));
      return new RenderedPrompt(prompt.type(), prompt.text(), prompt.contract(),
          prompt.knowledgeRevisions(), Optional.of(state.knowledge()));
    });
    if (result.isPresent()) {
      record(execution, review, result.orElseThrow());
    }
  }

  private static void record(TicketExecution execution, HealthInvestigation review, Result result) {
    final TicketDbo current = execution.ticket();
    final HealthReport report;
    try {
      report = review.accept((Health) result.reply(), current.health().orElseThrow(),
          execution.store().timeLog().now().toInstant());
    } catch (final IllegalArgumentException invalid) {
      final TicketDiagnosticDbo diagnostic = result.diagnostics()
          .failure(Origin.VALIDATION, "HEALTH_INVALID", "Validate Code health findings")
          .expected("Complete coverage for this batch only.")
          .observed(invalid.getMessage()).build();
      TicketStepAttempts.invalid(execution, diagnostic, diagnostic.observed());
      return;
    }
    final CodeHealthDbo next = report.state();
    final TicketDbo updated = current.toBuilder().health(Optional.of(next))
        .text(report.description()).ready(!next.paused()).build();
    final TicketDbo saved = execution.owned(() ->
        execution.store().acceptHealthBatch(updated, result.request().id()));
    if (next.phase() == Phase.SELECT) {
      HealthSelection.decide(execution, saved, report);
    }
  }
}
