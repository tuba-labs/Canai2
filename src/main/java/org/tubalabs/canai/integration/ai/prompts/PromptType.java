package org.tubalabs.canai.integration.ai.prompts;

import java.util.Locale;
import org.tubalabs.canai.integration.ai.Harness;
import org.tubalabs.canai.integration.ai.HarnessRequest.Access;
import org.tubalabs.canai.integration.ai.HarnessRequest.Operation;

public enum PromptType {
  TICKET_REWRITE,
  FACT_REWRITE,
  KNOWLEDGE_AUDIT,
  PRODUCT_DISCOVERY,
  INSTRUCTION_DRAFT,
  DREAMING,
  CODE_HEALTH,
  DREAM_UPDATE,
  INVESTIGATION,
  INVESTIGATION_INTERVIEW,
  INVESTIGATION_TO_TICKETS,
  DESIGN,
  YOLO_PLAN,
  YOLO_EXECUTE,
  MAINTENANCE_PLAN,
  MAINTENANCE_EXECUTE,
  MAINTENANCE_VERIFY,
  TEST_FEATURE,
  COMMON_INSTRUCTIONS,
  MICRO_IMPLEMENTATION,
  IMPLEMENTATION,
  MEMORY_CHOICE,
  ADVICE,
  REPAIR,
  CATEGORY_CHECK,
  CATEGORY_DISCOVERY,
  TICKET_CLASSIFICATION,
  IMPLEMENTATION_RESUME,
  MERGE,
  MERGE_RESUME,
  REVERT,
  REVERT_RESUME,
  CANCEL,
  RELEASE_CANDIDATE;

  public String filename() {
    return name().toLowerCase(Locale.ROOT).replace('_', '-') + ".md";
  }

  boolean supportsBlockingQuestions() {
    return switch (this) {
      case DESIGN, YOLO_PLAN, YOLO_EXECUTE, MAINTENANCE_PLAN, MAINTENANCE_EXECUTE, MAINTENANCE_VERIFY,
          TEST_FEATURE, MICRO_IMPLEMENTATION, IMPLEMENTATION, IMPLEMENTATION_RESUME,
          MERGE, MERGE_RESUME,
          REVERT, REVERT_RESUME, RELEASE_CANDIDATE -> true;
      default -> false;
    };
  }

  public boolean yolo() {
    return this == YOLO_PLAN || this == YOLO_EXECUTE;
  }

  public boolean maintenance() {
    return this == MAINTENANCE_PLAN || this == MAINTENANCE_EXECUTE || this == MAINTENANCE_VERIFY;
  }

  public boolean reportsProgress() {
    return yolo() || maintenance() || this == DESIGN || this == TEST_FEATURE
        || usesResourceLeases();
  }

  public boolean tracksKnowledge() {
    return this == DESIGN || this == TEST_FEATURE || integratesTesting();
  }

  public boolean integratesTesting() {
    return this == IMPLEMENTATION || this == IMPLEMENTATION_RESUME || this == MICRO_IMPLEMENTATION;
  }

  public Access access() {
    return switch (this) {
      case YOLO_EXECUTE -> Access.YOLO;
      case CANCEL -> Access.REPOSITORY_CLEANUP;
      case MICRO_IMPLEMENTATION, IMPLEMENTATION, IMPLEMENTATION_RESUME, MERGE, MERGE_RESUME,
          REVERT, REVERT_RESUME -> Access.WORKSPACE_WRITE;
      default -> Access.READ_ONLY;
    };
  }

  public Operation operation() {
    return switch (this) {
      case MICRO_IMPLEMENTATION, IMPLEMENTATION, IMPLEMENTATION_RESUME -> Operation.IMPLEMENTATION;
      case TICKET_CLASSIFICATION, CATEGORY_DISCOVERY, INSTRUCTION_DRAFT -> Operation.TEXT_ONLY;
      case DREAMING, DREAM_UPDATE -> Operation.DREAM;
      case YOLO_PLAN -> Operation.YOLO_PLAN;
      default -> Operation.PROMPT;
    };
  }

  public boolean allowsResourceLeases(Access requested) {
    return requested == Access.WORKSPACE_WRITE && usesResourceLeases();
  }

  public boolean connectsBoard(Harness harness, Access requested, Operation operation) {
    return harness.supportsBoardMcp() && !yolo() && operation != Operation.TEXT_ONLY
        && requested != Access.REPOSITORY_CLEANUP;
  }

  public boolean usesResourceLeases() {
    return switch (this) {
      case MICRO_IMPLEMENTATION, IMPLEMENTATION, IMPLEMENTATION_RESUME,
          MERGE, MERGE_RESUME,
          REVERT, REVERT_RESUME -> true;
      default -> false;
    };
  }

  public boolean reportsTestTimings() {
    return usesResourceLeases() && this != MICRO_IMPLEMENTATION;
  }
}
