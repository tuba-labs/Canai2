package org.tubalabs.canai.board.investigation;

import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

/** Frozen first-message evidence and the separate authority to read prior discussions. */
public record FirstContext(String text, Set<UUID> investigations, List<String> categories,
                           String knowledgeRevision, Optional<UUID> proposal) {
  public FirstContext {
    investigations = Set.copyOf(investigations);
    categories = List.copyOf(categories);
  }
}
