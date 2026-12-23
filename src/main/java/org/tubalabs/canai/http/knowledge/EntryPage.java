package org.tubalabs.canai.http.knowledge;

import jakarta.servlet.http.HttpSession;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.util.Comparator;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Component;
import org.springframework.web.servlet.ModelAndView;
import org.tubalabs.canai.app.board.data.BoardMemoryManager;
import org.tubalabs.canai.app.board.registration.BoardBaseDbo;
import org.tubalabs.canai.board.memories.MemoryDbo;
import org.tubalabs.canai.board.memories.MemoryService;

@Component
@RequiredArgsConstructor
class EntryPage {
  private final KnowledgePage page;
  private final BoardMemoryManager knowledge;

  ModelAndView open(BoardBaseDbo board, HttpSession session, KnowledgeFilter filter) {
    final ModelAndView view = page.view(board, session, "entries", true);
    if ("proposals".equals(view.getModel().get("tab"))) {
      return view;
    }
    return editor(board, view, "", false, filter);
  }

  ModelAndView editor(BoardBaseDbo board, HttpSession session, String entry,
      boolean creating, KnowledgeFilter filter) {
    return editor(board, page.view(board, session, "entries"), entry, creating, filter);
  }

  private ModelAndView editor(BoardBaseDbo board, ModelAndView view, String entry,
      boolean creating, KnowledgeFilter filter) {
    view.addObject("creating", creating);
    try {
      final MemoryService catalog = knowledge.forBoard(board);
      final List<String> categories = catalog.listCategories();
      final KnowledgeFilter resolved = filter.resolve(catalog.aliases(), categories);
      final Set<MemoryDbo> all = catalog.getMemories();
      final List<MemoryDbo> entries = all.stream().filter(resolved::matches)
          .sorted(Comparator.comparing(MemoryDbo::memorySummary, String.CASE_INSENSITIVE_ORDER)
              .thenComparing(MemoryDbo::entryId)).toList();
      resolved.showOn(view);
      view.addObject("entries", entries).addObject("catalog", categories)
          .addObject("empty", all.isEmpty());
      if (creating) {
        return view.addObject("draft", new KnowledgeForm("", "", ""));
      }
      final Optional<MemoryDbo> selected = entries.stream()
          .filter(item -> entry.isEmpty() || item.entryId().toString().equals(entry)).findFirst();
      selected.ifPresent(item -> view.addObject("selected", item)
          .addObject("draft", new KnowledgeForm(item)));
      return selected.isEmpty() && !entry.isEmpty()
          ? KnowledgePage.error(view, HttpStatus.NOT_FOUND, "This entry is unavailable.") : view;
    } catch (final IOException | UncheckedIOException e) {
      return KnowledgePage.unavailable(view, e);
    }
  }
}
