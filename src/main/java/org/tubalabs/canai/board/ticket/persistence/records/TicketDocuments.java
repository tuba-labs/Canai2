package org.tubalabs.canai.board.ticket.persistence.records;

import java.util.List;
import java.util.Map;
import java.util.Set;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.tubalabs.canai.board.ticket.PlanReceiptDbo;
import org.tubalabs.canai.board.ticket.TicketDependencyDbo;
import org.tubalabs.canai.board.ticket.TicketOriginDbo;
import org.tubalabs.canai.board.ticket.TicketReferenceDbo;
import org.tubalabs.canai.board.ticket.advice.BlockerMessageDbo;
import org.tubalabs.canai.board.ticket.attachments.TicketAttachmentDbo;
import org.tubalabs.canai.board.ticket.cancellation.TicketCancellationDbo;
import org.tubalabs.canai.board.ticket.comments.TicketCommentDbo;
import org.tubalabs.canai.board.ticket.health.HealthBatchDbo;
import org.tubalabs.canai.board.ticket.history.ManualHookDbo;
import org.tubalabs.canai.board.ticket.history.TicketActivityDbo;
import org.tubalabs.canai.board.ticket.history.TicketPreparationDbo;
import org.tubalabs.canai.board.ticket.history.TicketTimeDbo;
import org.tubalabs.canai.board.ticket.history.TicketTransitionDbo;
import org.tubalabs.canai.board.ticket.input.TicketInputDbo;
import org.tubalabs.canai.board.ticket.input.TicketInputQuestionDbo;
import org.tubalabs.canai.board.ticket.memory.ConnectedMemoryDbo;
import org.tubalabs.canai.board.ticket.memory.TicketMemoryCategoryDbo;
import org.tubalabs.canai.board.ticket.prompts.TicketDiagnosticDbo;
import org.tubalabs.canai.board.ticket.prompts.TicketInvalidReplyDbo;
import org.tubalabs.canai.board.ticket.prompts.TicketKnowledgeContextDbo;
import org.tubalabs.canai.board.ticket.prompts.TicketPromptRequestDbo;
import org.tubalabs.canai.board.ticket.prompts.TicketPromptResponseDbo;
import org.tubalabs.canai.board.ticket.prompts.TicketPublicationDbo;
import org.tubalabs.canai.board.ticket.prompts.TicketRetryDbo;
import org.tubalabs.canai.board.ticket.prompts.TicketWorkFailureDbo;
import org.tubalabs.canai.board.ticket.recovery.TicketRecoveryDbo;
import org.tubalabs.canai.board.ticket.release.CandidateEventDbo;
import org.tubalabs.canai.board.ticket.release.CandidateGoalDbo;
import org.tubalabs.canai.board.ticket.release.CandidateTicketDbo;
import org.tubalabs.canai.board.ticket.report.ReportImageDbo;
import org.tubalabs.canai.board.ticket.subtask.SubtaskAttemptDbo;
import org.tubalabs.canai.board.ticket.subtask.SubtaskImageDbo;
import org.tubalabs.canai.board.ticket.subtask.SubtaskPlanDbo;
import org.tubalabs.canai.board.ticket.subtask.SubtaskProgressDbo;
import org.tubalabs.canai.board.ticket.testablegoal.AiReviewDbo;
import org.tubalabs.canai.board.ticket.testablegoal.AiTestDbo;
import org.tubalabs.canai.board.ticket.testablegoal.TicketTestableGoalDbo;
import org.tubalabs.canai.board.ticket.testablegoal.TicketTestableGoalTestDbo;
import org.tubalabs.canai.board.ticket.work.DependencyReviewDbo;
import org.tubalabs.canai.board.ticket.work.MaintenanceEventDbo;
import org.tubalabs.canai.board.ticket.work.ReleaseMemberDbo;
import org.tubalabs.canai.board.ticket.work.TicketMergeDbo;
import org.tubalabs.canai.board.ticket.work.TicketRefreshDbo;
import org.tubalabs.canai.board.ticket.work.TicketRepairDbo;

/** Immutable formats shared by all board checkouts. Each path starts at the owning record. */
@Configuration
public class TicketDocuments {
  public List<TicketDocument<?>> children() {
    return List.of(subtaskPlans(), subtaskProgress(), subtaskAttempts(), subtaskImages(),
        healthBatches(), dependencies(), references(), origins(), planReceipts(), recoveries(),
        maintenanceEvents(),
        releaseMembers(), candidateTickets(), candidateGoals(), candidateEvents(),
        merges(), checkoutRefreshes(), dependencyReviews(),
        repairs(), reportImages(), ticketComments(), ticketAttachments(), ticketCategories(),
        ticketMemories(), ticketGoals(), testResponses(), aiTests(), aiReviews(),
        knowledgeContexts(), promptRequests(),
        promptResponses(), ticketActivities(), manualHooks(),
        diagnostics(), invalidReplies(), retryRequests(), workFailures(), publications(),
        ticketTimes(), preparations(), ticketTransitions(), cancellations(), interviewQuestions(),
        blockerMessages());
  }

