package org.tubalabs.canai.app.ticket.execution;

import java.util.regex.Pattern;
import org.tubalabs.canai.app.board.data.BoardReadiness.Source;
import org.tubalabs.canai.board.ticket.TicketBranchName;
import org.tubalabs.canai.board.ticket.TicketDbo;
import org.tubalabs.canai.board.ticket.TicketId;
import org.tubalabs.canai.board.ticket.evidence.EvidenceText;
import org.tubalabs.canai.board.ticket.persistence.TicketGitRepoStorage;
import org.tubalabs.canai.board.ticket.prompts.TicketDiagnosticDbo;
import org.tubalabs.canai.board.ticket.prompts.TicketPromptExchange.Response;
import org.tubalabs.canai.board.ticket.work.TicketRepairDbo;
import org.tubalabs.canai.integration.ai.prompts.PromptInput;

/** Supply scoped evidence, never raw previous prompts, provider replies or process output. */
record RepairEvidence(TicketGitRepoStorage store, TicketRepairDbo attempt) {
  private static final Pattern ENVIRONMENT = Pattern.compile(
      "(?m)\\b[A-Z_][A-Z0-9_]+[\"']?\\h*[:=][^\\r\\n]*");

  static String safe(String text) {
    return ENVIRONMENT.matcher(EvidenceText.safe(text)).replaceAll("[redacted]");
  }

  PromptInput.Repair input(TicketDbo ticket, Source source, boolean workspace) {
    final TicketId id = ticket.id();
    final TicketDiagnosticDbo failure = store.prompts().diagnostic(id, attempt.blocker())
        .orElseThrow();
    final StringBuilder text = new StringBuilder("Offered operation ").append(attempt.operation())
        .append("\nTicket ").append(id).append(" / ").append(failure.stage().name())
        .append("\nFailed exchange ").append(attempt.blocker()).append(" / ").append(failure.code())
        .append("\nOperation ").append(failure.operation())
        .append("\nExpected ").append(failure.expected()).append("\nObserved ")
        .append(failure.observed()).append("\nCompleted ").append(failure.completed())
        .append("\nUncertainty ").append(failure.uncertainty())
        .append("\nSource ").append(failure.sourceRevision().orElse("unknown"))
        .append("\nTarget ").append(failure.targetRevision().orElse("unknown"))
        .append("\nTicket branch ").append(TicketBranchName.forTicket(ticket.metadata()))
        .append("\nTesting ").append(source.branches().testingBranch().orElseThrow())
        .append(" at ").append(source.commit())
        .append("\nDeployment ").append(source.branches().deploymentBranch().orElseThrow())
        .append(workspace ? "\nInspecting ticket workspace." : "\nInspecting source checkout.");
    store.prompts().workFailure(id, attempt.blocker()).ifPresent(item ->
        text.append("\nReported failure ").append(item.explanation()));
    text.append("\nRequirements ").append(ticket.title()).append("\n").append(ticket.text());
    store.goals().list(id, false).forEach(goal -> text.append("\nGoal ").append(goal.text()));
    store.design().getDesignDocument(id).ifPresent(design -> text.append("\nDesign ").append(design));
    store.prompts().history(id).reversed().stream().limit(10).forEach(exchange -> {
      text.append("\nExchange ").append(exchange.request().id()).append(" ")
          .append(exchange.request().type()).append(" ")
          .append(exchange.response().map(Response::successfullyCalled)
              .map(ok -> ok ? "returned" : "failed").orElse("interrupted"));
      store.prompts().diagnostic(id, exchange.request().id())
          .ifPresent(data -> text.append(" ").append(data.code()));
    });
    store.repairs().history(id).stream().filter(item -> !item.pending()).forEach(item ->
        text.append("\nPrior repair ").append(item.id()).append(" ").append(item.operation())
            .append(" ").append(item.state()).append(" ").append(item.result()));
    return new PromptInput.Repair(safe(text.toString()));
  }
}
