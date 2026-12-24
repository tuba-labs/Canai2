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
      return Optional.of(summary + "\nVerify combined changes from refs/canai/base. Report "
          + "completed, skipped and unattempted items separately.");
    }
    return Optional.of(summary + "\nCurrent sequence " + state.sequence()
        + (state.pending().isPresent() ? ". Before editing, reconcile an interrupted checkpoint "
            + "with refresh_testing subtask status (sequence 0, item 0, empty evidence). "
            + "Include the recovered action for item " + state.affected() : "")
        + ". Inspect git log and diff from refs/canai/base. Intermediate checkpoints "
        + run.store().subtasks().checkpoints(state).stream()
            .map(event -> event.item() + " " + event.outcome()).toList());
  }
}
