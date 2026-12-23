package org.tubalabs.canai.board.ticket.diagnostic;

import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import org.tubalabs.canai.board.ticket.prompts.TicketDiagnosticDbo;

/** Board files can be edited outside Canai. Export only known labels and typed evidence. */
final class DiagnosticEvidence {
  private static final Set<String> CODES = Set.of("CHECKOUT_FAILED", "MERGE_PREPARATION_FAILED",
      "IMPLEMENTATION_FAILED", "VERIFICATION_FAILED", "PUBLICATION_FAILED", "HARNESS_UNAVAILABLE",
      "HARNESS_START_FAILED", "HARNESS_EXECUTION_FAILED", "HARNESS_TIMEOUT", "HARNESS_EXIT_FAILED",
      "BUILD_CONFLICT", "AGENT_FAILED", "CLEANUP_FAILED", "CLEANUP_SCOPE_UNSAFE",
      "REPLY_MISSING", "REPLY_JSON_INVALID", "REPLY_VALUE_INVALID", "REPLY_SCHEMA_INVALID",
      "KNOWLEDGE_CONFLICT", "REPORT_IMAGE_INVALID");

  private DiagnosticEvidence() {
  }

  static List<String> describe(TicketDiagnosticDbo diagnostic) {
    final List<String> lines = new ArrayList<>();
    final String code = diagnostic.code();
    if (CODES.contains(code) || RepositoryDiagnosis.condition(code).isPresent()) {
      lines.add(diagnostic.origin() + " · " + code);
    }
    diagnostic.contract().filter(value -> value.matches(
        "(implementation-v([1-9]|10)|micro-implementation-v[123]|merge-v[12]"
            + "|(design|cancel|revert|release-candidate)-v1)"))
        .ifPresent(value -> lines.add("Response format · " + value));
    if (diagnostic.observed().matches("JSON parsing failed at line \\d{1,9}, column \\d{1,9}\\."
        + "|Harness exited with status -?\\d{1,10}\\.|The harness timed out after \\d{1,12} ms\\."
        + "|Git exited with status -?\\d{1,10}")) {
      lines.add(diagnostic.observed());
    }
    diagnostic.sourceRevision().ifPresent(value -> lines.add("Source commit · " + value));
    diagnostic.targetRevision().ifPresent(value -> lines.add("Target commit · " + value));
    diagnostic.resultRevision().ifPresent(value -> lines.add("Result commit · " + value));
    diagnostic.expectedRevision().ifPresent(value -> lines.add("Expected commit · " + value));
    diagnostic.observedRevision().ifPresent(value -> lines.add("Observed commit · " + value));
    return List.copyOf(lines);
  }
}
