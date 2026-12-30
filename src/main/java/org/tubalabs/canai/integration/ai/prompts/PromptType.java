package org.tubalabs.canai.integration.ai.prompts;

import com.fasterxml.jackson.annotation.JsonAlias;
import java.util.Locale;
import org.tubalabs.canai.integration.ai.Harness;
import org.tubalabs.canai.integration.ai.HarnessRequest.Access;
import org.tubalabs.canai.integration.ai.HarnessRequest.Operation;

public enum PromptType {
  TICKET_REWRITE,
  FACT_REWRITE,
  FACT_SPLIT,
  SUMMARY_REWRITE,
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
  @JsonAlias("MICRO_IMPLEMENTATION")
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
  RELEASE_CANDIDATE,

  COMMUNICATION("Communication", "Communication"),
  BLOCKING_QUESTIONS("Communication", "Blocking questions"),
  QUESTION_GUIDANCE("Communication", "Question guidance"),
  LIVE_PROGRESS("Communication", "Live progress", "progress"),
  WHIP("Communication", "Whip reactions"),
  REWRITE_PROGRESS("Communication", "Rewrite progress"),
  LIVE_TICKET_MESSAGE("Communication", "Live ticket messages"),
  REPLY_CORRECTION("Communication", "Reply corrections"),
  ADVICE_GUIDANCE("Communication", "Advice", "advice"),
  COMMON_INSTRUCTIONS("Ticket context", "Common instructions"),
  CATEGORY_RULES("Ticket context", "Category instruction precedence"),
  BOARD_KNOWLEDGE("Knowledge", "Board knowledge"),
  KNOWLEDGE_SUGGESTIONS("Knowledge", "Knowledge suggestions", "implementation-findings"),
  KNOWLEDGE_USAGE("Knowledge", "Knowledge usage"),
  PRODUCT_KNOWLEDGE("Knowledge", "Product knowledge criteria"),
  PRODUCT_EVIDENCE("Knowledge", "Proposal evidence"),
  KNOWLEDGE_REMOVALS("Knowledge", "Knowledge removals"),
  KNOWLEDGE_DISABLED("Knowledge", "Disabled board knowledge"),
  RESOURCE_LEASES("Verification", "Resource leases", "resource-lease"),
  TEST_TIMINGS("Verification", "Optional test timings"),
  AI_TESTS("Verification", "AI tests"),
  AI_REVISION("Verification", "Revise and resend"),
  MERGE_AI_TESTS("Verification", "Merge AI tests"),
  GIT("Delivery", "Git", "testing"),
  PUBLICATION("Delivery", "Publication guidance"),
  MEDIA_CAPTURE("Delivery", "Screenshots and video"),
  IMPLEMENTATION_REPORT("Delivery", "Public development report"),
  SEQUENTIAL_SUBTASKS("Delivery", "Sequential subtask guidance"),
  INVESTIGATION_COMMUNICATION("Investigation", "Investigation communication", "investigation"),
  INVESTIGATION_PROGRESS("Investigation", "Investigation progress"),
  LIVE_DISCUSSION("Investigation", "Live discussion"),
  COMMAND_APPROVALS("Investigation", "One-time shell commands"),
  DOWNLOADS("Investigation", "Download instructions"),
  NO_DOWNLOADS("Investigation", "Downloads unavailable"),
  BOARD_TOOLS("Investigation", "Board tools and proposals"),
  DISCUSSION_SUGGESTIONS("Investigation", "Discussion knowledge suggestions"),
  INVESTIGATION_EXPERTISE("Investigation", "Investigation expertise"),
  INVESTIGATION_LOOKUP("Investigation", "Investigation knowledge lookups"),
  CLEAR_EXPERTISE("Investigation", "Clear earlier expertise"),
  RESUME_DISCUSSION("Investigation", "Resume after an interview"),
  CATEGORY_DISCUSSION("Investigation", "Category discussion"),
  REFERENCE_GUIDANCE("Investigation", "Referenced evidence"),
  SELECTED_INVESTIGATIONS("Investigation", "Selected investigation history"),
  DISCUSSION_LESSONS("Investigation", "Selected Lessons"),
  HISTORY_GUIDANCE("Investigation", "Earlier discussion"),
  TICKET_DRAFTS("Ticket drafting", "Sequential and independent ticket drafts"),
  DRAFT_REPLY("Ticket drafting", "Ticket draft delivery"),
  PROPOSAL_CATEGORIES("Ticket drafting", "Proposal categories"),
  TICKET_TYPES("Ticket drafting", "Choosing ticket types"),
  YOLO_AVAILABLE("Ticket drafting", "Drafting with YOLO available"),
  YOLO_UNAVAILABLE("Ticket drafting", "Drafting without YOLO"),
  TEMPLATE_VALUES("Ticket drafting", "Filling ticket templates"),
  TEMPLATE_GUIDANCE("Ticket drafting", "Following ticket templates"),
  EXISTING_DEPENDENCIES("Ticket drafting", "Existing ticket prerequisites"),
  BACKLOG_PLAN("Ticket drafting", "Planning a batch"),
  BATCH_EXECUTION("Ticket drafting", "Following the approved plan"),
  BATCH_EDITS("Ticket drafting", "Editing tickets in a batch"),
  BATCH_CREATION("Ticket drafting", "Creating tickets in a batch"),
  INTERVIEW_DECISIONS("Ticket drafting", "Interview decisions"),
  SINGLE_DRAFT("Ticket drafting", "Single ticket request"),
  BREAKDOWN_DRAFT("Ticket drafting", "Breakdown request");

