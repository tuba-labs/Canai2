package org.tubalabs.canai.board.ticket.work;

import java.util.UUID;
import lombok.NonNull;

/** The write-once implementation reply and the revision published for that reply. */
public record ImplementationRevision(@NonNull UUID exchange, @NonNull String source) {
}
