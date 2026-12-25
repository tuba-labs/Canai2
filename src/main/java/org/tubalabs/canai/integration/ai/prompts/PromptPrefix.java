package org.tubalabs.canai.integration.ai.prompts;

import java.util.ArrayList;
import java.util.List;

/** The same ordered selection drives generation, preview and local editing restrictions. */
public final class PromptPrefix {
  private PromptPrefix() {
  }

  public static List<PromptType> parts(PromptType type, boolean whip, boolean sequential) {
    return switch (type) {
      case ADVICE -> List.of(PromptType.INVESTIGATION_COMMUNICATION, PromptType.ADVICE_GUIDANCE,
          PromptType.INVESTIGATION_PROGRESS);
      case INVESTIGATION_INTERVIEW -> List.of(PromptType.INVESTIGATION_COMMUNICATION,
          PromptType.INVESTIGATION_PROGRESS, PromptType.QUESTION_GUIDANCE);
      case INVESTIGATION, INVESTIGATION_TO_TICKETS ->
          List.of(PromptType.INVESTIGATION_COMMUNICATION, PromptType.INVESTIGATION_PROGRESS);
      case TICKET_REWRITE -> List.of(PromptType.COMMUNICATION, PromptType.REWRITE_PROGRESS);
      default -> type.fragment() ? List.of() : workflow(type, whip, sequential);
    };
  }

  private static List<PromptType> workflow(PromptType type, boolean whip, boolean sequential) {
    final List<PromptType> parts = new ArrayList<>();
    parts.add(PromptType.COMMUNICATION);
    if (type.supportsBlockingQuestions()) {
      parts.add(PromptType.BLOCKING_QUESTIONS);
      parts.add(PromptType.QUESTION_GUIDANCE);
    }
    if (type.reportsProgress()) {
      parts.add(PromptType.LIVE_PROGRESS);
      if (whip) {
        parts.add(PromptType.WHIP);
      }
    }
    if (type.usesResourceLeases()) {
      parts.add(PromptType.RESOURCE_LEASES);
      parts.add(PromptType.TEST_TIMINGS);
    }
    if (sequential) {
      parts.add(PromptType.MEDIA_CAPTURE);
      parts.add(PromptType.SEQUENTIAL_SUBTASKS);
      return parts;
    }
    if (type.integratesTesting()) {
      parts.add(PromptType.GIT);
      parts.add(PromptType.PUBLICATION);
      parts.add(PromptType.MEDIA_CAPTURE);
      parts.add(PromptType.IMPLEMENTATION_REPORT);
    } else if (type == PromptType.MERGE || type == PromptType.MERGE_RESUME) {
      parts.add(PromptType.MEDIA_CAPTURE);
    }
    if (type.tracksKnowledge()) {
      parts.add(PromptType.KNOWLEDGE_USAGE);
    }
    return parts;
  }
}