  @Bean
  public TicketDocument<SubtaskImageDbo> subtaskImages() {
    return new TicketDocument<>(SubtaskImageDbo.class, "subtaskImages", "metadata.yml",
        Map.of("alt", "alt.txt"));
  }

  @Bean
  public TicketDocument<SubtaskPlanDbo> subtaskPlans() {
    return new TicketDocument<>(SubtaskPlanDbo.class, "subtaskPlans", "metadata.yml",
        Map.of("names", "names.txt"));
  }

  @Bean
  public TicketDocument<SubtaskProgressDbo> subtaskProgress() {
    return new TicketDocument<>(SubtaskProgressDbo.class, "subtaskProgress", "metadata.yml",
        Map.of("current", "current.txt", "summary", "summary.md", "checks", "checks.md"));
  }

  @Bean
  public TicketDocument<SubtaskAttemptDbo> subtaskAttempts() {
    return new TicketDocument<>(SubtaskAttemptDbo.class, "subtaskAttempts", "metadata.yml",
        Map.of("evidence", "evidence.md"));
  }

  @Bean
  public TicketDocument<HealthBatchDbo> healthBatches() {
    return new TicketDocument<>(HealthBatchDbo.class, "healthBatches", "metadata.yml", Map.of());
  }

  @Bean
  public TicketDocument<MaintenanceEventDbo> maintenanceEvents() {
    return new TicketDocument<>(MaintenanceEventDbo.class, "maintenance", "metadata.yml",
        Map.of("detail", "detail.md"));
  }

  @Bean
  public TicketDocument<TicketReferenceDbo> references() {
    return new TicketDocument<>(TicketReferenceDbo.class, "references");
  }

  @Bean
  public TicketDocument<TicketDependencyDbo> dependencies() {
    return new TicketDocument<>(TicketDependencyDbo.class, "dependencies");
  }

  @Bean
  public TicketDocument<TicketRecoveryDbo> recoveries() {
    return new TicketDocument<>(TicketRecoveryDbo.class, "recoveries");
  }

  @Bean
  public TicketDocument<PlanReceiptDbo> planReceipts() {
    return new TicketDocument<>(PlanReceiptDbo.class, "planReceipts");
  }

  @Bean
  public TicketDocument<TicketOriginDbo> origins() {
    return new TicketDocument<>(TicketOriginDbo.class, "origins");
  }

  @Bean
  public TicketDocument<CandidateTicketDbo> candidateTickets() {
    return new TicketDocument<>(CandidateTicketDbo.class, "candidateTickets", "metadata.yml",
        Map.of("history", "history.md"));
  }

  @Bean
  public TicketDocument<CandidateGoalDbo> candidateGoals() {
    return new TicketDocument<>(CandidateGoalDbo.class, "candidateGoals", "metadata.yml",
        Map.of("text", "goal.md"));
  }

  @Bean
  public TicketDocument<CandidateEventDbo> candidateEvents() {
    return new TicketDocument<>(CandidateEventDbo.class, "candidateEvents", "metadata.yml",
        Map.of("comment", "comment.md", "testedGoalText", "goal.md"));
  }

  @Bean
  public TicketDocument<ReleaseMemberDbo> releaseMembers() {
    return new TicketDocument<>(ReleaseMemberDbo.class, "releaseMembers");
  }

  @Bean
  public TicketDocument<TicketMergeDbo> merges() {
    return new TicketDocument<>(TicketMergeDbo.class, "merges");
  }

  @Bean
  public TicketDocument<DependencyReviewDbo> dependencyReviews() {
    return new TicketDocument<>(DependencyReviewDbo.class, "dependencyReviews", "metadata.yml",
        Map.of("files", "files.txt", "diff", "diff.txt", "feedback", "feedback.md"));
  }

  @Bean
  public TicketDocument<TicketRefreshDbo> checkoutRefreshes() {
    return new TicketDocument<>(TicketRefreshDbo.class, "checkoutRefreshes");
  }

  @Bean
  public TicketDocument<TicketRepairDbo> repairs() {
    return new TicketDocument<>(TicketRepairDbo.class, "repairs", "metadata.yml",
        Map.of("result", "result.md"));
  }

  @Bean
  public TicketDocument<ReportImageDbo> reportImages() {
    return new TicketDocument<>(ReportImageDbo.class, "reportImages");
  }

  @Bean
  public TicketDocument<TicketCommentDbo> ticketComments() {
    return new TicketDocument<>(TicketCommentDbo.class, "comments", "metadata.yml",
        Map.of("content", "body.md"));
  }

  @Bean
  public TicketDocument<TicketAttachmentDbo> ticketAttachments() {
    return new TicketDocument<>(TicketAttachmentDbo.class, "attachments");
  }

  @Bean
  public TicketDocument<TicketMemoryCategoryDbo> ticketCategories() {
    return new TicketDocument<>(TicketMemoryCategoryDbo.class, "categories");
  }

  @Bean
  public TicketDocument<ConnectedMemoryDbo> ticketMemories() {
    return new TicketDocument<>(ConnectedMemoryDbo.class, "memories");
  }

