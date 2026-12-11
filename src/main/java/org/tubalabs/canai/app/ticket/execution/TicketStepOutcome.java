package org.tubalabs.canai.app.ticket.execution;

import org.tubalabs.canai.app.ticket.execution.TicketStepAttempts.Result;
import org.tubalabs.canai.board.ticket.prompts.TicketWorkFailureDbo;
import org.tubalabs.canai.integration.ai.prompts.contract.PromptReply;

final class TicketStepOutcome {
  private TicketStepOutcome() {
  }

  static void park(TicketExecution execution, Result result) {
    switch (result.reply()) {
      case PromptReply.Questions questions -> execution.owned(() -> execution.store().input()
          .request(execution.id(), execution.ticket().version(), questions.questions()));
      case PromptReply.Failure failure -> fail(execution, result, failure.reason()
          + (failure.progress().isBlank() ? "" : "\n\n" + failure.progress()));
      default -> throw new IllegalStateException("Unexpected reply for the ticket work step.");
    }
  }

  static void fail(TicketExecution execution, Result result, String explanation) {
    execution.owned(() -> {
      execution.store().recordWorkFailure(new TicketWorkFailureDbo(execution.id(),
          result.request().id(), explanation));
      return null;
    });
  }
}
