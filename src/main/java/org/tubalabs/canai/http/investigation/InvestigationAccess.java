package org.tubalabs.canai.http.investigation;

import jakarta.servlet.http.HttpServletRequest;
import java.io.IOException;
import java.util.NoSuchElementException;
import java.util.UUID;
import java.util.function.BooleanSupplier;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Component;
import org.springframework.web.server.ResponseStatusException;
import org.tubalabs.canai.app.board.data.BoardTicketManager;
import org.tubalabs.canai.app.board.registration.BoardBaseDbo;
import org.tubalabs.canai.app.investigation.InvestigationManager;
import org.tubalabs.canai.app.investigation.InvestigationRoom;
import org.tubalabs.canai.app.prompts.BoardPromptManager;
import org.tubalabs.canai.board.investigation.InvestigationTicket;
import org.tubalabs.canai.board.ticket.TicketId;
import org.tubalabs.canai.board.ticket.persistence.TicketGitRepoStorage;
import org.tubalabs.canai.http.BoardOperationAccess;

/** Resolve access on the servlet thread, including before opening long-lived event feeds. */
@Component
@RequiredArgsConstructor
class InvestigationAccess {
  private final InvestigationManager investigations;
  private final HttpServletRequest request;
  private final BoardOperationAccess access;
  private final BoardTicketManager tickets;
  private final BoardPromptManager prompts;

  TicketId source(BoardBaseDbo board, String value) throws IOException {
    final TicketId id = new TicketId(value);
    final TicketGitRepoStorage store = tickets.forBoard(board);
    if (store.isYolo(id)) {
      require(board);
    }
    try {
      store.metadata(id);
      return id;
    } catch (final NoSuchElementException missing) {
      throw new IllegalArgumentException("The referenced ticket is no longer available.", missing);
    }
  }

  InvestigationTicket snapshot(BoardBaseDbo board, String value) throws IOException {
    final InvestigationTicket ticket = prompts.forBoard(board)
        .investigationTicket(source(board, value));
    if (ticket.privateTicket()) {
      require(board);
    }
    return ticket;
  }

  boolean allowed(BoardBaseDbo board) {
    return access.allowed(request, board);
  }

  BooleanSupplier authorization(BoardBaseDbo board) {
    return access.authorization(request, board);
  }

  BooleanSupplier require(BoardBaseDbo board) {
    final BooleanSupplier authorized = authorization(board);
    requireAccess(authorized);
    return authorized;
  }

  private static void requireAccess(BooleanSupplier authorized) {
    if (!authorized.getAsBoolean()) {
      throw new ResponseStatusException(HttpStatus.FORBIDDEN, "YOLO access denied for this board.");
    }
  }

  InvestigationFeed feed(BoardBaseDbo board, UUID id) throws IOException {
    final boolean yolo = investigations.privateChat(board, id);
    final BooleanSupplier authorized = yolo ? require(board) : () -> true;
    return new InvestigationFeed(board, investigations.room(board, id, yolo), authorized);
  }

  boolean exists(BoardBaseDbo board, UUID id) throws IOException {
    if (investigations.privateChat(board, id)) {
      return allowed(board);
    }
    return investigations.exists(board, id);
  }

  InvestigationRoom room(BoardBaseDbo board, UUID id) throws IOException {
    return room(board, id, authorization(board));
  }

  InvestigationRoom room(BoardBaseDbo board, UUID id, BooleanSupplier authorized) throws IOException {
    final boolean yolo = investigations.privateChat(board, id);
    if (yolo) {
      requireAccess(authorized);
    }
    return investigations.room(board, id, yolo);
  }
}