  @Bean
  public TicketDocument<AiTestDbo> aiTests() {
    return new TicketDocument<>(AiTestDbo.class, "aiTests", "metadata.yml",
        Map.of("comment", "comment.md", "testedGoalText", "testedGoalText.md"));
  }

  @Bean
  public TicketDocument<AiReviewDbo> aiReviews() {
    return new TicketDocument<>(AiReviewDbo.class, "aiReviews", "metadata.yml",
        Map.of("comment", "comment.md"));
  }

  @Bean
  public TicketDocument<TicketTestableGoalDbo> ticketGoals() {
    return new TicketDocument<>(TicketTestableGoalDbo.class, "testableGoals", "goal.yml",
        Map.of("text", "description.md"));
  }

  @Bean
  public TicketDocument<TicketTestableGoalTestDbo> testResponses() {
    return new TicketDocument<>(TicketTestableGoalTestDbo.class, "responses", "metadata.yml",
        Map.of("comment", "comment.md", "testedGoalText", "testedGoalText.md"));
  }

  @Bean
  public TicketDocument<TicketKnowledgeContextDbo> knowledgeContexts() {
    return new TicketDocument<>(TicketKnowledgeContextDbo.class, "knowledgeContexts");
  }

  @Bean
  public TicketDocument<TicketPromptRequestDbo> promptRequests() {
    return new TicketDocument<>(TicketPromptRequestDbo.class, "prompts", "request.yml",
        Map.of("message", "request.txt"));
  }

  @Bean
  public TicketDocument<TicketPromptResponseDbo> promptResponses() {
    return new TicketDocument<>(TicketPromptResponseDbo.class, "prompts", "response.yml",
        Map.of("message", "response.txt"));
  }

  @Bean
  public TicketDocument<TicketPublicationDbo> publications() {
    return new TicketDocument<>(TicketPublicationDbo.class, "publications", "metadata.yml",
        Map.of("explanation", "explanation.md"));
  }

  @Bean
  public TicketDocument<TicketDiagnosticDbo> diagnostics() {
    return new TicketDocument<>(TicketDiagnosticDbo.class, "prompts", "diagnostic.yml", Map.of());
  }

  @Bean
  public TicketDocument<TicketInvalidReplyDbo> invalidReplies() {
    return new TicketDocument<>(TicketInvalidReplyDbo.class, "prompts", "invalid_reply.yml",
        Map.of("reason", "invalid_reply.txt"));
  }

  @Bean
  public TicketDocument<TicketRetryDbo> retryRequests() {
    return new TicketDocument<>(TicketRetryDbo.class, "prompts", "retry.yml",
        Map.of("guidance", "guidance.txt", "implementationInstructions", "implementation.txt"),
        Set.of("guidance", "implementationInstructions"));
  }

  @Bean
  public TicketDocument<TicketWorkFailureDbo> workFailures() {
    return new TicketDocument<>(TicketWorkFailureDbo.class, "prompts", "work_failure.yml",
        Map.of("explanation", "work_failure.md"));
  }

  @Bean
  public TicketDocument<TicketActivityDbo> ticketActivities() {
    return new TicketDocument<>(TicketActivityDbo.class, "activities");
  }

  @Bean
  public TicketDocument<ManualHookDbo> manualHooks() {
    return new TicketDocument<>(ManualHookDbo.class, "manualHooks");
  }

  @Bean
  public TicketDocument<TicketPreparationDbo> preparations() {
    return new TicketDocument<>(TicketPreparationDbo.class, "preparation");
  }

  @Bean
  public TicketDocument<TicketTimeDbo> ticketTimes() {
    return new TicketDocument<>(TicketTimeDbo.class, "timing");
  }

  @Bean
  public TicketDocument<TicketTransitionDbo> ticketTransitions() {
    return new TicketDocument<>(TicketTransitionDbo.class, "transitions");
  }

  @Bean
  public TicketDocument<TicketCancellationDbo> cancellations() {
    return new TicketDocument<>(TicketCancellationDbo.class, "cancellations", "metadata.yml",
        Map.of("explanation", "explanation.md"));
  }

  @Bean
  public TicketDocument<TicketInputDbo> interviewRounds() {
    return new TicketDocument<>(TicketInputDbo.class, "input");
  }

  @Bean
  public TicketDocument<TicketInputQuestionDbo> interviewQuestions() {
    return new TicketDocument<>(TicketInputQuestionDbo.class, "questions", "metadata.yml",
        Map.of("question", "question.md", "answer", "answer.md", "optionText", "options.txt",
            "comment", "comment.md", "recommendation", "recommendation.txt"),
        Set.of("answer", "optionText", "comment", "recommendation"));
  }

  @Bean
  public TicketDocument<BlockerMessageDbo> blockerMessages() {
    return new TicketDocument<>(BlockerMessageDbo.class, "adviceMessages", "metadata.yml",
        Map.of("message", "message.md", "prompt", "prompt.txt", "answer", "answer.md",
            "error", "error.txt"), Set.of("answer", "error"));
  }
}
