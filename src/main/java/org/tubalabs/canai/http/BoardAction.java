package org.tubalabs.canai.http;

import java.util.List;
import java.util.Optional;
import org.tubalabs.canai.board.investigation.InvestigationDbo;
import org.tubalabs.canai.board.investigation.InvestigationStore.Card;
import org.tubalabs.canai.board.ticket.TicketMetadata;

/** Only the newest active item in each independently tracked part of the board. */
record BoardAction(long at, String text) {
  static BoardAction ticket(BoardPlacement placement, BoardCard card, String lane) {
    final TicketMetadata ticket = card.ticket();
    final String stage = switch (lane) {
      case "NEEDS_INPUT" -> "Needs input";
      case "TEST" -> "Ready for RC";
      case "TODO" -> ticket.ready() ? "To do · Ready" : "To do · Not ready";
      default -> "Running";
    };
    final String action = switch (placement.store().displayChange(ticket.id())) {
      case CREATED -> "Ticket created";
      case MOVED -> "Stage changed";
      case COMMENT -> "Comment added";
      case COMMENT_EDIT -> "Comment edited";
      case COMMENT_DELETE -> "Comment deleted";
      case TEST_RESULT -> "Test result recorded";
      case INTERVIEW -> "Interview updated";
      case DESIGN -> "Design updated";
      case AGENT_REPLY -> "Agent response recorded";
      case AGENT_REQUEST -> "Agent request saved";
      case GOALS -> "Test goals updated";
      case ATTACHMENT -> "Attachment added";
      case UPDATED -> "Ticket updated";
    };
    return new BoardAction(card.activity().toEpochMilli(),
        action + " · " + stage + " — " + ticket.id().shortId() + " " + ticket.title());
  }

  static Optional<BoardAction> investigation(List<Card> chats) {
    // InvestigationManager lists both stores together, newest activity first.
    return chats.stream().filter(card -> !card.item().archived()).findFirst().map(card -> {
      final InvestigationDbo item = card.item();
      final String action = card.latestStatus().map(status -> switch (status) {
        case RUNNING -> "Investigation started";
        case COMPLETED -> "Investigation reply received";
        case FAILED -> "Investigation failed";
        case STOPPED -> "Investigation stopped";
      }).orElse(item.created().equals(card.activity())
          ? "Investigation created" : "Investigation updated");
      return new BoardAction(card.activity().toEpochMilli(),
          item.privateChat() ? action + " (private)" : action + " — " + item.title());
    });
  }
}
