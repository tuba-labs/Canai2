package org.tubalabs.canai.board.ticket.evidence;

import java.time.OffsetDateTime;
import java.util.List;
import java.util.Optional;
import org.tubalabs.canai.board.ticket.TicketId;
import org.tubalabs.canai.board.ticket.TicketMetadata;
import org.tubalabs.canai.board.ticket.TicketType;
import org.tubalabs.canai.board.ticket.boardstate.TicketStatus;
import org.tubalabs.canai.board.ticket.boardstate.TicketSubState;
import org.tubalabs.canai.board.ticket.memory.TicketMemoryCategoryDbo;
import org.tubalabs.canai.board.ticket.persistence.TicketGitRepoStorage;

public record TicketSummary(TicketId id, String title, TicketType type, TicketStatus status,
                            Optional<TicketSubState> substate, List<String> categories,
                            Optional<OffsetDateTime> completed, Closure closure) {
  public enum Closure {
    ACTIVE, COMPLETED, REVERTED, CANCELED, ARCHIVED_FAILURE, RELEASE_ACCEPTED,
    RELEASE_ABANDONED, UNKNOWN
  }

  static List<String> categories(TicketGitRepoStorage store, TicketId id) {
    return store.categories().list(id).stream().map(TicketMemoryCategoryDbo::categoryId)
        .map(EvidenceText::safe).sorted().toList();
  }

  static TicketSummary read(TicketGitRepoStorage store, TicketMetadata ticket,
      List<String> categories) {
    final Closure closure = ticket.status() == TicketStatus.DONE
        ? TicketLifecycle.read(store, ticket).closure() : Closure.ACTIVE;
    return new TicketSummary(ticket.id(), EvidenceText.safe(ticket.title()), ticket.type(),
        ticket.status(), ticket.ticketSubState(), categories, ticket.completed(), closure);
  }
}
