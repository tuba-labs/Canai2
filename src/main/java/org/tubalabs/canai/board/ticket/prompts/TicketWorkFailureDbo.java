package org.tubalabs.canai.board.ticket.prompts;

import java.util.Locale;
import java.util.UUID;
import lombok.NonNull;
import org.tubalabs.canai.board.ticket.TicketChild;
import org.tubalabs.canai.board.ticket.TicketId;

/** A valid reply that reported a failure or whose repository changes could not be verified. */
public record TicketWorkFailureDbo(@NonNull TicketId ticketId, @NonNull UUID id,
                                   @NonNull String explanation, Kind kind) implements TicketChild {
  public enum Kind {
    AGENT, BUILD_CONFLICT, VERIFICATION, MERGE_RETRIES_EXHAUSTED
  }

  public TicketWorkFailureDbo(TicketId ticketId, UUID id, String explanation) {
    this(ticketId, id, explanation, null);
  }

  public TicketWorkFailureDbo {
    if (kind == null) {
      // Older merge replies recorded the reason and progress as plain text.
      final String reason = explanation.split("\\R\\R", 2)[0].toLowerCase(Locale.ROOT);
      kind = reason.contains("conflict set") && reason.contains("outside")
          && (reason.contains("compil") || reason.contains("build"))
          ? Kind.BUILD_CONFLICT : Kind.AGENT;
    }
  }
}
