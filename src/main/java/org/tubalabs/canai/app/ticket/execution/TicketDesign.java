package org.tubalabs.canai.app.ticket.execution;

import java.io.IOException;
import java.nio.file.Path;
import java.util.Optional;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;
import org.tubalabs.canai.app.ticket.execution.TicketStepAttempts.Invocation;
import org.tubalabs.canai.app.ticket.execution.TicketStepAttempts.Result;
import org.tubalabs.canai.board.hooks.TicketHook;
import org.tubalabs.canai.board.ticket.TicketDbo;
import org.tubalabs.canai.integration.ai.HarnessRequest.Access;
import org.tubalabs.canai.integration.ai.prompts.PromptType;
import org.tubalabs.canai.integration.ai.prompts.PromptWork;
import org.tubalabs.canai.integration.ai.prompts.contract.PromptReply;
import org.tubalabs.canai.integration.git.GitTicketWorkspace.Checkout;

@Component
@RequiredArgsConstructor
class TicketDesign {
  private final TicketStepAttempts attempts;
  private final TicketStepHistory history;
  private final TicketStageHooks hooks;

  void run(TicketExecution execution, Path board, TicketDbo ticket, Checkout checkout)
      throws IOException {
    final long entry = TicketStepHistory.transition(execution).ticketVersion();
    final PromptWork work = PromptWork.builder().progress(history.progress(execution, ticket))
        .sourceRef(Optional.of(checkout.base()))
        .boardCheckout(Optional.of(execution.store().checkout().toString()))
        .build();
    final Path directory = checkout.directory();
    hooks.run(execution, TicketHook.BEGIN_DESIGN, entry, directory, work);
    TicketExecution.checkInterrupted();
    final Optional<Result> answered = attempts.obtain(execution, ticket, new Invocation(
        PromptType.DESIGN, work, ticket.suggestedDesignEngine(), directory, Access.READ_ONLY));
    if (answered.isEmpty()) {
      return;
    }
    final Result result = answered.orElseThrow();
    if (!(result.reply() instanceof PromptReply.Design design)) {
      TicketStepOutcome.park(execution, result);
      return;
    }
    hooks.run(execution, TicketHook.END_DESIGN, entry, directory, work);
    TicketExecution.checkInterrupted();
    execution.owned(() -> execution.store().finishDesign(execution.ticket(),
        design.designDocument()));
  }
}
