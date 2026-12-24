package org.tubalabs.canai.integration.ai.prompts;

import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.tubalabs.canai.integration.ai.prompts.contract.ReplyKind;

@Configuration(proxyBeanMethods = false)
class PromptDefinitions {
  @Bean
  PromptDefinition codeHealthPrompt() {
    return new PromptDefinition(PromptType.CODE_HEALTH, ReplyKind.CODE_HEALTH);
  }

  @Bean
  PromptDefinition ticketRewritePrompt() {
    return new PromptDefinition(PromptType.TICKET_REWRITE, ReplyKind.REWRITE);
  }

  @Bean
  PromptDefinition advicePrompt() {
    return new PromptDefinition(PromptType.ADVICE, ReplyKind.INVESTIGATION);
  }

  @Bean
  PromptDefinition repairPrompt() {
    return new PromptDefinition(PromptType.REPAIR, ReplyKind.REPAIR);
  }

  @Bean
  PromptDefinition dreamUpdatePrompt() {
    return new PromptDefinition(PromptType.DREAM_UPDATE, ReplyKind.DREAM_UPDATE);
  }

  @Bean
  PromptDefinition dreamingPrompt() {
    return new PromptDefinition(PromptType.DREAMING, ReplyKind.DREAMING);
  }

  @Bean
  PromptDefinition productDiscoveryPrompt() {
    return new PromptDefinition(PromptType.PRODUCT_DISCOVERY, ReplyKind.PRODUCT_DISCOVERY);
  }

  @Bean
  PromptDefinition knowledgeAuditPrompt() {
    return new PromptDefinition(PromptType.KNOWLEDGE_AUDIT, ReplyKind.KNOWLEDGE_AUDIT);
  }

  @Bean
  PromptDefinition factRewritePrompt() {
    return new PromptDefinition(PromptType.FACT_REWRITE, ReplyKind.FACT);
  }

  @Bean
  PromptDefinition instructionDraftPrompt() {
    return new PromptDefinition(PromptType.INSTRUCTION_DRAFT, ReplyKind.INSTRUCTION_DRAFT);
  }

  @Bean
  PromptDefinition investigationPrompt() {
    return new PromptDefinition(PromptType.INVESTIGATION, ReplyKind.INVESTIGATION_CHAT);
  }

  @Bean
  PromptDefinition investigationInterviewPrompt() {
    return new PromptDefinition(PromptType.INVESTIGATION_INTERVIEW,
        ReplyKind.INVESTIGATION_INTERVIEW);
  }

  @Bean
  PromptDefinition investigationTicketsPrompt() {
    return new PromptDefinition(PromptType.INVESTIGATION_TO_TICKETS,
        ReplyKind.TICKET_DRAFTS);
  }

  @Bean
  PromptDefinition categoryDiscoveryPrompt() {
    return new PromptDefinition(PromptType.CATEGORY_DISCOVERY, ReplyKind.CATEGORY_DISCOVERY);
  }

  @Bean
  PromptDefinition categoryCheckPrompt() {
    return new PromptDefinition(PromptType.CATEGORY_CHECK, ReplyKind.CATEGORY);
  }

  @Bean
  PromptDefinition ticketClassificationPrompt() {
    return new PromptDefinition(PromptType.TICKET_CLASSIFICATION, ReplyKind.CLASSIFICATION);
  }

  @Bean
  PromptDefinition yoloPlanPrompt() {
    return new PromptDefinition(PromptType.YOLO_PLAN, ReplyKind.YOLO_PLAN);
  }

  @Bean
  PromptDefinition yoloExecutePrompt() {
    return new PromptDefinition(PromptType.YOLO_EXECUTE, ReplyKind.YOLO_EXECUTE);
  }

  @Bean
  PromptDefinition maintenancePlanPrompt() {
    return new PromptDefinition(PromptType.MAINTENANCE_PLAN, ReplyKind.MAINTENANCE_PLAN);
  }

  @Bean
  PromptDefinition maintenanceExecutePrompt() {
    return new PromptDefinition(PromptType.MAINTENANCE_EXECUTE, ReplyKind.MAINTENANCE_EXECUTE);
  }

  @Bean
  PromptDefinition maintenanceVerifyPrompt() {
    return new PromptDefinition(PromptType.MAINTENANCE_VERIFY, ReplyKind.MAINTENANCE_VERIFY);
  }

  @Bean
  PromptDefinition designPrompt() {
    return new PromptDefinition(PromptType.DESIGN, ReplyKind.DESIGN);
  }

  @Bean
  PromptDefinition testFeaturePrompt() {
    return new PromptDefinition(PromptType.TEST_FEATURE, ReplyKind.TEST_FEATURE);
  }

  @Bean
  PromptDefinition commonInstructionsPrompt() {
    return PromptDefinition.fragment(PromptType.COMMON_INSTRUCTIONS);
  }

  @Bean
  PromptDefinition microImplementationPrompt() {
    return new PromptDefinition(PromptType.MICRO_IMPLEMENTATION, ReplyKind.MICRO_IMPLEMENTATION);
  }

  @Bean
  PromptDefinition implementationPrompt() {
    return new PromptDefinition(PromptType.IMPLEMENTATION, ReplyKind.IMPLEMENTATION);
  }

  @Bean
  PromptDefinition implementationResumePrompt() {
    return new PromptDefinition(PromptType.IMPLEMENTATION_RESUME, ReplyKind.IMPLEMENTATION);
  }

  @Bean
  PromptDefinition mergePrompt() {
    return new PromptDefinition(PromptType.MERGE, ReplyKind.MERGE);
  }

  @Bean
  PromptDefinition mergeResumePrompt() {
    return new PromptDefinition(PromptType.MERGE_RESUME, ReplyKind.MERGE);
  }

  @Bean
  PromptDefinition revertPrompt() {
    return new PromptDefinition(PromptType.REVERT, ReplyKind.REVERT);
  }

  @Bean
  PromptDefinition revertResumePrompt() {
    return new PromptDefinition(PromptType.REVERT_RESUME, ReplyKind.REVERT);
  }

  @Bean
  PromptDefinition cancellationPrompt() {
    return new PromptDefinition(PromptType.CANCEL, ReplyKind.CANCEL);
  }

  @Bean
  PromptDefinition releaseCandidatePrompt() {
    return new PromptDefinition(PromptType.RELEASE_CANDIDATE, ReplyKind.RELEASE_CANDIDATE);
  }
}
