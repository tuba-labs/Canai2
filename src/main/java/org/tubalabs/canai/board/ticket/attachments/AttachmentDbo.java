package org.tubalabs.canai.board.ticket.attachments;

import lombok.NonNull;

public record AttachmentDbo(
    @NonNull String ticketId,
    @NonNull String userId,
    @NonNull String fileName,
    @NonNull String mimeType,
    long size,
    @NonNull String fileRef) {
}
