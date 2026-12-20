package org.tubalabs.canai.integration.ai.prompts;

public enum PromptType {
  TICKET_REWRITE,
  FACT_REWRITE,
  INVESTIGATION,
  INVESTIGATION_TO_TICKETS,
  DESIGN,
  IMPLEMENTATION,
  MEMORY_CHOICE,
  ADVICE,
  REPAIR,
  CATEGORY_CHECK,
  IMPLEMENTATION_RESUME,
  MERGE,
  MERGE_RESUME,
  REVERT,
  REVERT_RESUME,
  CANCEL,
  RELEASE_CANDIDATE;

  boolean supportsBlockingQuestions() {
    return switch (this) {
      case DESIGN, IMPLEMENTATION, IMPLEMENTATION_RESUME, MERGE, MERGE_RESUME,
          REVERT, REVERT_RESUME, RELEASE_CANDIDATE -> true;
      default -> false;
    };
  }

  public boolean reportsProgress() {
    return this == DESIGN || usesResourceLeases();
  }

  public boolean usesResourceLeases() {
    return switch (this) {
      case IMPLEMENTATION, IMPLEMENTATION_RESUME, MERGE, MERGE_RESUME,
          REVERT, REVERT_RESUME -> true;
      default -> false;
    };
  }
}
