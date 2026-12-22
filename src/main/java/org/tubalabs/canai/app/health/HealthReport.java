package org.tubalabs.canai.app.health;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;
import org.tubalabs.canai.board.ticket.health.CodeHealthDbo;
import org.tubalabs.canai.board.ticket.health.HealthCheck;
import org.tubalabs.canai.integration.ai.prompts.contract.PromptReply.Health;
import org.tubalabs.canai.integration.ai.prompts.contract.PromptReply.Health.Finding;

public record HealthReport(CodeHealthDbo state, List<Health> batches) {
  public static String heading(CodeHealthDbo state) {
    return "## Code health · " + state.phase() + " · " + state.progress();
  }

  public List<String> findings() {
    final Map<String, List<Finding>> groups = new LinkedHashMap<>();
    batches.stream().flatMap(batch -> batch.findings().stream()).distinct()
        .forEach(item -> groups.computeIfAbsent(item.key(), key -> new ArrayList<>()).add(item));
    final List<String> findings = new ArrayList<>();
    groups.forEach((key, group) -> findings.add("### F" + (findings.size() + 1) + " · " + key
        + "\n\n" + group.stream().map(HealthReport::detail).collect(Collectors.joining("\n\n"))));
    return findings;
  }

  private static String detail(Finding item) {
    final HealthCheck check = HealthCheck.valueOf(item.check());
    final String warning = check.group().equals("Business correctness")
        ? "Possible regression · " : "";
    return warning + check.label() + " · Severity " + item.severity()
        + " · Confidence " + item.confidence() + "\n\nFiles and references · " + item.references()
        + "\n\nEvidence · " + item.evidence() + "\n\nImpact · " + item.impact()
        + "\n\nSuggested correction · " + item.correction()
        + "\n\nTrade-offs · " + item.tradeoffs();
  }

  public String description() {
    final HealthPlan plan = new HealthPlan(state, batches);
    final List<String> findings = findings();
    final StringBuilder text = new StringBuilder(heading(state))
        .append("\n\nTesting revision `").append(state.testing()).append("`. ")
        .append("Each investigation invocation uses one run. When paused, use Continue review ")
        .append("in Board settings → Dreaming, or wait for the next enabled Code health window. ")
        .append("Knowledge must be enabled. Only explicit Yes answers authorize fixes.")
        .append("\n\n## Findings\n\n").append(findings.isEmpty()
            ? (plan.total() > 0 && batches.size() == plan.total()
                ? "No findings." : "No findings yet.") : String.join("\n\n", findings))
        .append("\n\n## Coverage\n");
    if (batches.isEmpty()) {
      plan.checks().forEach(check -> text.append("\n- Pending · ").append(check.label()));
    }
    for (int i = 1; i < plan.total(); i++) {
      text.append("\n\n**").append(plan.area(i)).append("**\n");
      for (final HealthCheck check : plan.assigned(i)) {
        final String result = i >= batches.size() ? "Pending"
            : coverage(batches.get(i), check);
        text.append("\n- ").append(check.label()).append(" · ").append(result);
      }
    }
    return text.toString();
  }

  private static String coverage(Health batch, HealthCheck check) {
    return switch (batch.coverage().get(check.name())) {
      case "CLEAR" -> "Reviewed without findings";
      case "FINDINGS" -> "Findings";
      case "INAPPLICABLE" -> "Inapplicable";
      default -> "Insufficient evidence";
    };
  }
}
