package org.tubalabs.canai.app.health;

import java.util.List;
import java.util.Set;
import java.util.stream.Collectors;
import org.tubalabs.canai.board.ticket.health.CodeHealthDbo;
import org.tubalabs.canai.board.ticket.health.HealthCheck;
import org.tubalabs.canai.integration.ai.prompts.contract.PromptReply.Health;
import org.tubalabs.canai.integration.ai.prompts.contract.PromptReply.Health.Finding;

record HealthPlan(List<String> components, List<HealthCheck> checks) {
  private static final int SIZE = 6;

  HealthPlan(CodeHealthDbo state, List<Health> batches) {
    this(batches.isEmpty() ? List.of() : batches.getFirst().components(),
        state.checks().stream().sorted().toList());
  }

  int total() {
    return components.isEmpty() ? 0 : 1 + (components.size() + 1) * groups();
  }

  private int groups() {
    return Math.ceilDiv(checks.size(), SIZE);
  }

  String area(int position) {
    if (position == 0) {
      return "Discovery";
    }
    final int index = (position - 1) / groups();
    return index == components.size() ? "Cross-component review" : components.get(index);
  }

  List<HealthCheck> assigned(int position) {
    if (position == 0) {
      return List.of();
    }
    final int start = (position - 1) % groups() * SIZE;
    return checks.subList(start, Math.min(start + SIZE, checks.size()));
  }

  void validate(int position, Health reply) {
    final Set<String> expected = assigned(position).stream().map(Enum::name)
        .collect(Collectors.toSet());
    final Set<String> found = reply.findings().stream().map(Finding::check)
        .collect(Collectors.toSet());
    if ((position == 0) == reply.components().isEmpty()
        || !expected.equals(reply.coverage().keySet()) || !expected.containsAll(found)
        || expected.stream().anyMatch(check ->
            found.contains(check) != reply.coverage().get(check).equals("FINDINGS"))) {
      throw new IllegalArgumentException("Return components or exact batch coverage.");
    }
  }
}
