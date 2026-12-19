package org.tubalabs.canai.board.ticket;

import java.nio.charset.StandardCharsets;
import java.util.UUID;
import lombok.NonNull;

public record TicketDependencyDbo(@NonNull TicketId ticketId, @NonNull UUID id,
                                  @NonNull TicketId prerequisite) implements TicketChild {
  public TicketDependencyDbo(TicketId owner, TicketId prerequisite) {
    this(owner, key(owner, prerequisite), prerequisite);
  }

  public TicketDependencyDbo {
    if (!id.equals(key(ticketId, prerequisite))) {
      throw new IllegalArgumentException("Dependency identity changed.");
    }
  }

  private static UUID key(TicketId owner, TicketId prerequisite) {
    return UUID.nameUUIDFromBytes((owner + "/dependsOn/" + prerequisite)
        .getBytes(StandardCharsets.UTF_8));
  }
}
