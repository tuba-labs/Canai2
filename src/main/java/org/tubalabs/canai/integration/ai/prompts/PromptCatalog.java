package org.tubalabs.canai.integration.ai.prompts;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import org.springframework.core.io.ClassPathResource;
import org.springframework.stereotype.Component;
import org.tubalabs.canai.integration.ai.prompts.contract.ReplyKind;
import org.tubalabs.canai.integration.ai.prompts.template.PromptTemplate;
import org.tubalabs.canai.integration.ai.prompts.template.PromptTemplate.Origin;

@Component
public final class PromptCatalog {
  private final Map<PromptType, PromptDefinition> definitions = new EnumMap<>(PromptType.class);
  private final Map<PromptType, PromptTemplate> defaults = new EnumMap<>(PromptType.class);

  private final String investigation;
  private final String advice;
  private final String investigationProgress;
  private final String communication;
  private final String blockingQuestions;
  private final String questionGuidance;
  private final String progress;
  private final String whip;
  private final String resourceLease;
  private final String testTimings;
  private final String mediaCapture;
  private final String implementationReport;
  private final String productCriteria;
  private final String knowledgeRemovals;
  private final String productProposalCriteria;
  private final PromptTemplate implementationFindings;
  private final String testing;
  private final String publication;
  private final String aiTests;
  private final String mergeTests;
  private final String rewriteProgress;

  public PromptCatalog(List<PromptDefinition> operations) throws IOException {
    investigation = shared("investigation");
    advice = shared("advice");
    investigationProgress = shared("investigation-progress");
    communication = shared("communication");
    questionGuidance = shared("question-guidance");
    blockingQuestions = shared("blocking-questions") + "\n" + questionGuidance;
    progress = shared("progress");
    whip = shared("whip");
    resourceLease = shared("resource-lease");
    testTimings = shared("test-timings");
    mediaCapture = shared("media-capture");
    implementationReport = shared("implementation-report");
    knowledgeRemovals = shared("knowledge-removals");
    productCriteria = shared("product-knowledge");
    productProposalCriteria = productCriteria + "\n\n" + shared("product-evidence");
    implementationFindings = new PromptTemplate(PromptType.IMPLEMENTATION, Origin.BUNDLED,
        shared("implementation-findings"));
    testing = shared("testing");
    publication = shared("publication");
    aiTests = shared("ai-tests");
    mergeTests = shared("merge-ai-tests");
    rewriteProgress = shared("rewrite-progress");
    for (final PromptDefinition definition : operations) {
      final PromptType type = definition.type();
      if (definitions.putIfAbsent(type, definition) != null) {
        throw new IllegalStateException("Duplicate prompt definition for " + type);
      }
      final ClassPathResource resource = new ClassPathResource("prompts/" + definition.filename());
      defaults.put(type, new PromptTemplate(type, Origin.BUNDLED,
          resource.getContentAsString(StandardCharsets.UTF_8)));
    }
  }

  private static String shared(String name) throws IOException {
    return new ClassPathResource("prompts/shared/" + name + ".md")
        .getContentAsString(StandardCharsets.UTF_8).strip();
  }

  public String goalInstructions(ReplyKind kind) {
    return kind == ReplyKind.MERGE ? mergeTests : aiTests;
  }

  public String implementationFindings(int factLimit) {
    return implementationFindings.render(Map.of("maxFactCharacters", Integer.toString(factLimit)))
        + "\n\n" + productProposalCriteria + "\n\n" + knowledgeRemovals;
  }

  public String knowledgeRemovals() {
    return knowledgeRemovals;
  }

  public String productCriteria() {
    return productCriteria;
  }

  public String productProposalCriteria() {
    return productProposalCriteria;
  }

  public String investigationProgress() {
    return investigationProgress;
  }

  public String instructions(PromptType type) {
    return instructions(type, true);
  }

  public String instructions(PromptType type, boolean showWhip) {
    return instructions(type, showWhip, false);
  }

