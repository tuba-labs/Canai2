package org.tubalabs.canai.board.ticket.prompts;

import java.time.OffsetDateTime;
import java.util.Optional;
import java.util.UUID;
import lombok.Builder;
import lombok.NonNull;
import org.tubalabs.canai.board.ticket.TicketChild;
import org.tubalabs.canai.board.ticket.TicketFields;
import org.tubalabs.canai.board.ticket.TicketId;
import org.tubalabs.canai.integration.ai.EngineChoice;
import org.tubalabs.canai.integration.ai.prompts.PromptType;

@Builder(toBuilder = true)
public record TicketPromptRequestDbo(
    @NonNull TicketId ticketId,
    @NonNull UUID id,
    @NonNull PromptType type,
    @NonNull String message,
    @NonNull EngineChoice requestedEngine,
    @NonNull OffsetDateTime timestamp,
    @NonNull Optional<String> contextRevision) implements TicketChild {

  public TicketPromptRequestDbo {
    TicketFields.engine(requestedEngine);
    contextRevision.ifPresent(TicketPromptRequestDbo::requireRevision);
  }

  /** Only in-flight prompts using the old contracts can obtain testing write access. */
  public boolean usesTestingTools() {
    if (!type.integratesTesting()) {
      return false;
    }
    final String prefix = "## Final reply (";
    final int index = message.indexOf(prefix);
    final int end = index < 0 ? -1 : message.indexOf(')', index);
    if (end < 0) {
      return false;
    }
    return switch (message.substring(index + prefix.length(), end)) {
      case "implementation-v10", "implementation-v11", "implementation-v12", "implementation-v13",
          "implementation-v14", "micro-implementation-v2", "micro-implementation-v3",
          "sequential-v1", "sequential-v2" -> true;
      default -> false;
    };
  }

  static void requireRevision(String revision) {
    if (!revision.matches("[0-9a-f]{40}|[0-9a-f]{64}")) {
      throw new IllegalArgumentException("Expected a full Git object ID for the prompt context.");
    }
  }
}
