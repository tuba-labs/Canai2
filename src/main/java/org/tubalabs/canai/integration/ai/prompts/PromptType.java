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
  CATEGORY_CHECK,
  IMPLEMENTATION_RESUME,
  MERGE,
  MERGE_RESUME,
  REVERT,
  REVERT_RESUME,
  CANCEL,
  RELEASE_CANDIDATE;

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
