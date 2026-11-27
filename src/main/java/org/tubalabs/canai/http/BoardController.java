package org.tubalabs.canai.http;

import java.io.IOException;
import java.util.List;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.server.ResponseStatusException;
import org.tubalabs.canai.app.BoardBaseDbo;
import org.tubalabs.canai.app.BoardBaseService;
import org.tubalabs.canai.app.StartupChecks;

@Controller
@RequiredArgsConstructor
class BoardController {
  private final BoardBaseService boards;
  private final StartupChecks startup;

  @GetMapping("/")
  String home(Model model) throws IOException {
    if (!startup.ready()) {
      return "redirect:/setup";
    }
    final List<BoardBaseDbo> registered = boards.list();
    if (!registered.isEmpty()) {
      return "redirect:/r/" + registered.getFirst().id() + "/";
    }
    model.addAttribute("boards", registered);
    return "board/index";
  }

  @GetMapping("/r/{id}/")
  String board(@PathVariable("id") String id, Model model) throws IOException {
    if (!startup.ready()) {
      return "redirect:/setup";
    }
    final BoardBaseDbo board = boards.find(id).orElseThrow(
        () -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Unknown board"));
    model.addAttribute("board", board);
    model.addAttribute("checkoutFolder", boards.checkoutFolder(board));
    return "board/index";
  }
}
