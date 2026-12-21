package org.tubalabs.canai.http.knowledge;

import jakarta.servlet.http.HttpSession;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.util.Comparator;
import java.util.List;
import java.util.Optional;
import java.util.stream.Stream;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Component;
import org.springframework.web.servlet.ModelAndView;
import org.tubalabs.canai.app.board.data.BoardMemoryManager;
import org.tubalabs.canai.app.board.registration.BoardBaseDbo;
import org.tubalabs.canai.board.knowledge.KnowledgeOrigin;
import org.tubalabs.canai.board.knowledge.LessonDbo;
import org.tubalabs.canai.board.memories.LessonService;
import org.tubalabs.canai.board.memories.MemoryCategoryName;

@Component
@RequiredArgsConstructor
class LessonPage {
  private final KnowledgePage page;
  private final BoardMemoryManager knowledge;

  ModelAndView view(BoardBaseDbo board, HttpSession session, String filter, String lesson) {
    final ModelAndView view = page.view(board, session, "lessons");
    try {
      final LessonService.View snapshot = knowledge.lessonsForBoard(board).view();
      final List<String> catalog = snapshot.categories();
      final String key = MemoryCategoryName.key(snapshot.aliases().canonical(filter));
      final String category = catalog.stream().filter(item -> MemoryCategoryName.key(item)
          .equals(key)).findFirst().orElse(filter);
      final List<LessonDbo> all = snapshot.lessons();
      final List<LessonDbo> matching = all.stream()
          .filter(item -> key.isEmpty() || matches(item, key))
          .sorted(Comparator.comparing(LessonDbo::summary, String.CASE_INSENSITIVE_ORDER)).toList();
      view.addObject("catalog", catalog).addObject("category", category)
          .addObject("lessons", matching).addObject("empty", all.isEmpty());
      final Optional<LessonDbo> selected = matching.stream().filter(item ->
          lesson.isEmpty() || lesson.equals(item.entryId().toString())).findFirst();
      if (selected.isEmpty() && !lesson.isEmpty()) {
        return KnowledgePage.error(view, HttpStatus.NOT_FOUND,
            "This lesson is unavailable in the current selection.");
      }
      selected.ifPresent(item -> view.addObject("selected", item)
          .addObject("draft", new KnowledgeForm(item))
          .addObject("linkedTickets", page.links(board,
              Stream.ofNullable(item.origin()).map(KnowledgeOrigin::ticketId))));
      return view;
    } catch (final IOException | UncheckedIOException e) {
      return KnowledgePage.unavailable(view, e);
    }
  }

  static boolean matches(LessonDbo item, String key) {
    return MemoryCategoryName.assigned(item.categories()).map(MemoryCategoryName::key)
        .filter(key::equals).isPresent();
  }
}
