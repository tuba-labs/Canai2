package org.tubalabs.canai.board.ticket.comments;

import java.time.OffsetDateTime;
import lombok.NonNull;

public record CommentDbo(
    @NonNull String ticketId,
    @NonNull String userId,
    @NonNull String content,
    @NonNull OffsetDateTime created) {
}
