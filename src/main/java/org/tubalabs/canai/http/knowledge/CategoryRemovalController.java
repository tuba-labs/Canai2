package org.tubalabs.canai.http.knowledge;

import jakarta.servlet.http.HttpSession;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.util.Optional;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Controller;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.servlet.ModelAndView;
import org.springframework.web.servlet.mvc.support.RedirectAttributes;
import org.tubalabs.canai.app.board.data.BoardMemoryManager;
import org.tubalabs.canai.app.board.data.BoardTicketManager;
import org.tubalabs.canai.app.board.registration.BoardBaseDbo;
import org.tubalabs.canai.board.InvalidSetting;
import org.tubalabs.canai.board.memories.CategoryContents;
import org.tubalabs.canai.board.memories.CategoryRemoval;
import org.tubalabs.canai.board.memories.MemoryReviewConflict;
import org.tubalabs.canai.board.memories.MemoryService;
import org.tubalabs.canai.board.ticket.persistence.TicketStorageException;
import org.tubalabs.canai.http.FormToken;

@Controller
@RequestMapping("/r/{id}/knowledge/category-removal")
@RequiredArgsConstructor
class CategoryRemovalController {
  private final KnowledgePage page;
  private final BoardMemoryManager knowledge;
  private final BoardTicketManager tickets;

  @GetMapping
  ModelAndView review(@PathVariable String id, HttpSession session, @RequestParam String category)
      throws IOException {
    final BoardBaseDbo board = page.board(id);
    final ModelAndView view = page.view(board, session, "removal");
    try {
      final MemoryService catalog = knowledge.forBoard(board);
      final CategoryContents contents = new CategoryRemoval(tickets.forBoard(board), catalog)
          .review(category);
      return view.addObject("contents", contents).addObject("revision", contents.revision())
          .addObject("destinations", catalog.listCategories().stream()
              .filter(name -> !name.equals(category)).toList());
    } catch (final MemoryReviewConflict e) {
      return KnowledgePage.error(view, HttpStatus.NOT_FOUND, e.getMessage());
    } catch (final IOException | UncheckedIOException | TicketStorageException e) {
      return KnowledgePage.unavailable(view, e);
    }
  }

  @PostMapping("/{action:move|delete}")
  ModelAndView remove(@PathVariable String id, @PathVariable String action, HttpSession session,
      @RequestParam String token, @RequestParam String category, @RequestParam String revision,
      @RequestParam(defaultValue = "") String destination,
      @RequestParam(defaultValue = "false") boolean confirm, RedirectAttributes redirect)
      throws IOException {
    FormToken.require(session, token, "Reopen category deletion.");
    final BoardBaseDbo board = page.board(id);
    try {
      final boolean move = action.equals("move");
      if (!move && !confirm) {
        throw new InvalidSetting("confirm", "Confirm deletion before continuing.");
      }
      final CategoryRemoval removal = new CategoryRemoval(tickets.forBoard(board),
          knowledge.forBoard(board));
      final Optional<String> target = removal.remove(category, revision,
          move ? Optional.of(destination) : Optional.empty());
      target.ifPresent(name -> redirect.addAttribute("category", name));
      redirect.addFlashAttribute("knowledgeNotice", "Deleted “" + category + "”."
          + target.map(name -> " Moved all entries to “" + name + "”.").orElse(""));
      return new ModelAndView("redirect:/r/{id}/knowledge/categories");
    } catch (final MemoryReviewConflict e) {
      return KnowledgePage.error(review(id, session, category), HttpStatus.CONFLICT,
          e.getMessage()).addObject("errorForm", "category-" + action);
    } catch (final IllegalArgumentException e) {
      return KnowledgePage.error(review(id, session, category), HttpStatus.BAD_REQUEST,
          e.getMessage()).addObject("destination", destination)
          .addObject("errorForm", "category-" + action)
          .addObject("field", InvalidSetting.fieldOf(e).orElse(null));
    } catch (final IOException | UncheckedIOException | TicketStorageException e) {
      return KnowledgePage.unavailable(page.view(board, session, "removal"), e);
    }
  }
}
