package org.tubalabs.canai.app.ticket.execution;

import java.time.Instant;
import java.util.UUID;
import lombok.NonNull;
import org.tubalabs.canai.board.ticket.Maintenance.Scope;
import org.tubalabs.canai.board.ticket.TicketId;

record MaintenancePermitDbo(@NonNull TicketId ticketId, @NonNull UUID plan, @NonNull UUID round,
                            @NonNull UUID question, @NonNull Scope scope, @NonNull String target,
                            @NonNull String fingerprint, @NonNull Instant expires,
                            @NonNull String binding) {
}
