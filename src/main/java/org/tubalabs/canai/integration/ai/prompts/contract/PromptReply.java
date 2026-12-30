package org.tubalabs.canai.integration.ai.prompts.contract;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.TreeSet;
import java.util.UUID;
import lombok.Builder;
import org.tubalabs.canai.board.categories.CategoryChange;
import org.tubalabs.canai.board.investigation.CreationBatch;
import org.tubalabs.canai.board.investigation.PlanScope;
import org.tubalabs.canai.board.knowledge.DreamFinding;
import org.tubalabs.canai.board.knowledge.KnowledgeChange;
import org.tubalabs.canai.board.knowledge.KnowledgeRequest;
import org.tubalabs.canai.board.knowledge.ProductFinding;
import org.tubalabs.canai.board.knowledge.audit.AuditFinding;
import org.tubalabs.canai.board.memories.MemoryCategoryName;
import org.tubalabs.canai.board.memories.MemoryProposal;
import org.tubalabs.canai.board.ticket.BacklogChange;
import org.tubalabs.canai.board.ticket.TicketFields;
import org.tubalabs.canai.board.ticket.TicketId;
import org.tubalabs.canai.board.ticket.TicketWork;
import org.tubalabs.canai.board.ticket.input.InputQuestion;
import org.tubalabs.canai.board.ticket.report.ImplementationReport;
import org.tubalabs.canai.board.ticket.subtask.SubtaskImage;

/** A validated operation result. Suggestions are returned to the caller for review. */
public sealed interface PromptReply {
  record Sequential(String outcome, List<Checkpoint> checkpoints, long sequence, int item,
                    String action, String evidence, List<SubtaskImage> images,
                    List<ImplementationReport.Image> screenshots) implements PromptReply {
    public Sequential {
      checkpoints = checkpoints == null ? List.of() : List.copyOf(checkpoints);
      screenshots = screenshots == null ? List.of()
          : ImplementationReport.validatedImages(screenshots);
      images = SubtaskImage.validated(images);
    }

    public record Checkpoint(int item, String action) {
    }
  }

  record Health(List<String> components, Map<String, String> coverage,
                List<Finding> findings) implements PromptReply {
    public record Finding(String key, String check, String references, String severity,
                          String confidence, String evidence, String impact, String correction,
                          String tradeoffs) {
    }
  }

  record Products(List<ProductFinding> findings) implements PromptReply {
    public Products {
      findings = List.copyOf(findings);
    }
  }

  record Audit(List<AuditFinding> findings) implements PromptReply {
    public Audit {
      findings = List.copyOf(findings);
    }
  }

  record DreamUpdate(String summary, String content) implements PromptReply {
  }

  record Dream(String examined, List<UUID> checked, List<String> tickets,
               List<DreamFinding> findings, Map<UUID, Integer> generality,
               List<String> files) implements PromptReply {
    public Dream(String examined, List<UUID> checked, List<String> tickets,
        List<DreamFinding> findings, Map<UUID, Integer> generality) {
      this(examined, checked, tickets, findings, generality, List.of());
    }

    public Dream(String examined, List<UUID> checked, List<String> tickets,
        List<DreamFinding> findings) {
      this(examined, checked, tickets, findings, null);
    }

    public Dream {
      files = files == null ? List.of() : List.copyOf(files);
      if (generality != null && !generality.keySet().equals(Set.copyOf(checked))) {
        throw new IllegalArgumentException("Rate each checked entry once.");
      }
      generality = generality == null ? Map.of() : Map.copyOf(generality);
    }
  }

  @Builder(toBuilder = true)
  record Rewrite(String title, String text, PromptEngineChoice designEngine,
                 PromptEngineChoice implementationEngine, List<String> categories,
                 List<String> proposedTestableGoals)
      implements PromptReply {
    public Rewrite {
      TicketFields.title(title);
      categories = categoryNames(categories);
      proposedTestableGoals = proposedTestableGoals == null ? List.of()
          : List.copyOf(proposedTestableGoals);
    }
  }

  record YoloPlan(String outcome, String operations, String resources, String effects,
                  String verification) implements PromptReply {
    public String review() {
      return "Operations\n" + operations + "\n\nAffected resources\n" + resources
          + "\n\nExpected effects\n" + effects + "\n\nVerification\n" + verification;
    }
  }

  record YoloResult(String outcome, String summary, String verification) implements PromptReply {
  }

  record MaintenancePlan(String outcome, String operation, String inspection,
                         String effects, String verification) implements PromptReply {
  }

  record MaintenanceExecution(String outcome, String planId) implements PromptReply {
  }

