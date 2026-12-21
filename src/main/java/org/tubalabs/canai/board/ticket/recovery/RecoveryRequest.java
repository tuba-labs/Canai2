package org.tubalabs.canai.board.ticket.recovery;

import java.util.UUID;
import lombok.NonNull;
import org.tubalabs.canai.board.ticket.TicketFields;
import org.tubalabs.canai.board.ticket.TicketId;

/** Pin the failure shown to the reviewer, including earlier recovery attempts. */
public record RecoveryRequest(@NonNull TicketId original, long version, @NonNull UUID attempt,
                              int previous) {
  public RecoveryRequest {
    if (version < 1 || previous < 0) {
      throw new IllegalArgumentException("Invalid recovery version.");
    }
  }

  public String reference() {
    return original + "." + version + "." + attempt + "." + previous;
  }

  public static RecoveryRequest parse(String value) {
    final String[] fields = value.split("\\.", -1);
    if (fields.length != 4) {
      throw new IllegalArgumentException("Invalid recovery reference.");
    }
    return new RecoveryRequest(new TicketId(fields[0]), Long.parseLong(fields[1]),
        TicketFields.uuid(fields[2]), Integer.parseInt(fields[3]));
  }
}
