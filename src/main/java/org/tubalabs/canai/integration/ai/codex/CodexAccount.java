package org.tubalabs.canai.integration.ai.codex;

import com.fasterxml.jackson.databind.JsonNode;
import java.util.Locale;
import java.util.Optional;
import org.tubalabs.canai.integration.ai.quota.QuotaAccount;

final class CodexAccount {
  private CodexAccount() {
  }

  static QuotaAccount details(JsonNode account, JsonNode limits, JsonNode fallback) {
    final Optional<String> subscription = plan(account).or(() -> plan(limits))
        .or(() -> plan(fallback));
    final Optional<String> username = text(account, "username").or(() -> text(account, "email"));
    return new QuotaAccount(subscription, username);
  }

  private static Optional<String> plan(JsonNode source) {
    return text(source, "planType").filter(plan -> !plan.equalsIgnoreCase("unknown"))
        .map(plan -> "ChatGPT " + displayName(plan.toLowerCase(Locale.ROOT)));
  }

  private static String displayName(String plan) {
    return switch (plan) {
      case "prolite" -> "Pro 100";
      case "pro" -> "Pro 200";
      case "promax" -> "Pro 500";
      default -> Character.toUpperCase(plan.charAt(0)) + plan.substring(1).replace('_', ' ');
    };
  }

  private static Optional<String> text(JsonNode source, String field) {
    return Optional.ofNullable(source.path(field).textValue()).map(String::strip)
        .filter(value -> !value.isEmpty());
  }
}
