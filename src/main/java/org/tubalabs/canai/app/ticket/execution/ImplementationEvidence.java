package org.tubalabs.canai.app.ticket.execution;

import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import org.tubalabs.canai.app.ticket.execution.TicketStepAttempts.Result;
import org.tubalabs.canai.board.ticket.testablegoal.AiTestDbo;
import org.tubalabs.canai.board.ticket.work.ImplementationRevision;
import org.tubalabs.canai.integration.ai.prompts.contract.GoalContract;
import org.tubalabs.canai.integration.ai.prompts.contract.PromptReply;
import org.tubalabs.canai.integration.ai.prompts.contract.ReplyKind;

/** Use the goal text and IDs from this exchange, including during recovery. */
final class ImplementationEvidence {
  private ImplementationEvidence() {
  }

  static List<AiTestDbo> from(Result result, ImplementationRevision revision) {
    if (!(result.reply() instanceof PromptReply.Implementation work)
        || work.goalResults().isEmpty()) {
      return List.of();
    }
    final Map<UUID, String> goals = GoalContract.goals(result.request().message(),
        ReplyKind.IMPLEMENTATION);
    return work.goalResults().stream().map(item -> new AiTestDbo(result.request().ticketId(),
        UUID.randomUUID(), item.goalId(), goals.get(item.goalId()), revision,
        result.request().timestamp(), item.verdict(), item.evidence(), Optional.empty())).toList();
  }
}
