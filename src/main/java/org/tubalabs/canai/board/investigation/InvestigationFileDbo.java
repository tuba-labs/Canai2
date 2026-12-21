package org.tubalabs.canai.board.investigation;

import java.util.UUID;
import lombok.NonNull;

public record InvestigationFileDbo(@NonNull UUID turnId, @NonNull UUID id, @NonNull String name,
                                   @NonNull String mediaType, long size) {
}
