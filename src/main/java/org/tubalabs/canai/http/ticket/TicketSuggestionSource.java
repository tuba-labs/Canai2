package org.tubalabs.canai.http.ticket;

import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.web.server.ResponseStatusException;
import org.tubalabs.canai.board.investigation.InvestigationPromotion.Registration;
import org.tubalabs.canai.board.investigation.InvestigationPromotion.Review;
import org.tubalabs.canai.board.investigation.InvestigationPromotion.Selection;
import org.tubalabs.canai.board.prompts.TicketRewriteDraft;
import org.tubalabs.canai.board.ticket.TicketDraft;
import org.tubalabs.canai.board.ticket.TicketId;

/** Identifies a suggestion without putting its text or attachment data in the URL. */
record TicketSuggestionSource(UUID investigation, UUID turn, Integer proposal, String revision,
                              Boolean reviewed, List<Integer> prerequisites, String reviewOptions,
                              List<String> existing) {
  List<String> existingOr(List<TicketId> defaults) {
    if (!Boolean.TRUE.equals(reviewed)) {
      return defaults.stream().map(TicketId::value).toList();
    }
    return existing == null ? List.of() : List.copyOf(existing);
  }

  List<Integer> selected(List<Integer> defaults) {
    if (!Boolean.TRUE.equals(reviewed)) {
      return defaults;
    }
    return prerequisites == null ? List.of() : List.copyOf(prerequisites);
  }

  boolean present() {
    if (investigation == null && turn == null && proposal == null && revision == null) {
      return false;
    }
    if (investigation == null || turn == null || proposal == null || revision == null) {
      throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Incomplete ticket suggestion.");
    }
    return true;
  }

  TicketId register(TicketSuggestionReview review, TicketDraft draft, List<String> categories,
      TicketRegistrationChildren children, TicketRewriteDraft pending, String user,
      List<TicketId> links, List<TicketId> see) throws IOException {
    final Selection selection = new Selection(proposal, draft.title(), draft.text(),
        children.goalTexts(), categories, children.retained(), review.numbers(), draft.ready(),
        draft.skipDesign(), draft.aiTests());
    final List<Review> batch = new ArrayList<>(review.required());
    batch.add(new Registration(selection, draft, links, children.uploads(), pending, see));
    return review.room().promote(review.revision(), turn, batch, user).getLast();
  }
}
