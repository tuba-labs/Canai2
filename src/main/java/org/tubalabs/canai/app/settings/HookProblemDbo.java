package org.tubalabs.canai.app.settings;

import java.time.Instant;
import org.tubalabs.canai.board.hooks.TicketHook;
import org.tubalabs.canai.board.ticket.TicketId;

public record HookProblemDbo(TicketId ticketId, TicketHook hook, long version, long timestamp,
                             String reason) {
  public Instant occurred() {
    return Instant.ofEpochMilli(timestamp);
  }

  public String logName() {
    return version + "-" + hook.name() + ".log";
  }
}
