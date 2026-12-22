package org.tubalabs.canai.board.ticket.diagnostic;

import lombok.Getter;
import lombok.RequiredArgsConstructor;
import lombok.experimental.Accessors;
import org.tubalabs.canai.board.ticket.TicketMetadata;

@Getter
@Accessors(fluent = true)
@RequiredArgsConstructor
enum DiagnosticStep {
  CODE_HEALTH("Code health checks the pinned testing revision read-only.",
      "retry the outstanding batch within the investigation budget.",
      "Completed batches remain on this ticket."),
  DREAMING("The investigation engine reviews pinned evidence read-only.",
      "repeat the review with the same evidence.",
      "The review did not finish. Check Dreaming history for earlier findings."),
  YOLO("YOLO planning is read-only. Execution has unrestricted account access.",
      "return to local authorization before further execution.",
      "Partial effects are possible. Inspect the computer and history before retrying."),
  MAINTENANCE("Canai inspects and verifies maintenance with read-only agents.",
      "retry the read-only step. A consumed approval requires a new plan.",
      "Review the recorded operations before approving any further changes."),
  DESIGN("Canai asks the AI for a design before implementation.",
      "request a new design reply.",
      "The ticket is saved. Canai has not accepted a design from this attempt."),
  IMPLEMENTATION("Implementation integrates and publishes verified changes to testing.",
      "resume the ticket checkout and check for prior publication.",
      "The ticket is saved. Any work in the checkout still needs verification."),
  MERGE("Canai verifies the merge of the ticket branch into testing before publishing it"
      + " for manual testing. A push must leave newer testing changes intact.",
      "check testing. Canai can publish a valid saved merge without another AI call "
          + "or prepare another merge against the latest testing branch.",
      "The implementation is preserved on the ticket branch. The merge is unverified."),
  REVERT("Canai verifies a change that undoes the ticket's tested commits on the testing branch.",
      "prepare the revert again against the latest testing branch.",
      "The test history is saved. The revert is unverified."),
  RELEASE("Canai uses the approved release commits and candidate branch.",
      "repeat the release step with the approved inputs.",
      "The release inputs are saved. Publication is unconfirmed."),
  CLEANUP("Canai moves a canceled ticket to history only after the AI confirms cleanup.",
      "queue another attempt to remove unpublished ticket work.",
      "The cancellation request is saved. Cleanup may be incomplete.");

  private final String workflow;
  private final String retryEffect;
  private final String unverified;

  static DiagnosticStep from(TicketMetadata ticket) {
    if (ticket.releaseCandidate().isPresent()) {
      return RELEASE;
    }
    return switch (ticket.ticketSubState().orElseThrow().name()) {
      case "CODE_HEALTH" -> CODE_HEALTH;
      case "DREAMING" -> DREAMING;
      case "YOLO_PLAN", "YOLO_EXECUTE" -> YOLO;
      case "MAINTENANCE_PLAN", "MAINTENANCE_EXECUTE", "MAINTENANCE_VERIFY" -> MAINTENANCE;
      case "DESIGNING" -> DESIGN;
      case "MICRO_IMPLEMENTATION", "IMPLEMENTING" -> IMPLEMENTATION;
      case "MERGING" -> MERGE;
      case "REVERTING" -> REVERT;
      case "CANCELING" -> CLEANUP;
      case "RELEASING" -> RELEASE;
      default -> throw new IllegalArgumentException("No workflow exchange for this step.");
    };
  }
}
