package org.tubalabs.canai.board.ticket.subtask;

/** Progress through the ordered list, independent of the current attempt's estimate. */
public record SubtaskSummary(int processed, int total, boolean finished, String label) {
  public SubtaskSummary(SubtaskProgressDbo state) {
    this(state.completed() + state.skipped(), state.total(), state.finished(), state.label());
  }
}
