package org.tubalabs.canai.app.dream;

import java.time.Instant;
import java.util.Optional;
import java.util.UUID;
import org.tubalabs.canai.board.ticket.TicketId;

/** Local authorization and immutable evidence bounds for one ticket, including retries. */
record DreamPlanDbo(TicketId ticket, UUID run, Instant at, String testing, String history,
                    String knowledge, boolean autoApprove, Optional<DeepDreamDbo> discovery) {
}
