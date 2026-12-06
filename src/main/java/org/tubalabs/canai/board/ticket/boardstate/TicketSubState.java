package org.tubalabs.canai.board.ticket.boardstate;

import com.fasterxml.jackson.annotation.JsonCreator;
import com.fasterxml.jackson.annotation.JsonValue;
import java.util.List;

/**
 * A named step owned by a board stage.
 */
public sealed interface TicketSubState permits TicketStatus.Running.Step {
  TicketStatus status();

  @JsonValue
  String name();

  @JsonCreator(mode = JsonCreator.Mode.DELEGATING)
  static TicketSubState valueOf(String name) {
    final TicketStatus.Running.Substates steps = TicketStatus.RUNNING.substate();
    return List.of(steps.DESIGNING, steps.IMPLEMENTING, steps.MERGING, steps.CANCELING, steps.DONE)
        .stream()
        .filter(step -> step.name().equals(name)).findFirst()
        .orElseThrow(() -> new IllegalArgumentException("Unknown ticket substate: " + name));
  }
}
