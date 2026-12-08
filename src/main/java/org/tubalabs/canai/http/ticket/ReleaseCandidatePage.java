package org.tubalabs.canai.http.ticket;

import jakarta.servlet.http.HttpSession;
import org.springframework.http.HttpStatus;
import org.springframework.web.servlet.ModelAndView;
import org.tubalabs.canai.app.board.registration.BoardBaseDbo;
import org.tubalabs.canai.board.ticket.TicketDbo;
import org.tubalabs.canai.board.ticket.boardstate.TicketStatus;
import org.tubalabs.canai.http.FormToken;

final class ReleaseCandidatePage {
  private ReleaseCandidatePage() {
  }

  static ModelAndView newTicket(BoardBaseDbo board, HttpSession session, ReleaseCandidateForm form,
      ReleaseCandidateDraft draft, HttpStatus status) {
    return render(board, session, form, draft.sourceBranch(), status)
        .addObject("draftKey", draft.key())
        .addObject("writeProtected", draft.sourceBranch().isEmpty());
  }

  static ModelAndView existing(BoardBaseDbo board, HttpSession session, TicketDbo ticket,
      ReleaseCandidateForm form, HttpStatus status) {
    final String sourceBranch = ticket.releaseCandidate().orElseThrow().sourceBranch();
    return render(board, session, form, sourceBranch, status)
        .addObject("editorTicket", ticket)
        .addObject("editorVersion", ticket.version())
        .addObject("writeProtected", ticket.status() != TicketStatus.TODO);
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
