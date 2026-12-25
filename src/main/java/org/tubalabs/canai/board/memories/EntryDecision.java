package org.tubalabs.canai.board.memories;

import java.util.Optional;
import java.util.UUID;
import lombok.NonNull;
import org.tubalabs.canai.board.ticket.TicketId;

/** Only an explicit operation on this proposal can authorize a catalog change. */
public record EntryDecision(@NonNull UUID id, @NonNull Action action, @NonNull String revision,
                            Optional<TicketId> ticket, Optional<UUID> chatExchange,
                            Optional<String> body) {
  public EntryDecision(UUID id, Action action, String revision, Optional<TicketId> ticket,
      Optional<UUID> chatExchange) {
    this(id, action, revision, ticket, chatExchange, Optional.empty());
  }

  public enum Action {
    CREATE, REPLACE, REMOVE, REJECT
  }

  boolean matches(MemorySuggestionDbo suggestion) {
    return suggestion.id().equals(id) && suggestion.proposal() instanceof EntryProposal entry
        && (ticket.isEmpty() || ticket.equals(suggestion.ticket()))
        && (chatExchange.isEmpty() || chatExchange.equals(entry.chatExchange()))
        && (body.isEmpty() || action == Action.CREATE && chatExchange.isPresent()
            && suggestion.newChatProduct())
        && (action == Action.REJECT ? !entry.confirmed()
            : action.name().equalsIgnoreCase(entry.operation())
            && revision.equals(entry.revision()));
  }
}