  public String batchInstructions(PromptType type, boolean showWhip) {
    return instructions(type, showWhip, true);
  }

  private String instructions(PromptType type, boolean showWhip, boolean batch) {
    if (type == PromptType.COMMON_INSTRUCTIONS) {
      return "";
    }
    if (type == PromptType.ADVICE) {
      return investigation + "\n\n" + advice + "\n\n" + investigationProgress;
    }
    if (type == PromptType.INVESTIGATION_INTERVIEW) {
      return investigation + "\n\n" + investigationProgress + "\n\n## Questions\n"
          + questionGuidance;
    }
    if (type == PromptType.INVESTIGATION || type == PromptType.INVESTIGATION_TO_TICKETS) {
      return investigation + "\n\n" + investigationProgress;
    }
    if (type == PromptType.TICKET_REWRITE) {
      return communication + "\n\n" + rewriteProgress;
    }
    final String instructions = type.supportsBlockingQuestions()
        ? communication + "\n\n" + blockingQuestions : communication;
    if (!type.reportsProgress()) {
      return instructions;
    }
    final String common = instructions + "\n\n" + progress + (showWhip ? "\n" + whip : "");
    final String instructionsForRun = type.usesResourceLeases()
        ? common + "\n\n" + resourceLease : common;
    final String verification = type.reportsTestTimings()
        ? instructionsForRun + "\n\n" + testTimings : instructionsForRun;
    if (batch) {
      return verification + "\n\n" + mediaCapture + """


          Work on the current item in operation.progress. Give focused checks in evidence.
          Return continue with its sequence, item and action. Canai checkpoints your edits
          and queues the next item or combined verification. Leave Git writes, integration,
          the final report and knowledge proposals for that combined turn. Include usedKnowledge.
          Use complete for changes, no_change for an already satisfied item, correct for a
          correction to an earlier item or fail with evidence of attempted repairs.
          For optional screenshots, save up to four PNG or JPEG files directly in CANAI_REPORT_DIR
          (10 MiB each, 12 MP, 8192 px per side). Return screenshots with file and descriptive alt.
          """;
    }
    final String integration = testing + "\n" + publication;
    final String workflow = type.integratesTesting()
        ? verification + "\n\n" + integration : verification;
    final String guidance = switch (definition(type).reply()) {
      case IMPLEMENTATION -> workflow + "\n\n" + mediaCapture + "\n\n" + implementationReport;
      case MICRO_IMPLEMENTATION -> workflow + "\n\n" + mediaCapture + """


          ## Ticket screenshots
          Keep written browserVerification. Optionally save up to four useful screenshots directly
          in CANAI_REPORT_DIR outside the checkout for ticket review only. No blog post or video.
          Return images with file and descriptive alt text. Omit images if none help or capture
          could expose private information. Use unique ASCII names starting with a letter or digit,
          then letters, digits, underscores or hyphens. Use .png, .jpg or .jpeg.
          Max 10 MiB, 12 MP and 8192 px per side.""";
      case MERGE -> workflow + "\n\n" + mediaCapture;
      default -> workflow;
    };
    return type.tracksKnowledge() ? guidance + """


        ## Knowledge usage
        Include usedKnowledge in every outcome. List stable IDs of Product knowledge and Lessons
        actually used, including independent MCP discoveries. Omit entries merely read or relevant.
        Return [] for none. Give no ratings or explanations.""" : guidance;
  }

  public List<PromptType> types() {
    return List.copyOf(definitions.keySet());
  }

  public List<PromptType> operations() {
    return definitions.values().stream().filter(entry -> entry.replyKind().isPresent())
        .map(PromptDefinition::type).toList();
  }

  public PromptDefinition definition(PromptType type) {
    final PromptDefinition definition = definitions.get(type);
    if (definition == null) {
      throw new IllegalArgumentException("No prompt definition for " + type);
    }
    return definition;
  }

  public PromptTemplate bundled(PromptType type) {
    return defaults.get(definition(type).type());
  }
}
