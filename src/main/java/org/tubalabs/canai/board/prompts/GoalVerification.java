package org.tubalabs.canai.board.prompts;

import java.io.IOException;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import org.tubalabs.canai.board.ticket.TicketId;
import org.tubalabs.canai.board.ticket.TicketMetadata;
import org.tubalabs.canai.board.ticket.persistence.TicketGitRepoStorage;
import org.tubalabs.canai.board.ticket.testablegoal.AiReviewDbo;
import org.tubalabs.canai.board.ticket.testablegoal.AiTestDbo;
import org.tubalabs.canai.integration.ai.prompts.PromptInput;
import org.tubalabs.canai.integration.ai.prompts.PromptType;
import org.tubalabs.canai.integration.ai.prompts.contract.ReplyKind;
import org.tubalabs.canai.integration.ai.prompts.template.PromptFragments;

record GoalVerification(Map<UUID, String> goals, String revision) {
  static Optional<GoalVerification> read(TicketGitRepoStorage store, PromptInput input,
      ReplyKind kind, PromptFragments fragments) throws IOException {
    if (!(input instanceof PromptInput.Saved saved)
        || kind != ReplyKind.IMPLEMENTATION && kind != ReplyKind.MERGE) {
      return Optional.empty();
    }
    final TicketId id = saved.id();
    final TicketMetadata ticket = store.metadata(id);
    if (!ticket.aiTests()) {
      return Optional.empty();
    }
    final Map<UUID, String> goals = new LinkedHashMap<>();
    if (kind == ReplyKind.MERGE) {
      store.aiTests().current(ticket).forEach(item -> goals.put(item.goalId(),
          item.testedGoalText() + "\n" + item.verdict().label() + "\n" + item.comment()));
      return goals.isEmpty() ? Optional.empty()
          : Optional.of(new GoalVerification(goals, ""));
    }
    store.goals().list(id, false).forEach(goal -> goals.put(goal.id(), goal.text()));
    final Optional<AiReviewDbo> review = store.aiTests().revisionRequest(id);
    final String revision = review.isPresent() ? revision(store, review.get(),
        fragments.lines(PromptType.AI_REVISION)) : "";
    return Optional.of(new GoalVerification(goals, revision));
  }

  private static String revision(TicketGitRepoStorage store, AiReviewDbo review,
      String guidance) {
    final StringBuilder text = new StringBuilder("\n\n").append(guidance).append("\n")
        .append("Reviewed source ").append(review.source())
        .append("\nAdditional instructions\n").append(review.comment())
        .append("\nCurrent description\n").append(store.description(review.ticketId()));
    for (final AiTestDbo test : store.aiTests().history(review.ticketId())) {
      if (test.implementation().exchange().equals(review.id())
          && test.verdict() == AiTestDbo.Verdict.FAILED) {
        text.append("\nPrevious failure\n").append(test.testedGoalText())
            .append("\n").append(test.comment());
      }
    }
    return text.toString();
  }
}
