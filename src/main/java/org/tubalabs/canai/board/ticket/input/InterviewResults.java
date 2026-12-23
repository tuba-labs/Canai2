package org.tubalabs.canai.board.ticket.input;

/** Recorded final decisions from one interview round. */
public record InterviewResults(long agreed, long disagreed, long skipped, long alternatives) {
  public static final InterviewResults EMPTY = new InterviewResults(0, 0, 0, 0);

  public long comparable() {
    return agreed + disagreed;
  }

  public InterviewResults plus(InterviewResults other) {
    return new InterviewResults(agreed + other.agreed, disagreed + other.disagreed,
        skipped + other.skipped, alternatives + other.alternatives);
  }
}
