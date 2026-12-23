package org.tubalabs.canai.app.ticket.execution;

import java.io.IOException;
import java.util.Optional;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;
import org.tubalabs.canai.app.dream.DreamAgent;
import org.tubalabs.canai.app.dream.DreamAgent.Review;
import org.tubalabs.canai.app.ticket.execution.TicketStepAttempts.Invocation;
import org.tubalabs.canai.app.ticket.execution.TicketStepAttempts.Result;
import org.tubalabs.canai.board.ticket.TicketDbo;
import org.tubalabs.canai.board.ticket.boardstate.TicketStatus;
import org.tubalabs.canai.board.ticket.prompts.TicketDiagnosticDbo;
import org.tubalabs.canai.board.ticket.prompts.TicketDiagnosticDbo.Origin;
import org.tubalabs.canai.integration.ai.prompts.PromptType;
import org.tubalabs.canai.integration.ai.prompts.PromptWork;
import org.tubalabs.canai.integration.ai.prompts.contract.PromptReply.Dream;

@Component
@RequiredArgsConstructor
class TicketDreaming {
  private final TicketStepAttempts attempts;
  private final DreamAgent dreams;

  void run(TicketExecution execution, TicketDbo ticket) throws IOException {
    final Optional<Review> pending = dreams.open(execution.board(), ticket.id());
    if (pending.isPresent()) {
      final Review review = pending.orElseThrow();
      while (true) {
        TicketExecution.checkInterrupted();
        final Outcome result = process(execution.preparation().next(execution), review);
        if (result == Outcome.STOP) {
          return;
        }
        if (result == Outcome.COMPLETE) {
          break;
        }
      }
    }
    execution.owned(() -> execution.store().tickets().saveTicket(execution.ticket().toBuilder()
        .status(TicketStatus.DONE).ticketSubState(Optional.empty()).ready(false).build()));
  }

  private Outcome process(TicketExecution execution, Review review) throws IOException {
    final Invocation invocation = new Invocation(PromptType.DREAMING, PromptWork.empty(),
        execution.ticket().suggestedImplementationEngine(), review.source());
    final Optional<Result> result = attempts.obtain(execution, execution.ticket(),
        invocation, review::render, review::recorded);
    if (result.isEmpty()) {
      return Outcome.STOP;
    }
    final Result attempt = result.orElseThrow();
    TicketExecution.checkInterrupted();
    try {
      final Dream reply = (Dream) attempt.reply();
      if (review.stage(attempt.request().id(), reply)) {
        return Outcome.CONTINUE;
      }
      review.record(reply);
      return Outcome.COMPLETE;
    } catch (final IllegalArgumentException invalid) {
      final TicketDiagnosticDbo diagnostic = attempt.diagnostics()
          .failure(Origin.VALIDATION, "DREAM_INVALID", "Validate Dreaming findings")
          .expected("Complete coverage and valid citations against the pinned evidence.")
          .observed(invalid.getMessage()).build();
      TicketStepAttempts.invalid(execution, diagnostic, diagnostic.observed());
      return Outcome.STOP;
    }
  }

  private enum Outcome {
    CONTINUE, STOP, COMPLETE
  }
}
