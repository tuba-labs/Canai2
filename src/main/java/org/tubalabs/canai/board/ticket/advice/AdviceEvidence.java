package org.tubalabs.canai.board.ticket.advice;

import java.util.Optional;
import java.util.UUID;
import org.tubalabs.canai.board.BoardBranches;
import org.tubalabs.canai.board.ticket.TicketMetadata;
import org.tubalabs.canai.board.ticket.TicketType;
import org.tubalabs.canai.board.ticket.diagnostic.TicketDiagnostics;
import org.tubalabs.canai.board.ticket.diagnostic.TicketExplanation;
import org.tubalabs.canai.board.ticket.evidence.EvidenceText;
import org.tubalabs.canai.board.ticket.input.TicketInputDbo;
import org.tubalabs.canai.board.ticket.input.TicketInputQuestionDbo;
import org.tubalabs.canai.board.ticket.persistence.TicketGitRepoStorage;
import org.tubalabs.canai.board.ticket.prompts.TicketDiagnosticDbo;
import org.tubalabs.canai.board.ticket.prompts.TicketPromptExchange;
import org.tubalabs.canai.board.ticket.subtask.SubtaskProgressDbo;
import org.tubalabs.canai.integration.git.MergeRefs;

/** Project only the selected issue. Exclude workflow prompts, logs and raw replies. */
record AdviceEvidence(TicketGitRepoStorage store, TicketMetadata ticket, BoardBranches branches) {
  String question(TicketInputDbo round, TicketInputQuestionDbo item) {
    final StringBuilder text = facts();
    text.append(TicketDiagnostics.workflow(ticket)).append("\n");
    if (round.maintenanceReview() || round.yoloReview()) {
      return text.append("Review the proposed plan. Only the human may approve, request changes")
          .append(" or reject the plan. Explain the effects and limitations of approval.\n")
          .append(EvidenceText.safe(item.question())).toString();
    }
    if (item.answer().isPresent()) {
      text.append("Update answer replaces the saved answer until the step resumes.");
    } else {
      text.append("Save answer supplies your decision. Skip question asks the worker to use")
          .append(" its best judgement.");
    }
    text.append(round.readyToResume() ? " This step is queued to resume."
        : " The last response queues this step automatically.")
        .append(" Answers remain editable until it resumes.");
    if (ticket.responseVersion() == 0 && ticket.releaseCandidate().isEmpty()) {
      text.append(" Cancel ticket requests cleanup of unpublished work.");
    }
    round.sourceRevision().filter(MergeRefs::validCommit)
        .ifPresent(value -> text.append("\nSource commit ").append(value));
    round.targetRevision().filter(MergeRefs::validCommit)
        .ifPresent(value -> text.append("\nTarget commit ").append(value));
    text.append("\nInterview question ").append(item.position()).append(" of ")
        .append(round.questionCount()).append("\n").append(EvidenceText.safe(item.question()));
    text.append("\nAnswer type ").append(item.type());
    item.optionText().ifPresent(options -> text.append("\nOptions\n")
        .append(EvidenceText.safe(options)));
    return text.toString();
  }

  String aiTests() {
    final StringBuilder text = facts().append("AI tests failed before merge. ")
        .append("Revise and resend needs changed requirements or new implementation guidance. ")
        .append("It preserves work and rechecks all goals. Merge despite failures requires ")
        .append("confirmation for this revision and keeps normal merge checks. ")
        .append("Human release approval remains mandatory.");
    if (ticket.responseVersion() == 0) {
      text.append(" Cancel ticket requests cleanup and archival of unpublished work.");
    }
    store.aiTests().current(ticket).forEach(item -> text.append("\n")
        .append(item.implementation().source()).append(" ").append(item.verdict().label())
        .append("\n").append(compact(item.testedGoalText())).append("\n")
        .append(EvidenceText.safe(item.comment())));
    return text.toString();
  }

  AdviceContext failure(UUID exchange, TicketExplanation explanation, Optional<String> reason,
      boolean later, Optional<TicketPromptExchange> exchangeRecord) {
    final Optional<TicketPromptExchange> origin = exchangeRecord.filter(item -> item.response()
        .filter(TicketPromptExchange.Response::successfullyCalled).isPresent());
    final Optional<TicketDiagnosticDbo> diagnostic = new TicketDiagnostics(store)
        .read(ticket.id(), exchange, ticket.ticketSubState().orElseThrow());
    final StringBuilder text = facts().append("Failed exchange ").append(exchange);
    if (ticket.type() == TicketType.SEQUENTIAL) {
      final SubtaskProgressDbo state = store.subtasks().progress(ticket.id());
      if (state.failure().filter(exchange::equals).isPresent()) {
        text.append("\n").append(compact(state.label()))
            .append("\nRetry once, Skip subtask, Skip all failing subtasks after N retries ")
            .append("per item, Cancel all, or Stop here and merge after verification.");
        store.subtasks().history(ticket.id(), state.item()).forEach(attempt ->
            text.append("\n").append(compact(attempt.evidence())));
        return new AdviceContext(text.toString(), origin);
      }
    }
    if (later || origin.isPresent() && diagnostic.filter(data ->
        data.origin() == TicketDiagnosticDbo.Origin.GIT).isPresent()) {
      text.append("\nCanai evidence recorded after the agent returned its reply");
    }
    text.append("\n").append(explanation.shareText());
    diagnostic.ifPresent(data -> text.append("\nOperation: ").append(compact(data.operation()))
        .append("\nExpected: ").append(compact(data.expected()))
        .append("\nObserved: ").append(compact(data.observed()))
        .append("\nCompleted: ").append(compact(data.completed()))
        .append("\nUncertainty: ").append(compact(data.uncertainty())));
    reason.ifPresent(value -> text.append("\nReported detail: ").append(compact(value)));
    return new AdviceContext(text.toString(), origin);
  }

  private StringBuilder facts() {
    final StringBuilder text = new StringBuilder("Canai Needs input for ").append(ticket.id())
        .append(" / ").append(ticket.ticketSubState().orElseThrow().name())
        .append("\nTicket: ").append(compact(ticket.title()))
        .append("\nDescription: ").append(compact(store.description(ticket.id())))
        .append("\nTicket branch: ").append(ticket.branchName())
        .append("\nTesting branch: ").append(branches.testingBranch().orElse("unset"));
    ticket.releaseCandidate().ifPresent(release ->
        text.append("\nRelease commit: ").append(release.commitId()));
    return text.append("\n");
  }

  private static String compact(String value) {
    final String safe = EvidenceText.safe(value);
    return safe.codePointCount(0, safe.length()) > 2000
        ? safe.substring(0, safe.offsetByCodePoints(0, 2000)) + " [truncated]" : safe;
  }
}
