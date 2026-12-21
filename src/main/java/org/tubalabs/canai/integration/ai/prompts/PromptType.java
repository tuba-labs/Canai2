package org.tubalabs.canai.integration.ai.prompts;

public enum PromptType {
  TICKET_REWRITE,
  FACT_REWRITE,
  DREAMING,
  INVESTIGATION,
  INVESTIGATION_TO_TICKETS,
  DESIGN,
  YOLO_PLAN,
  YOLO_EXECUTE,
  MAINTENANCE_PLAN,
  MAINTENANCE_EXECUTE,
  MAINTENANCE_VERIFY,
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

  boolean supportsBlockingQuestions() {
    return switch (this) {
      case DESIGN, YOLO_PLAN, YOLO_EXECUTE, MAINTENANCE_PLAN, MAINTENANCE_EXECUTE, MAINTENANCE_VERIFY,
          MICRO_IMPLEMENTATION, IMPLEMENTATION, IMPLEMENTATION_RESUME,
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
    return yolo() || maintenance() || this == DESIGN || usesResourceLeases();
  }

  public boolean integratesTesting() {
    return this == IMPLEMENTATION || this == IMPLEMENTATION_RESUME || this == MICRO_IMPLEMENTATION;
  }

  public boolean usesResourceLeases() {
    return switch (this) {
      case MICRO_IMPLEMENTATION, IMPLEMENTATION, IMPLEMENTATION_RESUME,
          MERGE, MERGE_RESUME,
          REVERT, REVERT_RESUME -> true;
      default -> false;
    };
  }
}
