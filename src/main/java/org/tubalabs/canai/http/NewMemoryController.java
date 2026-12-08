package org.tubalabs.canai.http;

import jakarta.servlet.http.HttpSession;
import java.io.IOException;
import java.io.UncheckedIOException;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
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
import org.tubalabs.canai.app.board.data.BoardMemoryManager;
import org.tubalabs.canai.app.board.registration.BoardBaseDbo;
import org.tubalabs.canai.app.board.registration.BoardBaseService;
import org.tubalabs.canai.board.memories.MemoryReviewConflict;

@Controller
@RequestMapping("/r/{id}/memories/new")
@RequiredArgsConstructor
@Slf4j
class NewMemoryController {
  private final BoardBaseService boards;
  private final BoardMemoryManager memories;
  private final MemoryPage page;

  @GetMapping
  ModelAndView newMemory(@PathVariable("id") String id, HttpSession session) throws IOException {
    return page.newMemory(board(id), session, new MemoryForm("", "", ""));
  }

  @PostMapping
  ModelAndView create(@PathVariable("id") String id, HttpSession session, RedirectAttributes redirect,
      @RequestParam("token") String token,
      @RequestParam(name = "memory", defaultValue = "") String filename,
      @RequestParam(name = "categories", defaultValue = "") String categories,
      @RequestParam(name = "body", defaultValue = "") String body) throws IOException {
    FormToken.require(session, token, "Reopen New memory.");
    final BoardBaseDbo board = board(id);
    final MemoryForm form = new MemoryForm(filename, categories, body);
    try {
      if (body.isBlank()) {
        throw new IllegalArgumentException("Enter some memory text.");
      }
      memories.forBoard(board).saveReviewed(form.draft(), "");
    } catch (final MemoryReviewConflict e) {
      return error(board, session, form, HttpStatus.CONFLICT,
          "A memory with that filename is already saved.");
    } catch (final IllegalArgumentException e) {
      return error(board, session, form, HttpStatus.BAD_REQUEST, e.getMessage());
    } catch (final UncheckedIOException e) {
      log.error("Could not create memory on board {}", id, e);
      return error(board, session, form, HttpStatus.INTERNAL_SERVER_ERROR,
          "Could not create the memory.");
    }
    redirect.addAttribute("memory", filename);
    redirect.addFlashAttribute("memoryNotice", "Memory saved.");
    return new ModelAndView("redirect:/r/{id}/memories");
  }

  private ModelAndView error(BoardBaseDbo board, HttpSession session, MemoryForm form,
      HttpStatus status, String message) throws IOException {
    final ModelAndView view = page.newMemory(board, session, form);
    view.setStatus(status);
    return view.addObject("memoryError", message);
  }

  private BoardBaseDbo board(String id) throws IOException {
    return boards.find(id).orElseThrow(
        () -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Unknown board"));
  }
}