  record MaintenanceVerification(String outcome, String evidence) implements PromptReply {
  }

  record Instructions(String markdown) implements PromptReply {
  }

  record Discovery(List<Equivalent> proposals) implements PromptReply {
    public Discovery {
      proposals = List.copyOf(proposals);
    }

    public record Equivalent(String recommended, String other, String reason) {
    }
  }

  record Fact(String fact) implements PromptReply {
  }

  record Summary(String summary) implements PromptReply {
  }

  record Repair(String operation, String summary, List<Replacement> replacements)
      implements PromptReply {
    public Repair {
      replacements = List.copyOf(replacements);
    }
  }

  record Replacement(String path, String before, String after) {
  }

  record Facts(List<String> facts) implements PromptReply {
    public Facts {
      facts = List.copyOf(facts);
      if (facts.stream().map(KnowledgeChange::contentKey).distinct().count() != facts.size()) {
        throw new IllegalArgumentException("Duplicate facts.");
      }
    }
  }

  record Split(UUID proposal, List<String> facts) {
    public Split {
      facts = new Facts(facts).facts();
    }
  }

  record Answer(String answer,
                @JsonIgnoreProperties({"quote", "source", "justification", "evidence",
                    "repositoryRelevance"}) KnowledgeRequest saveRequest,
                CategoryChange categoryChange, List<AnswerFile> files,
                List<Proposal> tickets, Plan plan,
                List<KnowledgeChange> proposedProductKnowledge,
                List<KnowledgeChange> lessons, Split split) implements PromptReply {
    public Answer(String answer) {
      this(answer, null, null, List.of(), List.of(), null, List.of(), List.of(), null);
    }

    public Answer {
      proposedProductKnowledge = proposedProductKnowledge == null ? List.of()
          : List.copyOf(proposedProductKnowledge);
      lessons = lessons == null ? List.of() : List.copyOf(lessons);
      KnowledgeChange.validateBatch(proposedProductKnowledge, lessons);
      if (split != null && (saveRequest != null || !proposedProductKnowledge.isEmpty()
          || !lessons.isEmpty())) {
        throw new IllegalArgumentException("Split drafts cannot also submit proposals.");
      }
      if (saveRequest != null && (!proposedProductKnowledge.isEmpty() || !lessons.isEmpty())) {
        throw new IllegalArgumentException("Use the arrays for multiple knowledge requests.");
      }
      answer = answer == null ? "" : answer;
      tickets = tickets == null ? List.of() : new Proposals(tickets).tickets();
      files = files == null ? List.of() : List.copyOf(files);
      final Set<String> names = new TreeSet<>(String.CASE_INSENSITIVE_ORDER);
      for (final AnswerFile file : files) {
        if (!names.add(file.name())) {
          throw new IllegalArgumentException("Duplicate answer filename.");
        }
      }
    }
  }

  record Interview(String answer, List<InputQuestion> questions) implements PromptReply {
    public Interview {
      questions = List.copyOf(questions);
    }

    public String markdown() {
      final StringBuilder result = new StringBuilder(answer);
      for (int i = 0; i < questions.size(); i++) {
        result.append("\n\n").append(i + 1).append(". ")
            .append(questions.get(i).question().strip().replace("\n", "\n   "));
      }
      return result.toString();
    }
  }

  record Batch(Optional<CreationBatch> batch, List<BacklogChange> edits) implements PromptReply {
    public Batch {
      edits = edits == null ? List.of() : List.copyOf(edits);
    }
  }

  record Plan(int estimate, PlanScope scope, List<CreationPlan.Assignment> assignments) {
    public Plan {
      assignments = List.copyOf(assignments);
      if (scope.create().isEmpty() != (estimate == 0)) {
        throw new IllegalArgumentException("Estimate the new tickets or use zero for edits only.");
      }
    }
  }

  record CreationPlan(String answer, List<Assignment> assignments) implements PromptReply {
    public CreationPlan {
      // Earlier automatic orders saved only an answer.
      assignments = assignments == null ? List.of() : List.copyOf(assignments);
    }

    public record Assignment(int number, String title, List<TicketId> dependsOnTicketIds) {
      public Assignment {
        TicketFields.title(title);
        dependsOnTicketIds = List.copyOf(dependsOnTicketIds);
      }
    }
  }

  record Proposals(List<Proposal> tickets) implements PromptReply {
    public Proposals {
      tickets = List.copyOf(tickets);
      for (int i = 0; i < tickets.size(); i++) {
        for (final int dependency : tickets.get(i).dependsOn()) {
          if (dependency < 1 || dependency > i) {
            throw new IllegalArgumentException("Expected a dependency on an earlier ticket.");
          }
        }
      }
    }
  }

