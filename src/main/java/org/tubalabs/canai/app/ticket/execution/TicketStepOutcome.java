package org.tubalabs.canai.app.ticket.execution;

import java.util.Optional;
import org.tubalabs.canai.app.ticket.execution.TicketStepAttempts.Result;
import org.tubalabs.canai.board.ticket.persistence.MergeRework;
import org.tubalabs.canai.board.ticket.persistence.TestingRetries;
import org.tubalabs.canai.board.ticket.prompts.TicketDiagnosticDbo;
import org.tubalabs.canai.board.ticket.prompts.TicketRetryDbo;
import org.tubalabs.canai.board.ticket.prompts.TicketWorkFailureDbo;
import org.tubalabs.canai.board.ticket.prompts.TicketWorkFailureDbo.Kind;
import org.tubalabs.canai.integration.ai.prompts.contract.PromptReply;

final class TicketStepOutcome {
  private TicketStepOutcome() {
  }

  static void park(TicketExecution execution, Result result) {
    switch (result.reply()) {
      case PromptReply.Questions questions -> execution.owned(() -> execution.store().input()
          .requestQuestions(execution.id(), execution.ticket().version(), questions.questions(),
              Optional.of(result.request().id()), result.diagnostics().source(),
              result.diagnostics().target()));
      case PromptReply.Failure failure -> {
        final String explanation = failure.reason()
            + (failure.progress().isBlank() ? "" : "\n\n" + failure.progress());
        final TicketDiagnosticDbo diagnostic = result.diagnostics().agent(failure);
        if (failure.outcome().equals("build_conflict")) {
          new MergeRework(execution.store()).recordConflict(execution.lease(),
              result.request().id(), explanation, Optional.of(diagnostic));
        } else if (result.testingUnavailable()) {
          new TestingRetries(execution.store()).unavailable(execution.lease(), diagnostic,
              explanation);
        } else {
          record(execution, diagnostic, explanation, Kind.AGENT);
        }
      }
      default -> throw new IllegalStateException("Unexpected reply for the ticket work step.");
    }
  }

  static void fail(TicketExecution execution, TicketDiagnosticDbo diagnostic) {
    final String state = diagnostic.resultRevision().isPresent()
        ? diagnostic.completed() + " " : "";
    record(execution, diagnostic, state + diagnostic.observed() + " " + diagnostic.uncertainty(),
        Kind.VERIFICATION);
  }

  static void record(TicketExecution execution, TicketDiagnosticDbo diagnostic, String explanation,
      Kind kind) {
    execution.owned(() -> {
      final Optional<TicketRetryDbo> retry = execution.store().currentRetry(execution.id())
          .filter(item -> item.id().equals(diagnostic.id()));
      if (retry.isPresent()) {
        execution.store().publications().failed(retry.orElseThrow(), diagnostic, kind,
            explanation, Optional.empty());
        return null;
      }
      execution.store().recordWorkFailure(new TicketWorkFailureDbo(execution.id(),
          diagnostic.id(), explanation, kind), Optional.of(diagnostic));
      return null;
    });
  }
}
