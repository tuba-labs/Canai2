package org.tubalabs.canai.http.permissions;

import java.util.Optional;
import org.tubalabs.canai.board.BoardSettingsDbo;
import org.tubalabs.canai.integration.ai.EngineChoice;
import org.tubalabs.canai.integration.ai.Harness;
import org.tubalabs.canai.integration.ai.HarnessRequest.Access;
import org.tubalabs.canai.integration.ai.HarnessRequest.Operation;
import org.tubalabs.canai.integration.ai.prompts.PromptType;

/** Preview the suggested engine. A ticket or an existing conversation can pin a different one. */
record ActivityHarness(PromptType type, BoardSettingsDbo settings) {
  Optional<EngineChoice> suggested() {
    return switch (type) {
      case TICKET_CLASSIFICATION -> settings.suggestedClassificationEngine();
      case TICKET_REWRITE, FACT_REWRITE, CATEGORY_DISCOVERY, DESIGN, YOLO_PLAN, MAINTENANCE_PLAN,
          ADVICE, INSTRUCTION_DRAFT -> settings.suggestedDesignEngine();
      case INVESTIGATION_INTERVIEW -> settings.suggestedInvestigationInterviewEngine()
          .or(settings::suggestedInvestigationEngine);
      case CODE_HEALTH, DREAMING, DREAM_UPDATE, KNOWLEDGE_AUDIT, PRODUCT_DISCOVERY, INVESTIGATION,
          INVESTIGATION_TO_TICKETS ->
          settings.suggestedInvestigationEngine();
      case MERGE, MERGE_RESUME, REVERT, REVERT_RESUME -> settings.suggestedMergeEngine()
          .or(settings::suggestedImplementationEngine);
      case REPAIR, YOLO_EXECUTE, MAINTENANCE_EXECUTE, MAINTENANCE_VERIFY, MICRO_IMPLEMENTATION,
          TEST_FEATURE, IMPLEMENTATION, IMPLEMENTATION_RESUME ->
          settings.suggestedImplementationEngine();
      case CANCEL -> settings.suggestedWithdrawTicketEngine();
      case CATEGORY_CHECK, RELEASE_CANDIDATE, MEMORY_CHOICE, COMMON_INSTRUCTIONS ->
          Optional.empty();
    };
  }

  Optional<String> unavailable(Harness harness) {
    if (type.operation() == Operation.TEXT_ONLY && !harness.supportsTextOnly()) {
      return Optional.of("This harness cannot isolate a text-only turn.");
    }
    if (type.access() == Access.REPOSITORY_CLEANUP && !harness.supportsRepositoryCleanup()) {
      return Optional.of("This harness cannot clean up ticket branches.");
    }
    if (type.access() == Access.YOLO && !"codex".equals(harness.id())) {
      return Optional.of("YOLO execution requires Codex.");
    }
    if ((type == PromptType.DREAMING || type == PromptType.CODE_HEALTH)
        && !harness.supportsBoardMcp()) {
      return Optional.of("Dreaming requires board tools.");
    }
    return Optional.empty();
  }
}
