package org.tubalabs.canai.board.ticket.work;

import java.nio.charset.StandardCharsets;
import java.util.UUID;
import lombok.NonNull;
import org.tubalabs.canai.board.ticket.TicketChild;
import org.tubalabs.canai.board.ticket.TicketId;
import org.tubalabs.canai.integration.git.MergeRefs;

public record ReleaseMemberDbo(@NonNull TicketId ticketId, @NonNull UUID id,
                               @NonNull TicketId included, int iteration, String commit)
    implements TicketChild {
  public ReleaseMemberDbo {
    if (!id.equals(key(ticketId, included)) || !MergeRefs.validCommit(commit) || iteration < 1
        || ticketId.equals(included)) {
      throw new IllegalArgumentException("Invalid release member.");
    }
  }

  public static UUID key(TicketId release, TicketId included) {
    return UUID.nameUUIDFromBytes(("release:" + release.value() + ":" + included.value())
        .getBytes(StandardCharsets.UTF_8));
  }
}
