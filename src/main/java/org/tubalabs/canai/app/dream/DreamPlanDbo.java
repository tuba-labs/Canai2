package org.tubalabs.canai.app.dream;

import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import org.tubalabs.canai.board.ticket.TicketId;

/** Local authorization and immutable evidence bounds for one ticket, including retries. */
record DreamPlanDbo(TicketId ticket, UUID run, Instant at, String testing, String history,
                    String knowledge, boolean autoApprove, Optional<DeepDreamDbo> discovery,
                    Map<String, List<String>> alternateNames, Optional<DreamTaskDbo> task) {
  DreamPlanDbo {
    alternateNames = alternateNames == null ? Map.of() : Map.copyOf(alternateNames);
  }
}
