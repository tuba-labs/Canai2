package org.tubalabs.canai.http.investigation;

import java.io.IOException;
import java.util.NoSuchElementException;
import java.util.Optional;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;
import org.tubalabs.canai.app.board.data.BoardTicketManager;
import org.tubalabs.canai.app.board.registration.BoardBaseDbo;
import org.tubalabs.canai.app.dream.DreamInvestigation;
import org.tubalabs.canai.app.dream.DreamReports;
import org.tubalabs.canai.app.investigation.InvestigationManager;
import org.tubalabs.canai.app.investigation.InvestigationRoom;
import org.tubalabs.canai.app.prompts.BoardPromptManager;
import org.tubalabs.canai.board.investigation.InvestigationTicket;
import org.tubalabs.canai.board.ticket.TicketId;
import org.tubalabs.canai.board.ticket.persistence.TicketGitRepoStorage;

/** Resolve sources and route conversations to their board or local store. */
@Component
@RequiredArgsConstructor
class InvestigationAccess {
  private final InvestigationManager investigations;
  private final BoardTicketManager tickets;
  private final BoardPromptManager prompts;
  private final DreamReports dreams;

  Optional<DreamInvestigation> dream(BoardBaseDbo board, Optional<UUID> run,
      Optional<UUID> review, Optional<String> ticket) throws IOException {
    if (run.isEmpty() && review.isEmpty()) {
      return Optional.empty();
    }
    if (run.isEmpty() || review.isEmpty() || ticket.isPresent()) {
      throw new IllegalArgumentException("Choose one Dreaming finding or a ticket.");
    }
    try {
      return Optional.of(dreams.investigation(board, run.get(), review.get()));
    } catch (final NoSuchElementException | IllegalStateException unavailable) {
      throw new IllegalArgumentException("This finding is unavailable. Reopen Dreaming.",
          unavailable);
    }
  }

  Optional<String> origin(BoardBaseDbo board, Optional<TicketId> origin) throws IOException {
    if (origin.isEmpty()) {
      return Optional.empty();
    }
    final TicketGitRepoStorage store = tickets.forBoard(board);
    final TicketId id = origin.get();
    return store.isYolo(id) || store.tickets().find(id).isEmpty()
        ? Optional.empty() : Optional.of(id.value());
  }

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
