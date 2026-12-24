package org.tubalabs.canai.http;

import jakarta.servlet.http.HttpSession;
import java.io.IOException;
import java.util.Optional;
import java.util.Set;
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
import org.tubalabs.canai.app.board.data.BoardMemoryManager;
import org.tubalabs.canai.app.board.registration.BoardBaseDbo;
import org.tubalabs.canai.app.board.registration.BoardBaseService;
import org.tubalabs.canai.app.dream.DeepDreamDbo;
import org.tubalabs.canai.app.dream.DreamMaintenance;
import org.tubalabs.canai.app.settings.BoardSettingsManager;
import org.tubalabs.canai.board.BoardBranches;
import org.tubalabs.canai.board.knowledge.DreamFinding.Kind;

@Controller
@RequestMapping("/r/{id}/setup/discovery")
@RequiredArgsConstructor
class SetupDiscoveryController {
  private final BoardBaseService boards;
  private final BoardSettingsManager settings;
  private final BoardMemoryManager memories;
  private final DreamMaintenance dreams;

  @GetMapping
  ModelAndView discovery(@PathVariable String id, HttpSession session) throws IOException {
    final BoardBaseDbo board = board(id);
    final BoardBranches saved = settings.loadBranches(board);
    if (saved.testingBranch().isEmpty()) {
      return new ModelAndView("redirect:/r/{id}/setup");
    }
    final UUID confirmation = UUID.randomUUID();
    new SetupConfirmation(board, confirmation, saved).offer(session);
    return new ModelAndView("board/setup-discovery").addObject("board", board)
        .addObject("settingsToken", FormToken.forSession(session))
        .addObject("confirmation", confirmation).addObject("testing", saved.testingBranch().get())
        .addObject("needsCategories", memories.forBoard(board).listCategories().isEmpty());
  }

  @PostMapping
  String finish(@PathVariable String id, @RequestParam UUID confirmation,
      @RequestParam(defaultValue = "") String settingsToken,
      @RequestParam(required = false) Set<Kind> choices, HttpSession session,
      RedirectAttributes redirect) throws IOException {
    FormToken.require(session, settingsToken, "Reopen board setup.");
    final BoardBaseDbo board = board(id);
    final Optional<BoardBranches> saved = SetupConfirmation.take(session, board, confirmation,
        BoardBranches.class);
    if (choices == null || choices.isEmpty()) {
      return "redirect:/r/{id}/";
    }
    if (saved.isEmpty()) {
      redirect.addFlashAttribute("setupError", "This form expired or was already submitted. "
          + "Check the board before requesting another run.");
    } else {
      try {
        dreams.discover(board, saved.orElseThrow().testingBranch().orElseThrow(), choices);
        return "redirect:/r/{id}/";
      } catch (final IllegalArgumentException e) {
        redirect.addFlashAttribute("setupError", e.getMessage());
        if (e instanceof DeepDreamDbo.InvalidSelection) {
          redirect.addFlashAttribute("selectionError", true);
        }
      } catch (final IOException | RuntimeException e) {
        redirect.addFlashAttribute("setupError", "Could not confirm discovery. Check the board "
            + "for a Deep Dream ticket and verify testing branch access before retrying.");
      }
    }
    redirect.addFlashAttribute("discoveryChoices", choices.stream().map(Kind::name).toList());
    return "redirect:/r/{id}/setup/discovery";
  }

  private BoardBaseDbo board(String id) throws IOException {
    return boards.find(id).orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND));
  }
}
