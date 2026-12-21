package org.tubalabs.canai.app.ticket.execution;

import java.util.Optional;
import java.util.UUID;
import org.tubalabs.canai.board.ticket.TicketId;
import org.tubalabs.canai.board.ticket.boardstate.TicketStatus;
import org.tubalabs.canai.board.ticket.boardstate.TicketSubState;
import org.tubalabs.canai.board.ticket.prompts.TicketDiagnosticDbo;
import org.tubalabs.canai.board.ticket.prompts.TicketDiagnosticDbo.Origin;
import org.tubalabs.canai.board.ticket.prompts.TicketDiagnosticDbo.TicketDiagnosticDboBuilder;
import org.tubalabs.canai.board.ticket.prompts.TicketPromptRequestDbo;
import org.tubalabs.canai.integration.ai.prompts.PromptWork;
import org.tubalabs.canai.integration.ai.prompts.contract.PromptReply;
import org.tubalabs.canai.integration.ai.prompts.contract.ReplyViolation;

/** Only carry revision fields from the prompt. Reasons, progress and paths are untrusted. */
record AttemptDiagnostics(TicketId ticket, UUID exchange, TicketSubState stage,
                          Optional<String> source, Optional<String> target) {
  static AttemptDiagnostics forRequest(TicketPromptRequestDbo request, TicketSubState stage,
      PromptWork work) {
    return new AttemptDiagnostics(request.ticketId(), request.id(), stage, work.sourceRef(),
        work.targetRef());
  }

  static AttemptDiagnostics cleanup(TicketPromptRequestDbo request) {
    return forRequest(request, TicketStatus.RUNNING.substate().CANCELING, PromptWork.empty());
  }

  TicketDiagnosticDboBuilder failure(Origin origin, String code, String operation) {
    return TicketDiagnosticDbo.builder().ticketId(ticket).id(exchange).stage(stage)
        .sourceRevision(source).targetRevision(target).code(code).origin(origin)
        .operation(operation).completed("Harness returned a reply.")
        .uncertainty(stage == TicketStatus.RUNNING.substate().CANCELING
            ? "Cleanup and branch state are unconfirmed."
            : "Changes have not been verified by Canai.");
  }

  TicketDiagnosticDbo invalid(ReplyViolation violation) {
    return failure(Origin.VALIDATION, violation.code(), "Validate reply")
        .contract(Optional.of(violation.contract())).expected(violation.expected())
        .observed(violation.observed()).build();
  }

  TicketDiagnosticDbo knowledge() {
    return failure(Origin.VALIDATION, "KNOWLEDGE_CONFLICT", "Validate knowledge changes")
        .expected("Eligible proposals and current knowledge revisions.")
        .observed("Knowledge changes conflict with the board catalog or review history.")
        .build();
  }

  TicketDiagnosticDbo reportImage() {
    return failure(Origin.VALIDATION, "REPORT_IMAGE_INVALID", "Validate report images")
        .expected("A readable PNG or JPEG in this implementation's report directory.")
        .observed("A referenced screenshot is missing, unsafe or invalid.").build();
  }

  TicketDiagnosticDbo agent(PromptReply.Failure failure) {
    final boolean conflict = failure.outcome().equals("build_conflict");
    final boolean cleanup = stage == TicketStatus.RUNNING.substate().CANCELING;
    final String code = conflict ? "BUILD_CONFLICT" : cleanup ? "CLEANUP_FAILED" : "AGENT_FAILED";
    final String completed = failure.progress().isBlank()
        ? "Failure reply validated. No progress reported."
        : "Failure reply validated. Progress reported in the exchange.";
    return failure(Origin.AGENT, code, cleanup ? "Clean up ticket" : "Perform " + stage.name())
        .expected(conflict ? "Build succeeds within the merge conflict scope."
            : "Agent completes the requested step.")
        .observed(conflict ? "Agent reported a build conflict outside the Git conflict set."
            : "Agent returned the failed outcome with a reason.")
        .completed(completed).build();
  }
}
