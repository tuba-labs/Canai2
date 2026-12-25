package org.tubalabs.canai.integration.ai.prompts.contract;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.JsonNode;
import java.util.List;

/** A schema-valid replacement must still describe the work that actually ran. */
final class CorrectionEvidence {
  private CorrectionEvidence() {
  }

  static PromptReply validate(ResponseContract contract, String original, String replacement) {
    final String version = contract.version();
    final PromptReply reply = contract.validate(replacement);
    final JsonNode before;
    final JsonNode after;
    try {
      before = ResponseContract.JSON.readTree(original);
      after = ResponseContract.JSON.readTree(replacement);
    } catch (final JsonProcessingException malformed) {
      // Syntax repairs still go through the originating schema and workflow checks.
      return reply;
    }
    final String outcome = before.path("outcome").asText();
    if (List.of("implemented", "no_changes", "designed", "merged", "reverted",
        "needs_input", "failed").contains(outcome) && !outcome.equals(after.path("outcome")
        .asText())) {
      throw changed(version, "outcome");
    }
    for (final String key : List.of("source", "target", "testingCommit")) {
      if (before.path(key).asText().matches("[a-fA-F0-9]{40}([a-fA-F0-9]{24})?")
          && !before.path(key).equals(after.path(key))) {
        throw changed(version, key);
      }
    }
    final JsonNode results = after.path("goalResults");
    int index = 0;
    for (final JsonNode prior : before.path("goalResults")) {
      if (List.of("PASSED", "FAILED", "UNABLE_TO_TEST").contains(prior.path("verdict").asText())
          && !preserved(prior, results)) {
        throw changed(version, "goalResults[" + index + "] evidence");
      }
      index++;
    }
    return reply;
  }

  private static boolean preserved(JsonNode prior, JsonNode results) {
    final boolean known = results.findValues("goalId").contains(prior.path("goalId"));
    for (final JsonNode result : results) {
      if (known && !result.path("goalId").equals(prior.path("goalId"))) {
        continue;
      }
      if (List.of("verdict", "comment", "observed", "expected", "repairs", "manualCheck")
          .stream().allMatch(key -> !prior.path(key).isTextual()
              || prior.path(key).asText().isBlank() || prior.path(key).equals(result.path(key)))) {
        return true;
      }
    }
    return false;
  }

  private static InvalidPromptReplyException changed(String version, String field) {
    final String error = "Correction changed " + field + ".";
    return new InvalidPromptReplyException(error, new ReplyViolation(version,
        "REPLY_VALUE_INVALID", "Preserve the original outcome, commits and test evidence.",
        error), null);
  }
}
