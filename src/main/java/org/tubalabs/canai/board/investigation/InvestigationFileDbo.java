package org.tubalabs.canai.board.investigation;

import com.fasterxml.jackson.annotation.JsonIgnore;
import java.util.Optional;
import java.util.UUID;
import lombok.Builder;
import lombok.NonNull;

@Builder(toBuilder = true)
public record InvestigationFileDbo(@NonNull UUID turnId, @NonNull UUID id, @NonNull String name,
                                   @NonNull String mediaType, long size,
                                   @JsonIgnore Optional<UUID> contribution,
                                   @JsonIgnore Optional<UUID> answerAttempt) {
  public InvestigationFileDbo(UUID turnId, UUID id, String name, String mediaType, long size) {
    this(turnId, id, name, mediaType, size, Optional.empty(), Optional.empty());
  }

  public InvestigationFileDbo {
    contribution = contribution == null ? Optional.empty() : contribution;
    answerAttempt = answerAttempt == null ? Optional.empty() : answerAttempt;
  }
}
