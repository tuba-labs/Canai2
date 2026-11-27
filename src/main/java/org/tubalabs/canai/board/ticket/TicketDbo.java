package org.tubalabs.canai.board.ticket;

import java.time.OffsetDateTime;
import java.util.List;
import java.util.Optional;
import lombok.Builder;
import lombok.NonNull;
import org.tubalabs.canai.board.ticket.attachments.AttachmentDbo;
import org.tubalabs.canai.board.ticket.comments.CommentDbo;
import org.tubalabs.canai.integration.ai.EngineChoice;

@Builder(toBuilder = true)
public record TicketDbo(
    @NonNull String id,
    long version,
    @NonNull String title,
    @NonNull String text,
    @NonNull TicketPriority priority,
    @NonNull TicketStatus status,
    @NonNull List<TicketTestableGoalDbo> testGoals,
    @NonNull Optional<EngineChoice> suggestedDesignEngine,
    @NonNull Optional<EngineChoice> suggestedImplementationEngine,
    @NonNull List<String> categories,
    boolean ready,
    @NonNull OffsetDateTime created,
    @NonNull List<CommentDbo> comments,
    @NonNull List<AttachmentDbo> attachments) {
}
