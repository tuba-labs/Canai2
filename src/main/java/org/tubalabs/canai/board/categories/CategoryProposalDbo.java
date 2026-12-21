package org.tubalabs.canai.board.categories;

import java.util.UUID;
import lombok.Builder;
import lombok.NonNull;

@Builder(toBuilder = true)
public record CategoryProposalDbo(@NonNull UUID id, @NonNull String recommended,
                                  @NonNull String other, @NonNull String reason,
                                  @NonNull String evidence, @NonNull String revision,
                                  boolean rejected) {
}
