package org.tubalabs.canai.board.ticket.history;

import org.tubalabs.canai.board.ticket.boardstate.TicketStatus;
import org.tubalabs.canai.board.ticket.boardstate.TicketSubState;
import org.tubalabs.canai.integration.ai.prompts.PromptType;

/** Retries and continuations share their original stage within one test iteration. */
public enum WorkStage {
  DESIGN, IMPLEMENTATION, MERGE, OTHER;

  public static WorkStage of(PromptType type) {
    return switch (type) {
      case DESIGN -> DESIGN;
      case TEST_FEATURE, MICRO_IMPLEMENTATION, IMPLEMENTATION, IMPLEMENTATION_RESUME ->
          IMPLEMENTATION;
      case MERGE, MERGE_RESUME -> MERGE;
      default -> OTHER;
    };
  }

  public static WorkStage of(TicketSubState step) {
    final TicketStatus.Running.Substates steps = TicketStatus.RUNNING.substate();
    if (step == steps.DESIGNING) {
      return DESIGN;
    }
    if (step == steps.MICRO_IMPLEMENTATION || step == steps.IMPLEMENTING) {
      return IMPLEMENTATION;
    }
    return step == steps.MERGING ? MERGE : OTHER;
  }

  public static boolean counts(PromptType type) {
    return type.reportsProgress() || type == PromptType.CANCEL
        || type == PromptType.RELEASE_CANDIDATE;
  }
}
