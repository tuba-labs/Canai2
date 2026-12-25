package org.tubalabs.canai.board.ticket.diagnostic;

import java.util.Arrays;
import java.util.Optional;
import java.util.Set;
import java.util.stream.Collectors;
import org.tubalabs.canai.board.ticket.prompts.TicketDiagnosticDbo;

/** Translate only known fields and rules from ReplyViolation, never the supplied values. */
final class ReplyRequirements {
  private static final Set<String> TEXT = Set.of("summary", "designDocument", "reason", "progress",
      "sourceCommit", "targetCommit");
  private static final Set<String> LIST = Set.of("questions", "commits", "revertedCommits",
      "proposedProductKnowledge", "lessons", "proposedMemories", "proposedTestableGoals");
  private static final Set<String> CHOICE = Set.of("outcome", "localBranch", "remoteBranch");
  private static final Set<String> OUTCOMES = Set.of("designed", "implemented", "merged",
      "build_conflict", "reverted", "released", "canceled", "needs_input", "failed");

  private ReplyRequirements() {
  }

  static String explain(TicketDiagnosticDbo diagnostic) {
    return switch (diagnostic.code()) {
      case "REPLY_MISSING" -> "The AI returned an empty reply. One JSON object is required.";
      case "REPLY_JSON_INVALID" -> "The reply must be one valid JSON object with no duplicate"
          + " keys or surrounding text.";
      case "REPLY_VALUE_INVALID" -> "A value in the reply was invalid for the selected outcome.";
      case "REPORT_IMAGE_INVALID" -> "A screenshot was missing, unsafe or invalid. Use a PNG"
          + " or JPEG from this run's report directory.";
      case "KNOWLEDGE_CONFLICT" -> "The proposed knowledge changes conflict with current entries"
          + " or earlier review decisions.";
      case "REPLY_SCHEMA_INVALID" -> schema(diagnostic);
      default -> "The reply did not meet the required response format.";
    };
  }

  private static String schema(TicketDiagnosticDbo diagnostic) {
    final String observed = diagnostic.observed();
    if (observed.startsWith("Correction needs clarification.")) {
      return "Inspect the reply for the question and enter instructions to clarify it.";
    }
    if (observed.equals("Missing outcome.") || observed.equals("Unrecognized outcome.")) {
      final String choices = Arrays.stream(diagnostic.expected().split("[^a-z_]+"))
          .filter(OUTCOMES::contains).distinct().collect(Collectors.joining(", "));
      return observed + (choices.isEmpty() ? "" : " Allowed outcomes are " + choices + ".");
    }
    if (observed.startsWith("Expected an object, received ")) {
      return "Canai expected a single JSON object containing an outcome.";
    }
    final String problems = Arrays.stream(observed.split(", "))
        .flatMap(issue -> problem(issue).stream()).distinct().limit(3)
        .collect(Collectors.joining(" "));
    return problems.isEmpty() ? "The fields in the reply did not match the required format."
        : problems;
  }

  private static Optional<String> problem(String issue) {
    if (issue.equals("Unexpected field")) {
      return Optional.of("The reply included an extra field.");
    }
    final boolean missing = issue.startsWith("Missing ");
    final String field = missing ? issue.substring(8) : issue.split(" failed ", 2)[0];
    if (!TEXT.contains(field) && !LIST.contains(field) && !CHOICE.contains(field)
        && !field.equals("report")) {
      return Optional.empty();
    }
    if (missing) {
      return Optional.of("The required field “" + field + "” was missing.");
    }
    final String requirement = switch (field) {
      case "report" -> "must include 2 to 4 paragraphs and up to 4 images with alt text";
      case "localBranch", "remoteBranch" -> "must be deleted or absent";
      case "sourceCommit", "targetCommit" -> "must be a full commit ID";
      case "questions" -> "must list at least one question without blanks or duplicates";
      case "commits", "revertedCommits" -> "must list full commit IDs without duplicates";
      case "progress" -> "must be text";
      default -> LIST.contains(field) ? "must be a list of valid, distinct entries"
          : TEXT.contains(field) ? "must be nonblank text" : "must be an allowed choice";
    };
    return Optional.of("The field “" + field + "” " + requirement + ".");
  }
}
