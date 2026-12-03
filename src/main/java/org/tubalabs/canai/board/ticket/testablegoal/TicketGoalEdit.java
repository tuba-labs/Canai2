package org.tubalabs.canai.board.ticket.testablegoal;

import java.util.Optional;
import java.util.UUID;

public record TicketGoalEdit(Optional<UUID> id, String text) {
}
