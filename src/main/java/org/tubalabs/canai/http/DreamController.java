package org.tubalabs.canai.http;

import jakarta.servlet.http.HttpSession;
import java.io.IOException;
import java.util.NoSuchElementException;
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
import org.tubalabs.canai.app.board.registration.BoardBaseDbo;
import org.tubalabs.canai.app.board.registration.BoardBaseService;
import org.tubalabs.canai.app.dream.DreamReports;

@Controller
@RequestMapping("/r/{id}/dreams")
@RequiredArgsConstructor
class DreamController {
  private final BoardBaseService boards;
  private final DreamReports dreams;

  @GetMapping
  ModelAndView history(@PathVariable String id, HttpSession session) throws IOException {
    final BoardBaseDbo board = board(id);
    return new ModelAndView("board/dreams").addObject("board", board)
        .addObject("reports", dreams.history(board))
        .addObject("dreamNotice", dreams.notice(board))
        .addObject("settingsToken", FormToken.forSession(session));
  }

  @PostMapping("/{run}/{review}")
  String review(@PathVariable String id, @PathVariable UUID run, @PathVariable UUID review,
      @RequestParam(defaultValue = "") String settingsToken, @RequestParam Choice choice,
      HttpSession session) throws IOException {
    FormToken.require(session, settingsToken, "Reopen Dreaming.");
    try {
      dreams.decide(board(id), run, review, choice == Choice.ACCEPT);
    } catch (final NoSuchElementException e) {
      throw new ResponseStatusException(HttpStatus.NOT_FOUND, "Unknown finding.", e);
    } catch (final IllegalStateException e) {
      throw new ResponseStatusException(HttpStatus.CONFLICT, "Refresh Dreaming history.", e);
    }
    return "redirect:/r/{id}/dreams#review-" + review;
  }

  private BoardBaseDbo board(String id) throws IOException {
    return boards.find(id).orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND));
  }

  enum Choice {
    ACCEPT, REJECT
  }
}