  @Builder(toBuilder = true)
  record Proposal(String title, String text, PromptEngineChoice designEngine,
                  PromptEngineChoice implementationEngine, List<String> categories,
                  List<String> proposedTestableGoals, List<UUID> attachmentIds,
                  List<Integer> dependsOn, TicketWork work, List<TicketId> dependsOnTicketIds,
                  Map<String, String> templateValues) {
    public Proposal(String title, String text, PromptEngineChoice designEngine,
        PromptEngineChoice implementationEngine, List<String> categories,
        List<String> proposedTestableGoals, List<UUID> attachmentIds, List<Integer> dependsOn) {
      this(title, text, designEngine, implementationEngine, categories, proposedTestableGoals,
          attachmentIds, dependsOn, TicketWork.IMPLEMENTATION, List.of(), Map.of());
    }

    public Proposal {
      templateValues = templateValues == null ? Map.of() : Map.copyOf(templateValues);
      work = work == null ? TicketWork.IMPLEMENTATION : work;
      TicketFields.title(title);
      categories = categoryNames(categories);
      proposedTestableGoals = List.copyOf(proposedTestableGoals);
      attachmentIds = List.copyOf(attachmentIds);
      dependsOn = List.copyOf(dependsOn);
      dependsOnTicketIds = dependsOnTicketIds == null ? List.of() : List.copyOf(dependsOnTicketIds);
    }
  }

  record Classification(List<String> categories) implements PromptReply {
    public Classification {
      categories = categoryNames(categories);
    }
  }

  record Category(Optional<String> existingCategory) implements PromptReply {
  }

  record FeatureReport(String outcome, List<Check> checks) implements PromptReply {
    public FeatureReport {
      checks = List.copyOf(checks);
    }

    public record Check(String request, String verdict, String observed) {
    }
  }

  record Design(String outcome, String designDocument) implements PromptReply {
  }

  record Questions(String outcome, List<InputQuestion> questions, String progress)
      implements PromptReply {
    public Questions {
      questions = List.copyOf(questions);
    }
  }

  record Implementation(String outcome, String summary,
                        List<KnowledgeChange> proposedProductKnowledge,
                        List<KnowledgeChange> lessons, List<MemoryProposal> proposedMemories,
                        List<String> proposedTestableGoals,
                        Optional<ImplementationReport> report, Optional<String> testingCommit,
                        List<GoalResult> goalResults, Optional<String> source,
                        Optional<String> target, List<ImplementationReport.Image> ticketImages)
      implements PromptReply {
    public List<ImplementationReport.Image> screenshots() {
      return report.map(ImplementationReport::images).orElse(ticketImages);
    }

    public Implementation {
      ticketImages = ticketImages == null ? List.of()
          : ImplementationReport.validatedImages(ticketImages);
      goalResults = goalResults == null ? List.of() : List.copyOf(goalResults);
      if (proposedProductKnowledge != null && summary.isBlank()) {
        throw new IllegalArgumentException("An implementation summary is required.");
      }
      proposedProductKnowledge = proposedProductKnowledge == null ? List.of()
          : List.copyOf(proposedProductKnowledge);
      lessons = lessons == null ? List.of() : List.copyOf(lessons);
      KnowledgeChange.validateBatch(proposedProductKnowledge, lessons);
      proposedMemories = proposedMemories == null ? List.of() : List.copyOf(proposedMemories);
      proposedMemories.forEach(MemoryProposal::validateCategories);
      proposedTestableGoals = proposedTestableGoals == null ? List.of()
          : List.copyOf(proposedTestableGoals);
    }
  }

  record GitChange(String outcome, String summary, List<String> commits,
                   List<UUID> invalidatedGoals) implements PromptReply {
    public GitChange {
      commits = List.copyOf(commits);
      invalidatedGoals = invalidatedGoals == null ? List.of() : List.copyOf(invalidatedGoals);
    }
  }

  record ReleaseCandidate(String outcome, String summary, String sourceCommit, String targetCommit)
      implements PromptReply {
  }

  record Cancellation(String outcome, String summary, List<String> revertedCommits,
                      String localBranch, String remoteBranch) implements PromptReply {
    public Cancellation {
      revertedCommits = List.copyOf(revertedCommits);
    }
  }

  record Failure(String outcome, String reason, String progress) implements PromptReply {
  }

  private static List<String> categoryNames(List<String> names) {
    MemoryCategoryName.keys(names);
    return List.copyOf(names);
  }
}
