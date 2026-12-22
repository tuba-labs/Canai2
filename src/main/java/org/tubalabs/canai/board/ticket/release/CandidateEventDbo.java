package org.tubalabs.canai.board.ticket.release;

import java.time.Instant;
import java.util.Optional;
import java.util.UUID;
import org.tubalabs.canai.board.ticket.TicketChild;
import org.tubalabs.canai.board.ticket.TicketId;

/** A human decision, agent attempt or evidence for one goal on a pinned revision. */
public record CandidateEventDbo(TicketId ticketId, UUID id, long sequence, Instant at,
                                String revision, Optional<TicketId> member, Optional<UUID> goal,
                                Kind kind, String comment, String testedGoalText)
    implements TicketChild {
  public enum Kind {
    PASS, FAIL, BLOCKED, ACCEPT_AI, AI_PASS, AI_FAIL, UNABLE_TO_TEST, RUN, INTERRUPTED,
    APPROVE, REJECT
  }

  public boolean decision() {
    return kind == Kind.APPROVE || kind == Kind.REJECT;
  }

  public boolean ai() {
    return kind == Kind.AI_PASS || kind == Kind.AI_FAIL || kind == Kind.UNABLE_TO_TEST;
  }
}
