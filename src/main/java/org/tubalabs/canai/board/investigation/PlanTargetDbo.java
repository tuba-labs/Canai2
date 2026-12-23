package org.tubalabs.canai.board.investigation;

import java.util.UUID;
import org.tubalabs.canai.board.ticket.TicketId;
import org.tubalabs.canai.board.ticket.TicketPriority;

public record PlanTargetDbo(UUID plan, TicketId id, long version, String childrenRevision,
                            String title, TicketPriority priority) {
}
