package org.tubalabs.canai.http.knowledge;

import java.io.IOException;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Controller;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.server.ResponseStatusException;
import org.springframework.web.servlet.ModelAndView;
import org.tubalabs.canai.app.board.data.BoardMemoryManager;
import org.tubalabs.canai.app.board.registration.BoardBaseDbo;
import org.tubalabs.canai.app.board.registration.BoardBaseService;
import org.tubalabs.canai.board.knowledge.KnowledgeSnapshot;
import org.tubalabs.canai.board.knowledge.usage.EntryVersionDbo;
import org.tubalabs.canai.board.knowledge.usage.KnowledgeStatistics;

@Controller
@RequiredArgsConstructor
class UsageController {
  private final KnowledgePage page;
  private final BoardBaseService boards;
  private final BoardMemoryManager memories;

  @GetMapping("/r/{id}/knowledge/usage/{entry}")
  ModelAndView compare(@PathVariable("id") String id, @PathVariable("entry") UUID entry)
      throws IOException {
    final BoardBaseDbo board = page.board(id);
    final KnowledgeSnapshot snapshot = memories.suggestionsForBoard(board).snapshot();
    final boolean product = snapshot.products().containsKey(entry);
    if (!product && !snapshot.lessons().containsKey(entry)) {
      throw new ResponseStatusException(HttpStatus.NOT_FOUND, "Unknown knowledge entry");
    }
    final EntryVersionDbo current = product
        ? EntryVersionDbo.product(snapshot.products().get(entry))
        : EntryVersionDbo.lesson(snapshot.lessons().get(entry));
    final KnowledgeStatistics statistics = new KnowledgeStatistics(
        boards.boardCheckoutDirectory(board));
    return new ModelAndView("board/knowledge-usage").addObject("board", board)
        .addObject("product", product).addObject("entry", entry)
        .addObject("title", product ? snapshot.products().get(entry).title() : current.summary())
        .addObject("versions", statistics.compare(current));
  }
}
