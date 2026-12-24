package org.tubalabs.canai.app.ticket.execution;

import java.util.Optional;
import org.tubalabs.canai.board.ticket.TicketType;
import org.tubalabs.canai.board.ticket.subtask.SubtaskProgressDbo;

final class SubtaskInstructions {
  private SubtaskInstructions() {
  }

  static Optional<String> design(TicketExecution run, TicketType type, Optional<String> previous) {
    if (type != TicketType.SEQUENTIAL) {
      return previous;
    }
    final SubtaskProgressDbo state = run.store().subtasks().progress(run.id());
    return Optional.of(previous.orElse("") + "\nThe ordered list is already registered. "
        + "Plan the shared work and per-item checks. Do not ask about recovery policy. "
        + "The worker handles each entry in order and verifies the combined result once. "
        + state.label());
  }

  static Optional<String> progress(TicketExecution run, TicketType type,
      Optional<String> previous) {
    if (type != TicketType.SEQUENTIAL) {
      return previous;
    }
    final SubtaskProgressDbo state = run.store().subtasks().progress(run.id());
    final String summary = previous.orElse("") + "\n" + state.label()
        + "\nLast checked changes: " + state.summary();
    if (state.finished()) {
      return Optional.of(summary + "\nVerify the combined result. Report "
          + "completed, skipped and unattempted items separately.");
    }
    final String focus = state.pending().isPresent()
        ? "Finish the interrupted " + (state.affected() == state.item() ? "complete" : "correct")
            + " action for item " + state.affected() + " using the saved evidence " + state.checks()
        : "Current item " + state.item() + " — " + state.current();
    return Optional.of(summary + "\nCurrent sequence " + state.sequence() + ". " + focus);
  }
}
