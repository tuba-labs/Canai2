package org.tubalabs.canai.http.knowledge;

import java.io.IOException;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Controller;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.servlet.mvc.support.RedirectAttributes;
import org.tubalabs.canai.app.board.data.BoardMemoryManager;
import org.tubalabs.canai.app.board.registration.BoardBaseDbo;
import org.tubalabs.canai.tools.PortableFilename;

@Controller
@RequestMapping("/r/{id}/memories")
@RequiredArgsConstructor
class LegacyMemoryController {
  private final KnowledgePage page;
  private final BoardMemoryManager knowledge;

  @GetMapping
  String entries(@PathVariable("id") String id, RedirectAttributes redirect,
      @RequestParam(name = "memory", defaultValue = "") String key) throws IOException {
    final BoardBaseDbo board = page.board(id);
    if (!key.isEmpty()) {
      final String entry = PortableFilename.valid(key) ? knowledge.forBoard(board).find(key)
          .map(item -> item.entryId().toString()).orElse("missing") : "missing";
      redirect.addAttribute("entry", entry);
    }
    return "redirect:/r/{id}/knowledge";
  }

  @GetMapping("/{tab:new|proposals|history}")
  String section(@PathVariable("id") String id) throws IOException {
    page.board(id);
    return "redirect:/r/{id}/knowledge/{tab}";
  }
}
