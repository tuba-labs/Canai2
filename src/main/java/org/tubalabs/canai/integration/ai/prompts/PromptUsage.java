package org.tubalabs.canai.integration.ai.prompts;

import java.util.LinkedHashMap;
import java.util.Map;
import org.tubalabs.canai.integration.ai.prompts.template.PromptVariables;

/** Potential consumers, including variants chosen only when the request is made. */
public final class PromptUsage {
  private PromptUsage() {
  }

  public static boolean requiresLocalEdit(PromptType type) {
    return type.yolo() || parts(PromptType.YOLO_EXECUTE).containsKey(type)
        || parts(PromptType.YOLO_PLAN).containsKey(type);
  }

  public static Map<PromptType, String> parts(PromptType type) {
    final Map<PromptType, String> uses = new LinkedHashMap<>();
    for (final PromptType part : PromptPrefix.parts(type, true, false)) {
      final String condition = switch (part) {
        case WHIP -> "When whip reactions are enabled";
        case GIT, PUBLICATION, IMPLEMENTATION_REPORT -> "Except during sequential items";
        case KNOWLEDGE_USAGE -> type.integratesTesting() ? "Except during sequential items" : "";
        case INVESTIGATION_COMMUNICATION -> type == PromptType.INVESTIGATION
            ? "At the start of a conversation" : "";
        default -> "";
      };
      uses.put(part, condition);
    }
    if (type.integratesTesting()) {
      uses.put(PromptType.SEQUENTIAL_SUBTASKS, "During sequential items only");
      uses.put(PromptType.AI_TESTS, "With AI tests, except during sequential items");
      uses.put(PromptType.AI_REVISION, "When revising an AI test result");
    }
    if (type == PromptType.MERGE || type == PromptType.MERGE_RESUME) {
      uses.put(PromptType.MERGE_AI_TESTS, "With AI test results to review");
    }
    if (type.tracksKnowledge()) {
      uses.put(PromptType.COMMON_INSTRUCTIONS, "At ${commonInstructions}");
      uses.put(PromptType.BOARD_KNOWLEDGE, "In Common instructions when knowledge is enabled");
      uses.put(PromptType.LIVE_TICKET_MESSAGE, "When the user sends live feedback");
      if (type.integratesTesting()) {
        final String condition = "With Common instructions and knowledge, except sequential items";
        uses.put(PromptType.KNOWLEDGE_SUGGESTIONS, condition);
        proposals(uses, condition);
      }
    }
    if (PromptVariables.forType(type).contains("ticket")) {
      uses.put(PromptType.KNOWLEDGE_DISABLED, "When knowledge is disabled");
      uses.put(PromptType.CATEGORY_RULES, "With selected category instructions");
    }
    switch (type) {
      case DESIGN, TEST_FEATURE, IMPLEMENTATION, IMPLEMENTATION_RESUME, MERGE, MERGE_RESUME,
          REVERT, REVERT_RESUME, DREAMING ->
          uses.put(PromptType.REPLY_CORRECTION, "When correcting an invalid reply");
      case KNOWLEDGE_AUDIT -> uses.put(PromptType.PRODUCT_KNOWLEDGE, "");
      case INVESTIGATION, INVESTIGATION_INTERVIEW, INVESTIGATION_TO_TICKETS ->
          investigation(type, uses);
      default -> { }
    }
    if (type == PromptType.PRODUCT_DISCOVERY || type == PromptType.DREAMING) {
      final String condition = type == PromptType.DREAMING ? "During regular review only" : "";
      uses.put(PromptType.PRODUCT_KNOWLEDGE, condition);
      uses.put(PromptType.PRODUCT_EVIDENCE, condition);
    }
    return uses;
  }

  private static void proposals(Map<PromptType, String> uses, String condition) {
    uses.put(PromptType.PRODUCT_KNOWLEDGE, condition);
    uses.put(PromptType.PRODUCT_EVIDENCE, condition);
    uses.put(PromptType.KNOWLEDGE_REMOVALS, condition);
  }

  private static void investigation(PromptType type, Map<PromptType, String> uses) {
    uses.put(PromptType.KNOWLEDGE_DISABLED, "When knowledge is disabled");
    uses.put(PromptType.HISTORY_GUIDANCE, "With earlier discussion");
    uses.put(PromptType.REFERENCE_GUIDANCE, "With referenced evidence");
    if (type != PromptType.INVESTIGATION_TO_TICKETS) {
      uses.put(PromptType.SELECTED_INVESTIGATIONS, "With selected investigation history");
      uses.put(PromptType.DISCUSSION_LESSONS, "With selected knowledge");
      uses.put(PromptType.INVESTIGATION_EXPERTISE, "With selected expertise");
      uses.put(PromptType.INVESTIGATION_LOOKUP, "With knowledge and board tools");
      uses.put(PromptType.CATEGORY_RULES, "With selected category instructions");
      uses.put(PromptType.CLEAR_EXPERTISE, "After removing expertise");
    }
    if (type == PromptType.INVESTIGATION) {
      uses.put(PromptType.LIVE_DISCUSSION, "During live discussion");
      uses.put(PromptType.COMMAND_APPROVALS, "In ordinary investigation chat");
      uses.put(PromptType.RESUME_DISCUSSION, "After an interview");
      uses.put(PromptType.DOWNLOADS, "When downloads are available");
      uses.put(PromptType.NO_DOWNLOADS, "Without downloads");
      uses.put(PromptType.BOARD_TOOLS, "With board tools");
      uses.put(PromptType.TICKET_DRAFTS, "With board tools");
      uses.put(PromptType.CATEGORY_DISCUSSION, "When discussing a category");
      final String condition = "With knowledge and board tools";
      uses.put(PromptType.DISCUSSION_SUGGESTIONS, condition);
      proposals(uses, condition);
      uses.put(PromptType.BACKLOG_PLAN, "During automatic planning");
    }
    if (type != PromptType.INVESTIGATION_INTERVIEW) {
      uses.put(PromptType.EXISTING_DEPENDENCIES, "When planning or drafting tickets");
      uses.put(PromptType.INTERVIEW_DECISIONS, "When drafting after an interview");
    }
    uses.put(PromptType.TICKET_TYPES, "For ticket requests");
    uses.put(PromptType.YOLO_AVAILABLE, "When YOLO is available");
    uses.put(PromptType.YOLO_UNAVAILABLE, "When YOLO is unavailable");
    uses.put(PromptType.TEMPLATE_GUIDANCE, "With a selected template");
    uses.put(PromptType.TEMPLATE_VALUES, "With template fields");
    if (type == PromptType.INVESTIGATION_TO_TICKETS) {
      uses.put(PromptType.TICKET_DRAFTS, "When proposing drafts");
      uses.put(PromptType.DRAFT_REPLY, "When proposing drafts");
      uses.put(PromptType.PROPOSAL_CATEGORIES, "With selected expertise");
      uses.put(PromptType.SINGLE_DRAFT, "For a single ticket");
      uses.put(PromptType.BREAKDOWN_DRAFT, "For a breakdown");
      uses.put(PromptType.BATCH_EXECUTION, "During approved batches");
      uses.put(PromptType.BATCH_EDITS, "When editing in batches");
      uses.put(PromptType.BATCH_CREATION, "When creating in batches");
    }
  }
}
