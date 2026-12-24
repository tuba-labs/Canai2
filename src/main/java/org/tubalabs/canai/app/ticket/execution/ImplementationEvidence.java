package org.tubalabs.canai.app.ticket.execution;

import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.stream.Collectors;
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

  static boolean current(TicketExecution execution, List<AiTestDbo> tests) {
    final Map<UUID, String> evidence = tests.stream()
        .collect(Collectors.toMap(AiTestDbo::goalId, AiTestDbo::testedGoalText));
    return execution.ticket().aiTests() && evidence.equals(execution.store().goals()
        .list(execution.id(), false).stream()
        .collect(Collectors.toMap(goal -> goal.id(), goal -> goal.text())));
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
