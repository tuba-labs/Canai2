package org.tubalabs.canai.http.knowledge;

import jakarta.servlet.http.HttpSession;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.util.NoSuchElementException;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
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
import org.tubalabs.canai.app.prompts.CategoryDiscovery;
import org.tubalabs.canai.app.startup.StartupChecks;
import org.tubalabs.canai.board.InvalidSetting;
import org.tubalabs.canai.board.memories.CategoryConsolidation;
import org.tubalabs.canai.board.memories.MemoryReviewConflict;
import org.tubalabs.canai.board.ticket.persistence.TicketStorageException;
import org.tubalabs.canai.http.FormToken;
import org.tubalabs.canai.integration.ai.AgentException;

@Controller
@RequestMapping("/r/{id}/knowledge/merges")
@RequiredArgsConstructor
@Slf4j
class CategoryMergeController {
  private final KnowledgePage page;
  private final BoardMemoryManager knowledge;
  private final BoardTicketManager tickets;
  private final CategoryDiscovery discovery;
  private final StartupChecks startup;

  @GetMapping
  ModelAndView reviews(@PathVariable String id, HttpSession session) throws IOException {
    final BoardBaseDbo board = page.board(id);
    final ModelAndView view = page.view(board, session, "merges");
    try {
      return view.addObject("merges", queue(board).pending())
          .addObject("canDiscover", knowledge.forBoard(board).listCategories().size() >= 2);
    } catch (final IOException | UncheckedIOException | TicketStorageException
        | NoSuchElementException e) {
      return KnowledgePage.unavailable(view, e);
    }
  }

  @PostMapping("/discover")
  ModelAndView discover(@PathVariable String id, HttpSession session, @RequestParam String token,
      RedirectAttributes redirect) throws IOException {
    FormToken.require(session, token, "Reopen category merges.");
    if (!startup.ready()) {
      return KnowledgePage.error(reviews(id, session), HttpStatus.SERVICE_UNAVAILABLE,
          "Board setup is incomplete.");
    }
    try {
      final int added = discovery.discover(page.board(id));
      return saved(redirect, added == 0 ? "No new equivalent categories found."
          : added == 1 ? "One new proposal." : added + " new proposals.");
    } catch (final MemoryReviewConflict e) {
      return KnowledgePage.error(reviews(id, session), HttpStatus.CONFLICT, e.getMessage());
    } catch (final AgentException | IllegalArgumentException e) {
      log.warn("Category discovery failed on board {}", id, e);
      return KnowledgePage.error(reviews(id, session), HttpStatus.BAD_GATEWAY,
          "Discovery failed. Check the text-only design engine and discovery prompt.");
    } catch (final IOException | UncheckedIOException | TicketStorageException
        | NoSuchElementException e) {
      return KnowledgePage.unavailable(page.view(page.board(id), session, "merges"), e);
    }
  }

  @PostMapping("/{proposal}/{choice:approve|reject}")
  ModelAndView decide(@PathVariable String id, @PathVariable UUID proposal,
      @PathVariable String choice, HttpSession session, @RequestParam String token,
      @RequestParam(defaultValue = "") String survivor,
      @RequestParam(defaultValue = "") String resolution, RedirectAttributes redirect)
      throws IOException {
    FormToken.require(session, token, "Reopen category merges.");
    final BoardBaseDbo board = page.board(id);
    try {
      final CategoryConsolidation queue = queue(board);
      if (choice.equals("reject")) {
        queue.reject(proposal);
        return saved(redirect, "Rejected. This pair stays hidden until its evidence changes.");
      }
      queue.approve(proposal, survivor, resolution.replace("\r\n", "\n").replace('\r', '\n'));
      return saved(redirect, "Existing links now resolve to " + survivor
          + ". Permanently deleted the other category and its name aliases.");
    } catch (final MemoryReviewConflict e) {
      return KnowledgePage.error(reviews(id, session), HttpStatus.CONFLICT, e.getMessage())
          .addObject("errorForm", "merge-" + proposal);
    } catch (final IllegalArgumentException e) {
      return KnowledgePage.error(reviews(id, session), HttpStatus.BAD_REQUEST, e.getMessage())
          .addObject("errorForm", "merge-" + proposal)
          .addObject("field", InvalidSetting.fieldOf(e).orElse(null));
    } catch (final IOException | UncheckedIOException | TicketStorageException
        | NoSuchElementException e) {
      return KnowledgePage.unavailable(page.view(board, session, "merges"), e);
    }
  }

  private CategoryConsolidation queue(BoardBaseDbo board) throws IOException {
    return new CategoryConsolidation(tickets.forBoard(board), knowledge.forBoard(board));
  }

  private static ModelAndView saved(RedirectAttributes redirect, String notice) {
    redirect.addFlashAttribute("knowledgeNotice", notice);
    return new ModelAndView("redirect:/r/{id}/knowledge/merges");
  }
}
