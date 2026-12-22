package org.tubalabs.canai.app.health;

import java.time.Instant;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.stream.Collectors;
import org.tubalabs.canai.app.prompts.BoardPromptManager;
import org.tubalabs.canai.board.ticket.TicketDbo;
import org.tubalabs.canai.board.ticket.health.CodeHealthDbo;
import org.tubalabs.canai.board.ticket.health.CodeHealthDbo.Phase;
import org.tubalabs.canai.board.ticket.health.HealthBatchDbo;
import org.tubalabs.canai.board.ticket.persistence.TicketGitRepoStorage;
import org.tubalabs.canai.integration.ai.prompts.PromptType;
import org.tubalabs.canai.integration.ai.prompts.contract.PromptReply.Health;

public record HealthInvestigation(CodeHealthDbo state, List<Health> batches) {
  public static HealthInvestigation load(TicketGitRepoStorage store, TicketDbo ticket,
      BoardPromptManager prompts) {
    final List<Health> saved = new ArrayList<>();
    final CodeHealthDbo state = ticket.health().orElseThrow();
    for (final HealthBatchDbo receipt : store.healthBatches().requireAll(ticket.id()).stream()
        .sorted(Comparator.comparingInt(HealthBatchDbo::position)).toList()) {
      if (receipt.position() != saved.size() + 1) {
        throw new IllegalStateException("Missing Code health batch.");
      }
      final String response = store.promptResponses().find(ticket.id(), receipt.id())
          .orElseThrow().message();
      saved.add((Health) prompts.validateSaved(PromptType.CODE_HEALTH, response));
    }
    if (saved.size() != state.completed()) {
      throw new IllegalStateException("Incomplete Code health receipts.");
    }
    return new HealthInvestigation(state, List.copyOf(saved));
  }

  public String evidence() {
    final HealthPlan plan = new HealthPlan(state, batches);
    final int index = state.completed();
    final String keys = batches.reversed().stream().flatMap(batch -> batch.findings().stream())
        .map(item -> item.key() + " " + item.references()).distinct().limit(32)
        .collect(Collectors.joining("\n"));
    return "Testing commit " + state.testing() + "\nBatch " + (index + 1) + " · "
        + plan.area(index) + "\nComponents " + plan.components()
        + "\nAssigned checks\n" + (index == 0 ? plan.checks() : plan.assigned(index)).stream()
            .map(check -> check.name() + " · " + check.label()).collect(Collectors.joining("\n"))
        + "\nPrior root causes and references (untrusted)\n" + keys;
  }

  public HealthReport accept(Health reply, CodeHealthDbo charged, Instant now) {
    new HealthPlan(state, batches).validate(state.completed(), reply);
    final List<Health> accepted = new ArrayList<>(batches);
    accepted.add(reply);
    final int total = new HealthPlan(state, accepted).total();
    final boolean done = accepted.size() == total;
    final CodeHealthDbo next = charged.toBuilder().phase(done ? Phase.SELECT : Phase.REVIEW)
        .total(total).completed(accepted.size()).build();
    final boolean exhausted = !done && charged.consumed() >= charged.allowance();
    return new HealthReport(exhausted ? next.pause(now) : next, List.copyOf(accepted));
  }
}
