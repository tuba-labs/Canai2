package org.tubalabs.canai.app.dream;

import org.tubalabs.canai.board.investigation.DreamSnapshot;
import org.tubalabs.canai.board.knowledge.DreamFinding;
import org.tubalabs.canai.board.knowledge.DreamFinding.Action;

public record DreamInvestigation(DreamRunDbo run, DreamReviewDbo review) {
  private static final int EXCERPT_LENGTH = 32000;

  public DreamSnapshot.Label label() {
    return new DreamSnapshot.Label(run.id(), review.id(), review.finding().summary());
  }

  public DreamSnapshot snapshot() {
    return new DreamSnapshot(label(), evidence());
  }

  private String evidence() {
    final DreamFinding finding = review.finding();
    final String question = finding.action() == Action.REGRESSION
        ? "Does the implementation conflict with the approved requirement?"
        : "Should I accept this proposal or reject it?";
    final String context = """
        Finding: %s
        Review question: %s

        %s · %s
        Testing revision: %s
        Knowledge revision: %s

        Reason: %s

        Source: %s

        Evidence: %s""".formatted(finding.summary(), question,
        finding.kind().label(), finding.action(),
        run.testing(), run.knowledge(), finding.reason(), finding.citation(), finding.evidence());
    final StringBuilder message = new StringBuilder(context);
    finding.target().ifPresent(id -> section(message, "Reviewed entry " + id, review.previous()));
    finding.keep().ifPresent(id -> section(message, "Retain " + id, review.survivor()));
    if (!finding.content().isEmpty()) {
      section(message, "Proposed text · " + finding.category(), finding.content());
    }
    return message.toString().replace("${attachment:", "{attachment:");
  }

  private static void section(StringBuilder message, String heading, String text) {
    message.append("\n\n").append(heading).append("\n");
    // Keep both sides of a large change in the evidence.
    if (text.length() > EXCERPT_LENGTH) {
      final int end = Character.isHighSurrogate(text.charAt(EXCERPT_LENGTH - 1))
          ? EXCERPT_LENGTH - 1 : EXCERPT_LENGTH;
      message.append(text, 0, end).append("\n[Excerpt only]");
    } else {
      message.append(text);
    }
  }
}
