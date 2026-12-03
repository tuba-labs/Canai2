package org.tubalabs.canai.board.ticket;

import java.util.Optional;
import lombok.Builder;
import lombok.NonNull;
import org.tubalabs.canai.integration.ai.EngineChoice;

/** Core properties for the initial version of a ticket. */
@Builder(toBuilder = true)
public record TicketDraft(
    @NonNull String title,
    @NonNull String text,
    @NonNull TicketPriority priority,
    boolean ready,
    @NonNull EngineChoice designEngine,
    @NonNull EngineChoice implementationEngine,
    @NonNull String branchSuffix,
    Optional<TicketId> candidateId) {

  public TicketDraft {
    candidateId = candidateId == null ? Optional.empty() : candidateId;
  }

  public TicketDraft(String title, String text, TicketPriority priority, boolean ready,
      EngineChoice designEngine, EngineChoice implementationEngine, String branchSuffix) {
    this(title, text, priority, ready, designEngine, implementationEngine, branchSuffix,
        Optional.empty());
  }

  public TicketDraft(String title, String text, TicketPriority priority, boolean ready,
      EngineChoice designEngine, EngineChoice implementationEngine) {
    this(title, text, priority, ready, designEngine, implementationEngine, "");
  }
}
