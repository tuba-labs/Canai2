package org.tubalabs.canai.app.ticket.execution;

import org.tubalabs.canai.app.ticket.execution.TicketStepAttempts.Result;
import org.tubalabs.canai.board.ticket.persistence.MergeRework;
import org.tubalabs.canai.board.ticket.prompts.TicketWorkFailureDbo;
import org.tubalabs.canai.board.ticket.prompts.TicketWorkFailureDbo.Kind;
import org.tubalabs.canai.integration.ai.prompts.contract.PromptReply;

final class TicketStepOutcome {
  private TicketStepOutcome() {
  }

  static void park(TicketExecution execution, Result result) {
    switch (result.reply()) {
      case PromptReply.Questions questions -> execution.owned(() -> execution.store().input()
          .request(execution.id(), execution.ticket().version(), questions.questions()));
      case PromptReply.Failure failure -> {
        final String explanation = failure.reason()
            + (failure.progress().isBlank() ? "" : "\n\n" + failure.progress());
        if (failure.outcome().equals("build_conflict")) {
          new MergeRework(execution.store()).recordConflict(execution.lease(),
              result.request().id(), explanation);
        } else {
          record(execution, result, explanation, Kind.AGENT);
        }
      }
      default -> throw new IllegalStateException("Unexpected reply for the ticket work step.");
    }
  }

  static void fail(TicketExecution execution, Result result, String explanation) {
    record(execution, result, explanation, Kind.VERIFICATION);
  }

  private static void record(TicketExecution execution, Result result, String explanation,
      Kind kind) {
    execution.owned(() -> {
      execution.store().recordWorkFailure(new TicketWorkFailureDbo(execution.id(),
          result.request().id(), explanation, kind));
      return null;
    });
  }
}
