package org.tubalabs.canai.board.ticket.persistence.files;

import java.time.OffsetDateTime;
import lombok.NonNull;

/** Time of the most recent published ticket mutation. */
public record TicketActivityDbo(@NonNull OffsetDateTime lastEdited) {
}
