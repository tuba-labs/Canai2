package org.tubalabs.canai.http.investigation;

import java.io.IOException;
import java.util.NoSuchElementException;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;
import org.tubalabs.canai.app.board.data.BoardTicketManager;
import org.tubalabs.canai.app.board.registration.BoardBaseDbo;
import org.tubalabs.canai.app.investigation.InvestigationManager;
import org.tubalabs.canai.app.investigation.InvestigationRoom;
import org.tubalabs.canai.app.prompts.BoardPromptManager;
import org.tubalabs.canai.board.investigation.InvestigationTicket;
import org.tubalabs.canai.board.ticket.TicketId;
import org.tubalabs.canai.board.ticket.persistence.TicketGitRepoStorage;

/** Resolve ticket sources and route conversations to their board or local store. */
@Component
@RequiredArgsConstructor
class InvestigationAccess {
  private final InvestigationManager investigations;
  private final BoardTicketManager tickets;
  private final BoardPromptManager prompts;

  TicketId source(BoardBaseDbo board, String value) throws IOException {
    final TicketId id = new TicketId(value);
    final TicketGitRepoStorage store = tickets.forBoard(board);
    try {
      store.metadata(id);
      return id;
    } catch (final NoSuchElementException missing) {
      throw new IllegalArgumentException("The referenced ticket is no longer available.", missing);
    }
  }

  InvestigationTicket snapshot(BoardBaseDbo board, String value) throws IOException {
    return prompts.forBoard(board).investigationTicket(source(board, value));
  }

  InvestigationFeed feed(BoardBaseDbo board, UUID id) throws IOException {
    return new InvestigationFeed(board, room(board, id));
  }

  boolean exists(BoardBaseDbo board, UUID id) throws IOException {
    return investigations.privateChat(board, id) || investigations.exists(board, id);
  }

  InvestigationRoom room(BoardBaseDbo board, UUID id) throws IOException {
    return investigations.room(board, id, investigations.privateChat(board, id));
  }
}
