package org.tubalabs.canai.http.knowledge;

import jakarta.servlet.http.HttpSession;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Controller;
import org.springframework.web.bind.annotation.ModelAttribute;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.servlet.ModelAndView;
import org.springframework.web.servlet.mvc.support.RedirectAttributes;
import org.tubalabs.canai.app.board.data.BoardMemoryManager;
import org.tubalabs.canai.app.board.data.BoardTicketManager;
import org.tubalabs.canai.app.board.registration.BoardBaseDbo;
import org.tubalabs.canai.board.memories.EntryRemoval;
import org.tubalabs.canai.board.memories.MemoryReviewConflict;
import org.tubalabs.canai.board.ticket.persistence.TicketStorageException;
import org.tubalabs.canai.http.FormToken;

@Controller
@RequiredArgsConstructor
@Slf4j
class EntryDeletionController {
  private final KnowledgePage page;
  private final EntryPage entries;
  private final BoardMemoryManager knowledge;
  private final BoardTicketManager tickets;

  @PostMapping("/r/{id}/knowledge/entries/{entry}/delete")
  ModelAndView delete(@PathVariable String id, @PathVariable UUID entry, HttpSession session,
      @RequestParam String token, @RequestParam String revision,
      @RequestParam(defaultValue = "false") boolean confirm,
      @ModelAttribute KnowledgeFilter filter, RedirectAttributes redirect) throws IOException {
    FormToken.require(session, token, "Reopen the entry.");
    final BoardBaseDbo board = page.board(id);
    if (!confirm) {
      return KnowledgePage.error(editor(board, session, entry, filter), HttpStatus.BAD_REQUEST,
          "Confirm deletion of this entry.").addObject("field", "confirm");
    }
    try {
      new EntryRemoval(tickets.forBoard(board), knowledge.forBoard(board))
          .deleteProduct(entry, revision);
      filter.redirect(redirect);
      redirect.addFlashAttribute("knowledgeNotice", "Entry deleted.");
      return new ModelAndView("redirect:/r/{id}/knowledge/entries");
    } catch (final MemoryReviewConflict e) {
      return KnowledgePage.error(editor(board, session, entry, filter), HttpStatus.CONFLICT,
          e.getMessage());
    } catch (final IOException | UncheckedIOException | TicketStorageException e) {
      log.error("Could not delete entry {} on board {}", entry, id, e);
      return KnowledgePage.error(editor(board, session, entry, filter),
          HttpStatus.INTERNAL_SERVER_ERROR,
          "Could not confirm deletion. Check Entries before trying again.");
    }
  }

  private ModelAndView editor(BoardBaseDbo board, HttpSession session, UUID entry,
      KnowledgeFilter filter) {
    return entries.editor(board, session, entry.toString(), false, filter)
        .addObject("errorForm", "entry-delete");
  }
}
