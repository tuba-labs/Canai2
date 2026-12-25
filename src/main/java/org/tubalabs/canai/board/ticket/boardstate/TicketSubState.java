package org.tubalabs.canai.board.ticket.boardstate;

import com.fasterxml.jackson.annotation.JsonCreator;
import com.fasterxml.jackson.annotation.JsonValue;
import java.util.List;
import org.tubalabs.canai.board.ticket.StoredTicketTypes;

/**
 * A named step owned by a board stage.
 */
public sealed interface TicketSubState permits TicketStatus.Running.Step {
  TicketStatus status();

  @JsonValue
  String name();

  @JsonCreator(mode = JsonCreator.Mode.DELEGATING)
  static TicketSubState stored(String name) {
    return StoredTicketTypes.RETIRED.equals(name)
        ? TicketStatus.RUNNING.substate().IMPLEMENTING : valueOf(name);
  }

  static TicketSubState valueOf(String name) {
    final TicketStatus.Running.Substates steps = TicketStatus.RUNNING.substate();
    if (name.equals("FREEZING") || name.equals("FREEZE_FAILED")) {
      return steps.PREPARATION_FAILED;
    }
    return List.of(steps.CODE_HEALTH, steps.DREAMING, steps.YOLO_PLAN, steps.YOLO_EXECUTE,
        steps.MAINTENANCE_PLAN, steps.MAINTENANCE_EXECUTE, steps.MAINTENANCE_VERIFY,
        steps.DESIGNING, steps.IMPLEMENTING,
        steps.MERGING, steps.CANCELING, steps.DONE,
        steps.PREPARING_RELEASE, steps.PREPARATION_FAILED, steps.AWAITING_ACCEPTANCE,
        steps.RELEASING, steps.ARCHIVING, steps.REVERTING)
        .stream()
        .filter(step -> step.name().equals(name)).findFirst()
        .orElseThrow(() -> new IllegalArgumentException("Unknown ticket substate: " + name));
  }
}