  private final String group;
  private final String title;
  private final String resource;

  PromptType() {
    this("Standalone prompts", "", "");
  }

  PromptType(String group, String title) {
    this(group, title, "");
  }

  PromptType(String group, String title, String resource) {
    this.group = group;
    this.title = title;
    this.resource = resource;
  }

  public boolean fragment() {
    return !title.isEmpty();
  }

  public String group() {
    return group;
  }

  public String title() {
    return fragment() ? title : filename();
  }

  String resource() {
    if (!fragment() || this == COMMON_INSTRUCTIONS) {
      return filename();
    }
    return "shared/" + (resource.isEmpty() ? filename() : resource + ".md");
  }

  public String filename() {
    return name().toLowerCase(Locale.ROOT).replace('_', '-') + ".md";
  }

  boolean supportsBlockingQuestions() {
    return switch (this) {
      case DESIGN, YOLO_PLAN, YOLO_EXECUTE, MAINTENANCE_PLAN, MAINTENANCE_EXECUTE, MAINTENANCE_VERIFY,
          TEST_FEATURE, IMPLEMENTATION, IMPLEMENTATION_RESUME,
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

  public boolean supportsSteering() {
    return this == DESIGN || this == TEST_FEATURE || integratesTesting();
  }

  public boolean reportsProgress() {
    return yolo() || maintenance() || this == DESIGN || this == TEST_FEATURE
        || usesResourceLeases();
  }

  public boolean tracksKnowledge() {
    return this == DESIGN || this == TEST_FEATURE || integratesTesting();
  }

  public boolean integratesTesting() {
    return this == IMPLEMENTATION || this == IMPLEMENTATION_RESUME;
  }

  public Access access() {
    return switch (this) {
      case YOLO_EXECUTE -> Access.YOLO;
      case CANCEL -> Access.REPOSITORY_CLEANUP;
      case IMPLEMENTATION, IMPLEMENTATION_RESUME, MERGE, MERGE_RESUME,
          REVERT, REVERT_RESUME -> Access.WORKSPACE_WRITE;
      default -> Access.READ_ONLY;
    };
  }

  public Operation operation() {
    return switch (this) {
      case IMPLEMENTATION, IMPLEMENTATION_RESUME -> Operation.IMPLEMENTATION;
      case TICKET_CLASSIFICATION, CATEGORY_DISCOVERY, INSTRUCTION_DRAFT, SUMMARY_REWRITE ->
          Operation.TEXT_ONLY;
      case DREAMING, DREAM_UPDATE -> Operation.DREAM;
      case YOLO_PLAN -> Operation.YOLO_PLAN;
      default -> Operation.PROMPT;
    };
  }

  public boolean allowsResourceLeases(Access requested) {
    return requested == Access.WORKSPACE_WRITE && usesResourceLeases();
  }

  public boolean connectsBoard(Harness harness, Access requested, Operation operation) {
    return !fragment() && harness.supportsBoardMcp() && !yolo() && operation != Operation.TEXT_ONLY
        && requested != Access.REPOSITORY_CLEANUP;
  }

  public boolean usesResourceLeases() {
    return switch (this) {
      case IMPLEMENTATION, IMPLEMENTATION_RESUME,
          MERGE, MERGE_RESUME,
          REVERT, REVERT_RESUME -> true;
      default -> false;
    };
  }
}
