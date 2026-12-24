package org.tubalabs.canai.http.ticket;

import jakarta.servlet.http.HttpSession;
import org.springframework.http.HttpStatus;
import org.springframework.web.servlet.ModelAndView;
import org.tubalabs.canai.app.board.registration.BoardBaseDbo;
import org.tubalabs.canai.board.ticket.TicketDbo;
import org.tubalabs.canai.board.ticket.TicketId;
import org.tubalabs.canai.board.ticket.boardstate.TicketStatus;
import org.tubalabs.canai.board.ticket.persistence.ReleaseReview;
import org.tubalabs.canai.board.ticket.persistence.TicketGitRepoStorage;
import org.tubalabs.canai.http.FormToken;

public final class ReleaseCandidatePage {
  private ReleaseCandidatePage() {
  }

  static ModelAndView newTicket(BoardBaseDbo board, HttpSession session, ReleaseCandidateForm form,
      ReleaseCandidateDraft draft, HttpStatus status, TicketGitRepoStorage store) {
    return pending(render(board, session, form, draft.sourceBranch(), status), store)
        .addObject("draftKey", draft.key())
        .addObject("writeProtected", draft.sourceBranch().isEmpty());
  }

  static ModelAndView existing(BoardBaseDbo board, HttpSession session, TicketDbo ticket,
      ReleaseCandidateForm form, HttpStatus status, TicketGitRepoStorage store) {
    final String sourceBranch = ticket.releaseCandidate().orElseThrow().sourceBranch();
    final ModelAndView page = render(board, session, form, sourceBranch, status)
        .addObject("editorTicket", ticket)
        .addObject("editorVersion", ticket.version())
        .addObject("writeProtected", ticket.status() != TicketStatus.TODO);
    if (ticket.status() == TicketStatus.TODO) {
      return pending(page, store);
    }
    return ticket.status() == TicketStatus.RUNNING ? captured(page, store, ticket.id()) : page;
  }

  public static ModelAndView captured(ModelAndView page, TicketGitRepoStorage store, TicketId id) {
    page.addObject("candidate", id.value());
    store.releases().active().filter(ticket -> ticket.id().equals(id))
        .flatMap(ticket -> new ReleaseReview(store).active(ticket, store.releases().members(id)))
        .ifPresent(result -> page.addObject("releaseReview", result));
    return page;
  }

  public static ModelAndView pending(ModelAndView page, TicketGitRepoStorage store) {
    return page.addObject("releaseReview", new ReleaseReview(store).pending())
        .addObject("activeRelease", store.releases().active().orElse(null));
  }

  private static ModelAndView render(BoardBaseDbo board, HttpSession session,
      ReleaseCandidateForm form, String sourceBranch, HttpStatus status) {
    return new ModelAndView("board/ticket/release-candidate", status)
        .addObject("board", board)
        .addObject("releaseForm", form)
        .addObject("ticketToken", FormToken.forSession(session))
        .addObject("sourceBranch", sourceBranch);
  }
}
