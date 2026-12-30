package org.tubalabs.canai.integration.ai.prompts.template;

import java.util.ArrayList;
import java.util.List;
import java.util.stream.Stream;
import org.tubalabs.canai.integration.ai.prompts.PromptType;

/** Names in the prompt format. Dotted selections access explicitly published fields. */
public final class PromptVariables {
  public static final String WARMED = "warmedRepositoryContext";
  public static final String COMMON_INSTRUCTIONS = "commonInstructions";
  public static final List<String> TICKET_FIELDS = ticketFields(List.of());
  public static final List<String> FULL_TICKET_FIELDS = ticketFields(
      List.of("productKnowledge", "lessons", "designDocument", "interviewRounds", "comments"));
  public static final List<String> BRANCH_VARIABLES = List.of("testingBranch", "deploymentBranch");
  private static final List<String> TICKET_VARIABLES = ticketVariables();
  private static final List<String> GUIDED_VARIABLES = Stream.concat(
      Stream.of(COMMON_INSTRUCTIONS, WARMED), TICKET_VARIABLES.stream()).toList();
  private static final List<String> CATEGORY_VARIABLES = List.of("categoryText", "allCategories");

  private PromptVariables() {
  }

  public static List<String> forType(PromptType type) {
    if (type.fragment() && type != PromptType.COMMON_INSTRUCTIONS) {
      return switch (type) {
        case CATEGORY_RULES -> List.of("categoryScope");
        case REFERENCE_GUIDANCE -> List.of("source");
        case BATCH_CREATION -> List.of("firstNumber", "batchSize");
        case KNOWLEDGE_SUGGESTIONS -> List.of("maxFactCharacters");
        case DISCUSSION_SUGGESTIONS -> List.of("productProposalCriteria", "knowledgeRemovals",
            "maxFactCharacters");
        default -> List.of();
      };
    }
    if (type.tracksKnowledge()) {
      return GUIDED_VARIABLES;
    }
    return switch (type) {
      case CATEGORY_CHECK -> CATEGORY_VARIABLES;
      case CATEGORY_DISCOVERY -> List.of("categoryEvidence");
      case PRODUCT_DISCOVERY -> List.of("productScope", "maxFactCharacters");
      case INSTRUCTION_DRAFT -> List.of("instructionDraft");
      case TICKET_CLASSIFICATION -> List.of("classificationScope", "allCategories");
      case ADVICE -> List.of("blocker", "message");
      case REPAIR -> List.of("blocker");
      case CODE_HEALTH, DREAMING, DREAM_UPDATE -> List.of("dreamEvidence", "maxFactCharacters");
      case FACT_REWRITE, FACT_SPLIT -> List.of("entryText", "maxFactCharacters");
      case SUMMARY_REWRITE -> List.of("summaryEntry");
      case KNOWLEDGE_AUDIT -> List.of("auditEntries", "maxFactCharacters");
      case COMMON_INSTRUCTIONS -> Stream.concat(Stream.of(WARMED, "boardKnowledge"),
          TICKET_VARIABLES.stream()).toList();
      case INVESTIGATION -> List.of("repository", "attachments", "message", WARMED);
      case INVESTIGATION_INTERVIEW ->
          List.of("repository", "attachments", "message");
      case INVESTIGATION_TO_TICKETS ->
          List.of("repository", "attachments", "allCategories", "conversionInstructions");
      default -> TICKET_VARIABLES;
    };
  }

  /** Prompt selections that can be passed as a single console argument. */
  public static List<String> forCommand() {
    return TICKET_VARIABLES.stream().filter(name -> BRANCH_VARIABLES.contains(name)
        || name.matches("(?:fullTicket|ticket)\\.(?:id|title|type|branchName|createdAgo|"
            + "lastEditedAgo|priority|status|ticketSubState)")
        || name.matches("(?:fullTicket|ticket)\\.(?:designEngine|implementationEngine|"
            + "releaseCandidate)\\.[a-zA-Z]+")
        || name.equals("operation.sourceRef") || name.equals("operation.targetRef")
        || name.equals("operation.boardCheckout")).toList();
  }

  private static List<String> ticketFields(List<String> sections) {
    final List<String> fields = new ArrayList<>(List.of("id", "title", "description", "type",
        "releaseCandidate", "branchName", "priority", "designEngine", "implementationEngine",
        "categories", "testableGoals", "attachments", "status", "ticketSubState"));
    fields.addAll(sections);
    fields.addAll(List.of("createdAgo", "lastEditedAgo"));
    return List.copyOf(fields);
  }

  private static List<String> ticketVariables() {
    final List<String> names = new ArrayList<>(List.of("ticket", "fullTicket", "ticketCategories",
        "allCategories", "categoryInstructions", "comments", "productKnowledge", "lessons",
        "maxFactCharacters", "designDocument", "interview", "testResults", "operation"));
    names.addAll(BRANCH_VARIABLES);
    for (final String root : List.of("ticket.", "fullTicket.")) {
      final List<String> fields = root.equals("ticket.") ? TICKET_FIELDS : FULL_TICKET_FIELDS;
      for (final String field : fields) {
        names.add(root + field);
        if (field.equals("designEngine") || field.equals("implementationEngine")) {
          for (final String part : List.of("harness", "model", "effort")) {
            names.add(root + field + "." + part);
          }
        }
      }
      for (final String field : List.of("commitId", "sourceBranch", "targetBranch", "tagName")) {
        names.add(root + "releaseCandidate." + field);
      }
    }
    for (final String root : List.of("", "fullTicket.")) {
      for (final String field : List.of("productKnowledge.facts", "productKnowledge.references",
          "lessons.references", "memories", "memories.facts", "memories.references")) {
        names.add(root + field);
      }
    }
    names.addAll(List.of("operation.progress", "operation.sourceRef",
        "operation.targetRef", "operation.mergedCommits", "operation.conflicts",
        "operation.reason", "operation.boardCheckout", "operation.implementationVerification"));
    return List.copyOf(names);
  }
}
