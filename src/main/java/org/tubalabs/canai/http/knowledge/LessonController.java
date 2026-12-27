package org.tubalabs.canai.http.knowledge;

import jakarta.servlet.http.HttpSession;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.util.List;
import java.util.NoSuchElementException;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Controller;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.ModelAttribute;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.servlet.ModelAndView;
import org.springframework.web.servlet.mvc.support.RedirectAttributes;
import org.tubalabs.canai.app.board.data.BoardMemoryManager;
import org.tubalabs.canai.app.board.registration.BoardBaseDbo;
import org.tubalabs.canai.board.knowledge.KnowledgeRequest.Kind;
import org.tubalabs.canai.board.knowledge.LessonDbo;
import org.tubalabs.canai.board.memories.LessonService;
import org.tubalabs.canai.board.memories.MemoryService;
import org.tubalabs.canai.http.FormToken;

@Controller
@RequestMapping("/r/{id}/knowledge/lessons")
@RequiredArgsConstructor
@Slf4j
class LessonController {
  private final KnowledgePage page;
  private final LessonPage lessons;
  private final BoardMemoryManager knowledge;

  @GetMapping
  ModelAndView browse(@PathVariable("id") String id, HttpSession session,
      @ModelAttribute KnowledgeFilter filter,
      @RequestParam(name = "lesson", defaultValue = "") String lesson) throws IOException {
    return lessons.view(page.board(id), session, filter, lesson);
  }

  @PostMapping("/{lesson}/{action:save|delete}")
  ModelAndView change(@PathVariable("id") String id, @PathVariable("lesson") UUID lesson,
      @PathVariable("action") String action, HttpSession session, RedirectAttributes redirect,
      @RequestParam("token") String token, @RequestParam("revision") UUID revision,
      @ModelAttribute KnowledgeFilter filter,
      @RequestParam(name = "confirm", defaultValue = "false") boolean confirm,
      @ModelAttribute KnowledgeForm form, @ModelAttribute KnowledgeUploads uploads)
      throws IOException {
    FormToken.require(session, token, "Reopen Lessons.");
    final BoardBaseDbo board = page.board(id);
    final boolean deleting = action.equals("delete");
    try {
      if (deleting && !confirm) {
        throw new KnowledgeForm.Invalid("confirm", "Confirm deletion of this lesson.");
      }
      apply(board, lesson, revision, form, deleting, filter, redirect, uploads);
    } catch (final KnowledgeForm.Invalid e) {
      final ModelAndView view = lessons.view(board, session, filter, lesson.toString());
      if (!deleting) {
        view.addObject("draft", form);
      }
      return KnowledgePage.error(view, HttpStatus.BAD_REQUEST, e.getMessage())
          .addObject("field", e.field);
    } catch (final NoSuchElementException e) {
      final ModelAndView view = lessons.view(board, session, filter, lesson.toString());
      if (!deleting) {
        view.addObject("draft", form).addObject("stale", true);
      }
      return KnowledgePage.error(view, HttpStatus.CONFLICT,
          "This lesson changed or was deleted. Review the latest version.")
          .addObject("errorForm", deleting ? "lesson-delete" : "knowledge-editor");
    } catch (final IOException | UncheckedIOException e) {
      log.error("Could not change lesson on board {}", id, e);
      final ModelAndView view = lessons.view(board, session, filter, lesson.toString());
      if (!deleting) {
        view.addObject("draft", form);
      }
      return KnowledgePage.error(view, HttpStatus.INTERNAL_SERVER_ERROR,
          "Could not confirm the change. Check the saved lesson before retrying.")
          .addObject("errorForm", deleting ? "lesson-delete" : "knowledge-editor");
    }
    if (deleting) {
      filter.redirect(redirect);
    }
    redirect.addFlashAttribute("knowledgeNotice", deleting ? "Lesson deleted." : "Lesson saved.");
    return new ModelAndView("redirect:/r/{id}/knowledge/lessons");
  }

  private void apply(BoardBaseDbo board, UUID lesson, UUID revision, KnowledgeForm form,
      boolean deleting, KnowledgeFilter filter, RedirectAttributes redirect,
      KnowledgeUploads uploads) throws IOException {
    final MemoryService catalog = knowledge.forBoard(board);
    final LessonService service = knowledge.lessonsForBoard(board);
    synchronized (catalog) {
      service.find(lesson).filter(item -> item.revision().equals(revision)).orElseThrow();
      if (deleting) {
        service.delete(lesson);
      } else {
        final List<String> categories = catalog.listCategories();
        final List<String> names = form.validate(false, categories);
        final LessonDbo saved = uploads.save(knowledge.attachments(board), Kind.LESSON,
            lesson, form.body(), body ->
                service.update(lesson, form.summary().strip(), body, names));
        redirect.addAttribute("lesson", lesson);
        filter.resolve(catalog.aliases(), categories).afterSave(redirect, saved.categories(),
            saved.summary(), saved.content());
      }
    }
  }
}
