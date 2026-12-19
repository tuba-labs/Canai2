package org.tubalabs.canai.http.ticket;

import java.io.IOException;
import java.util.List;
import java.util.NoSuchElementException;
import java.util.Optional;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.web.server.ResponseStatusException;
import org.tubalabs.canai.app.investigation.InvestigationRoom;
import org.tubalabs.canai.board.investigation.InvestigationConflict;
import org.tubalabs.canai.board.investigation.InvestigationPromotion.Registration;
import org.tubalabs.canai.board.prompts.TicketRewriteDraft;
import org.tubalabs.canai.board.ticket.TicketDraft;
import org.tubalabs.canai.board.ticket.TicketId;

/** Identifies a suggestion without putting its text or attachment data in the URL. */
record TicketSuggestionSource(UUID investigation, UUID turn, Integer proposal, String revision) {
  boolean present() {
    if (investigation == null && turn == null && proposal == null && revision == null) {
      return false;
    }
    if (investigation == null || turn == null || proposal == null || revision == null) {
      throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Incomplete ticket suggestion.");
    }
    return true;
  }

  TicketId register(InvestigationRoom room, TicketDraft draft, List<String> categories,
      TicketRegistrationChildren children, TicketRewriteDraft pending, String user)
      throws IOException {
    final Registration edit = new Registration(proposal, draft, children.goalTexts(), categories,
        children.retained(), children.uploads(), Optional.of(pending));
    try {
      return room.promote(revision, turn, List.of(edit), user).getFirst();
    } catch (final NoSuchElementException e) {
      throw new InvestigationConflict("Suggestion unavailable.", e);
    }
  }
}
