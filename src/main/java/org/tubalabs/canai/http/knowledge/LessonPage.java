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
import org.tubalabs.canai.board.knowledge.KnowledgeRequest.Kind;
import org.tubalabs.canai.board.knowledge.LessonDbo;
import org.tubalabs.canai.board.memories.LessonService;

@Component
@RequiredArgsConstructor
class LessonPage {
  private final KnowledgePage page;
  private final BoardMemoryManager knowledge;

  ModelAndView view(BoardBaseDbo board, HttpSession session, KnowledgeFilter filter,
      String lesson) {
    final ModelAndView view = page.view(board, session, "lessons");
    try {
      final LessonService.View snapshot = knowledge.lessonsForBoard(board).view();
      final List<String> catalog = snapshot.categories();
      final KnowledgeFilter resolved = filter.resolve(snapshot.aliases(), catalog);
      final List<LessonDbo> all = snapshot.lessons();
      final List<LessonDbo> matching = all.stream()
          .filter(resolved::matches)
          .sorted(Comparator.comparing(LessonDbo::summary, String.CASE_INSENSITIVE_ORDER)).toList();
      resolved.showOn(view);
      view.addObject("catalog", catalog)
          .addObject("lessons", matching).addObject("empty", all.isEmpty());
      final Optional<LessonDbo> selected = matching.stream().filter(item ->
          lesson.isEmpty() || lesson.equals(item.entryId().toString())).findFirst();
      if (selected.isEmpty() && !lesson.isEmpty()) {
        return KnowledgePage.error(view, HttpStatus.NOT_FOUND,
            "This lesson is unavailable in the current selection.");
      }
      if (selected.isPresent()) {
        final LessonDbo item = selected.orElseThrow();
        view.addObject("selected", item).addObject("draft", new KnowledgeForm(item))
            .addObject("files", knowledge.attachments(board).list(Kind.LESSON,
                item.entryId(), item.content()))
            .addObject("linkedTickets", page.links(board,
                Stream.ofNullable(item.origin()).map(KnowledgeOrigin::ticketId)));
      }
      return view;
    } catch (final IOException | UncheckedIOException e) {
      return KnowledgePage.unavailable(view, e);
    }
  }
}
