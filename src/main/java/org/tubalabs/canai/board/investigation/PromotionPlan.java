package org.tubalabs.canai.board.investigation;

import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.function.IntFunction;
import java.util.stream.Collectors;
import org.tubalabs.canai.board.investigation.Conversation.Turn;
import org.tubalabs.canai.board.investigation.InvestigationPromotion.Review;
import org.tubalabs.canai.board.investigation.InvestigationPromotion.Selection;
import org.tubalabs.canai.board.ticket.TicketId;
import org.tubalabs.canai.integration.ai.prompts.contract.PromptReply.Proposal;

/** Earlier proposal numbers are already a dependency order. Stop at published receipts. */
public final class PromotionPlan {
  private final Turn turn;
  private final Set<Integer> published;
  private final IntFunction<Selection> suggestion;

  public PromotionPlan(Turn turn, IntFunction<Selection> suggestion) {
    this.turn = turn;
    this.suggestion = suggestion;
    published = turn.promotions().stream().filter(PromotionDbo::published)
        .map(PromotionDbo::number).collect(Collectors.toSet());
  }

  public static Selection suggested(Turn turn, int number, boolean ready, boolean skipDesign,
      boolean aiTests, List<Integer> dependsOn) {
    return suggested(turn, number, ready, skipDesign, aiTests, dependsOn,
        turn.proposal(number).dependsOnTicketIds());
  }

  public static Selection suggested(Turn turn, int number, boolean ready, boolean skipDesign,
      boolean aiTests, List<Integer> dependsOn, List<TicketId> existing) {
    final Proposal draft = turn.proposal(number);
    return new Selection(number, draft.title(), draft.text(), draft.proposedTestableGoals(),
        draft.categories(), Set.copyOf(draft.attachmentIds()), dependsOn, ready, skipDesign,
        aiTests, null, existing);
  }

  List<Review> expand(List<? extends Review> selected) {
    final Map<Integer, Review> plan = new TreeMap<>();
    for (final Review review : selected) {
      turn.proposal(review.number());
      if (plan.put(review.number(), review) != null) {
        throw new IllegalArgumentException("Check duplicate proposal numbers.");
      }
    }
    for (final Review review : selected) {
      include(plan, review.number(), review.selection().dependsOn());
    }
    return List.copyOf(plan.values());
  }

  public List<Selection> prerequisites(int owner, List<Integer> numbers) {
    final Map<Integer, Review> plan = new TreeMap<>();
    include(plan, owner, numbers);
    return plan.values().stream().map(Review::selection).toList();
  }

  private void include(Map<Integer, Review> plan, int owner, List<Integer> numbers) {
    if (published.contains(owner)) {
      return;
    }
    final Set<Integer> unique = new HashSet<>();
    for (final int number : numbers) {
      if (number <= 0 || number >= owner || !unique.add(number)) {
        throw new IllegalArgumentException("Choose distinct earlier prerequisites.");
      }
      if (!published.contains(number) && !plan.containsKey(number)) {
        turn.proposal(number);
        final Selection edit = suggestion.apply(number);
        plan.put(number, edit);
        include(plan, number, edit.dependsOn());
      }
    }
  }
}
