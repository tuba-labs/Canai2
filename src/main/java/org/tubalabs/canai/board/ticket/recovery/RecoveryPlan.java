package org.tubalabs.canai.board.ticket.recovery;

import java.util.List;
import java.util.regex.Pattern;
import org.tubalabs.canai.board.ticket.TicketMetadata;
import org.tubalabs.canai.board.ticket.TicketType;
import org.tubalabs.canai.board.ticket.diagnostic.TicketDiagnostics;
import org.tubalabs.canai.board.ticket.persistence.TicketGitRepoStorage;
import org.tubalabs.canai.board.ticket.prompts.TicketWorkFailureDbo;
import org.tubalabs.canai.board.ticket.prompts.TicketWorkFailureDbo.Kind;
import org.tubalabs.canai.board.ticket.work.TicketMergeDbo;

record RecoveryPlan(TicketType type, String subject, String recommendation, String uncertainty,
                    String steps, String risk, String goal) {
  private static final Pattern DEFECT = Pattern.compile(
      "\\b((canai|code|source|software) (bug|defect)|(bug|defect) in canai"
          + "|compilation (error|failed)"
          + "|requires? (a )?(source( code)?|code) changes?|regression in)\\b",
      Pattern.CASE_INSENSITIVE);

  static RecoveryPlan select(TicketGitRepoStorage store, TicketMetadata ticket,
      RecoveryFailure failure) {
    final String code = new TicketDiagnostics(store).read(ticket.id(), failure.attempt(),
        ticket.ticketSubState().orElseThrow()).map(data -> data.code()).orElse("");
    if (ticket.releaseCandidate().isPresent()
        || store.merges().find(ticket.id(), TicketMergeDbo.key(ticket.id()))
            .filter(merge -> merge.verified().isPresent()
            && merge.publicationIteration().filter(iteration ->
                iteration == ticket.responseVersion() + 1).isPresent()).isPresent()
        || List.of("PUSH_FAILED", "PUBLICATION_FAILED",
        "PUBLICATION_UNCONFIRMED", "TARGET_CHANGED_DURING_PUSH", "TRACKING_UPDATE_FAILED",
        "TICKET_PUBLICATION_FAILED", "TICKET_PUBLICATION_UNCONFIRMED").contains(code)) {
      return inspection("publication", "Access restrictions, workflow permissions or concurrent"
              + " updates are possibilities. The cause is unconfirmed.",
          "Compare the verified result, target history and local tracking state. Check access"
              + " and applicable workflow permissions without changing them. Escalate any"
              + " required permission change to the operator.",
          "Another push could duplicate publication or overwrite shared work.",
          "Record whether the result reached its destination and which access checks passed.");
    }
    if (failure.kind() == RecoveryFailure.Kind.CLEANUP) {
      return inspection("cancellation cleanup", "Some files or branches may already be gone.",
          "Inventory unpublished work and identify the exact cleanup scope before any deletion.",
          "Removing a branch or worktree could permanently lose changes.",
          "Identify remaining work and verify testing and candidate branches are protected.");
    }
    if (failure.kind() == RecoveryFailure.Kind.EXECUTION && store.prompts()
        .workFailure(ticket.id(), failure.attempt()).filter(RecoveryPlan::suggestsDefect)
        .isPresent()) {
      return new RecoveryPlan(TicketType.IMPLEMENTATION, "source defect",
          "Implementation recommended. A possible code defect needs a version-controlled fix"
              + " and regression tests. Use Maintenance for inspection only.",
          "The reported defect needs independent reproduction.",
          "Reproduce on the affected revision. If confirmed, fix the cause in the appropriate"
              + " repository and add a regression test. Identify any required deployment.",
          "Shared code changes can affect other tickets. A Canai fix may require a restart.",
          "A regression test fails before the fix and passes on the corrected revision.");
    }
    if (failure.kind() == RecoveryFailure.Kind.INVALID_REPLY) {
      return inspection("invalid reply", "The cause of the invalid reply is unconfirmed.",
          "Compare the expected response format with the validation finding. Check for partial"
              + " workspace changes. Isolate any Canai defect for an Implementation ticket.",
          "Repeating the step may overwrite partial work or leave a merge unfinished.",
          "A sanitized fixture demonstrates the required response format and validation result.");
    }
    return inspection("failed operation", "Root cause and partial effects need confirmation.",
        "Check the failed step's prerequisites, recorded revisions and current state. Isolate"
            + " the cause and propose the smallest authorized correction.",
        "Repeated work may change local files or shared resources and disrupt other tickets.",
        "Document the failing condition, a reproducible check and its result after investigation.");
  }

  private static boolean suggestsDefect(TicketWorkFailureDbo failure) {
    return failure.kind() == Kind.BUILD_CONFLICT || failure.kind() == Kind.AGENT
        && DEFECT.matcher(failure.explanation().split("\\R", 2)[0]).find();
  }

  private static RecoveryPlan inspection(String subject, String uncertainty, String steps,
      String risk, String goal) {
    return new RecoveryPlan(TicketType.MAINTENANCE, subject,
        "Maintenance recommended. Start with read-only inspection to establish the cause."
            + " Any fix it identifies needs separate authorization."
            + " Choose Implementation for version-controlled changes, including Canai fixes.",
        uncertainty, steps, risk, goal);
  }
}
