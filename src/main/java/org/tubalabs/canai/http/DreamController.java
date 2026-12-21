package org.tubalabs.canai.http;

import jakarta.servlet.http.HttpSession;
import java.io.IOException;
import java.util.NoSuchElementException;
import java.util.Optional;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Controller;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.server.ResponseStatusException;
import org.springframework.web.servlet.ModelAndView;
import org.springframework.web.servlet.mvc.support.RedirectAttributes;
import org.tubalabs.canai.app.board.registration.BoardBaseDbo;
import org.tubalabs.canai.app.board.registration.BoardBaseService;
import org.tubalabs.canai.app.dream.DreamMaintenance;
import org.tubalabs.canai.app.dream.DreamReports;
import org.tubalabs.canai.board.memories.CategoryRequiredException;
import org.tubalabs.canai.board.ticket.TicketId;

@Controller
@RequestMapping("/r/{id}/dreams")
@RequiredArgsConstructor
class DreamController {
  private final BoardBaseService boards;
  private final DreamReports dreams;
  private final DreamMaintenance maintenance;

  @GetMapping
  ModelAndView history(@PathVariable String id, HttpSession session) throws IOException {
    final BoardBaseDbo board = board(id);
    return new ModelAndView("board/dreams").addObject("board", board)
        .addObject("reports", dreams.history(board))
        .addObject("publishing", dreams.publishing(board))
        .addObject("dreamNotice", dreams.notice(board))
        .addObject("settingsToken", FormToken.forSession(session));
  }

  @PostMapping("/run")
  String run(@PathVariable String id, @RequestParam(defaultValue = "") String settingsToken,
      HttpSession session, RedirectAttributes redirect) throws IOException {
    FormToken.require(session, settingsToken, "Reopen Dreaming.");
    final BoardBaseDbo board = board(id);
    try {
      final TicketId ticket = maintenance.runNow(board);
      return "redirect:/r/{id}/tickets/" + ticket.value();
    } catch (final IllegalArgumentException e) {
      redirect.addFlashAttribute("runError", e.getMessage());
    } catch (final IOException | RuntimeException e) {
      redirect.addFlashAttribute("runError", "Could not confirm the Dreaming ticket. "
          + "Check the board and testing branch before trying again.");
    }
    return "redirect:/r/{id}/dreams";
  }

  @PostMapping("/{run}/{review}")
  String review(@PathVariable String id, @PathVariable UUID run, @PathVariable UUID review,
      @RequestParam(defaultValue = "") String settingsToken, @RequestParam Choice choice,
      @RequestParam(defaultValue = "") String publicSummary,
      HttpSession session, RedirectAttributes redirect) throws IOException {
    FormToken.require(session, settingsToken, "Reopen Dreaming.");
    final BoardBaseDbo board = board(id);
    try {
      if (choice == Choice.INVESTIGATE) {
        redirect.addFlashAttribute("initialMessage", dreams.investigation(board, run, review));
        return "redirect:/r/{id}/investigations/" + UUID.randomUUID() + "?draft=true";
      }
      dreams.decide(board, run, review, choice == Choice.ACCEPT || choice == Choice.PUBLISH,
          choice == Choice.PUBLISH ? Optional.of(publicSummary) : Optional.empty());
    } catch (final NoSuchElementException e) {
      throw new ResponseStatusException(HttpStatus.NOT_FOUND, "Unknown finding.", e);
    } catch (final CategoryRequiredException | IllegalArgumentException e) {
      redirect.addFlashAttribute("runError", e.getMessage());
      return "redirect:/r/{id}/dreams";
    } catch (final IllegalStateException e) {
      throw new ResponseStatusException(HttpStatus.CONFLICT, "Refresh Dreaming history.", e);
    }
    return "redirect:/r/{id}/dreams#review-" + review;
  }

  private BoardBaseDbo board(String id) throws IOException {
    return boards.find(id).orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND));
  }

  enum Choice {
    ACCEPT, PUBLISH, REJECT, INVESTIGATE
  }
}
