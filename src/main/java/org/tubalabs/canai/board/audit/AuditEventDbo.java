package org.tubalabs.canai.board.audit;

import java.time.OffsetDateTime;
import java.util.Optional;
import java.util.UUID;
import lombok.Builder;
import lombok.NonNull;
import org.tubalabs.canai.board.ticket.TicketId;

@Builder(toBuilder = true)
public record AuditEventDbo(
    @NonNull UUID id,
    @NonNull String userId,
    @NonNull OffsetDateTime timestamp,
    /**
     * For example ticket
     */
    @NonNull String domain,
    /**
     * For example created
     */
    @NonNull String domainType,
    @NonNull String triggerOrUser,
    @NonNull String description,
    @NonNull Optional<String> param1,
    @NonNull Optional<String> param2,
    @NonNull Optional<String> param3,
    @NonNull Optional<String> param4,
    @NonNull Optional<String> param5) {
}
