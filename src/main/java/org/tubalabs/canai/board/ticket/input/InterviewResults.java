package org.tubalabs.canai.board.ticket.input;

import java.math.BigInteger;

/** Final decisions in a round. Only explicit recommendations contribute to the rates. */
public record InterviewResults(long agreed, long disagreed, long skipped, long alternatives) {
  public static final InterviewResults EMPTY = new InterviewResults(0, 0, 0, 0);

  public long comparable() {
    return agreed + disagreed;
  }

  public InterviewResults plus(InterviewResults other) {
    return new InterviewResults(agreed + other.agreed, disagreed + other.disagreed,
        skipped + other.skipped, alternatives + other.alternatives);
  }

  public InterviewResults recordAnswer(InputQuestion question, String answer, boolean skip) {
    if (skip) {
      return new InterviewResults(agreed, disagreed, skipped + 1, alternatives);
    }
    if (answer.isBlank() || question.recommendation() == null) {
      return this;
    }
    if (question.otherAnswer().filter(answer::equals).isPresent()) {
      return new InterviewResults(agreed, disagreed, skipped, alternatives + 1);
    }
    final String expected = question.recommendation();
    final boolean same = switch (question.type()) {
      case INTEGER -> new BigInteger(answer).equals(new BigInteger(expected));
      case RGB -> expected.equalsIgnoreCase(answer);
      case TEXT -> expected.equals(answer.replace("\r\n", "\n").replace('\r', '\n'));
      default -> expected.equals(answer);
    };
    return same ? new InterviewResults(agreed + 1, disagreed, skipped, alternatives)
        : new InterviewResults(agreed, disagreed + 1, skipped, alternatives);
  }
}
