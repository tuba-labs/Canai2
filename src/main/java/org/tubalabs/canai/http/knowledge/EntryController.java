package org.tubalabs.canai.http.knowledge;

import jakarta.servlet.http.HttpSession;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.util.List;
import java.util.Optional;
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
import org.tubalabs.canai.board.memories.MemoryDbo;
import org.tubalabs.canai.board.memories.MemoryReviewConflict;
import org.tubalabs.canai.board.memories.MemoryService;
import org.tubalabs.canai.http.FormToken;

@Controller
@RequestMapping("/r/{id}/knowledge")
@RequiredArgsConstructor
@Slf4j
class EntryController {
  private final KnowledgePage page;
  private final EntryPage entries;
  private final BoardMemoryManager knowledge;

  @GetMapping
  ModelAndView entries(@PathVariable("id") String id, HttpSession session,
      @RequestParam(name = "entry", defaultValue = "") String entry) throws IOException {
    return entries.editor(page.board(id), session, entry, false);
  }

  @GetMapping("/new")
  ModelAndView create(@PathVariable("id") String id, HttpSession session) throws IOException {
    return entries.editor(page.board(id), session, "", true);
  }

  @PostMapping("/new")
  ModelAndView create(@PathVariable("id") String id, HttpSession session,
      RedirectAttributes redirect, @RequestParam("token") String token,
      @ModelAttribute KnowledgeForm form) throws IOException {
    FormToken.require(session, token, "Reopen the new entry form.");
    return save(page.board(id), session, redirect, form, Optional.empty(), "");
  }

  @PostMapping
  ModelAndView edit(@PathVariable("id") String id, HttpSession session, RedirectAttributes redirect,
      @RequestParam("token") String token, @RequestParam("entry") UUID entry,
      @RequestParam("revision") String revision, @ModelAttribute KnowledgeForm form)
      throws IOException {
    FormToken.require(session, token, "Reopen the entry.");
    return save(page.board(id), session, redirect, form, Optional.of(entry), revision);
  }

  private ModelAndView save(BoardBaseDbo board, HttpSession session, RedirectAttributes redirect,
      KnowledgeForm form, Optional<UUID> entry, String revision) {
    final UUID id = entry.orElseGet(UUID::randomUUID);
    try {
      final MemoryService catalog = knowledge.forBoard(board);
      final List<String> names = form.validate(true, catalog.listCategories());
      final Optional<MemoryDbo> current = entry.flatMap(catalog::find);
      if (entry.isPresent() && current.isEmpty()) {
        return entries.editor(board, session, id.toString(), false).addObject("draft", form);
      }
      if (entry.isPresent() && revision.isEmpty()) {
        return KnowledgePage.error(entries.editor(board, session, id.toString(), false),
            HttpStatus.CONFLICT, "Check the saved version before saving this draft.")
            .addObject("draft", form).addObject("stale", true);
      }
      final String key = current.map(MemoryDbo::memoryId).orElse(id + ".md");
      final MemoryDbo result = MemoryDbo.draft(key, names, form.body()).toBuilder()
          .entryId(id).title(form.title().strip()).memorySummary(form.summary().strip()).build();
      catalog.saveReviewed(result, revision);
    } catch (final KnowledgeForm.Invalid e) {
      return KnowledgePage.error(entries.editor(board, session, id.toString(), entry.isEmpty()),
          HttpStatus.BAD_REQUEST, e.getMessage()).addObject("field", e.field)
          .addObject("draft", form);
    } catch (final MemoryReviewConflict e) {
      return KnowledgePage.error(entries.editor(board, session, id.toString(), entry.isEmpty()),
          HttpStatus.CONFLICT, e.getMessage()).addObject("draft", form).addObject("stale", true);
    } catch (final IOException | UncheckedIOException e) {
      log.error("Could not save entry on board {}", board.id(), e);
      return KnowledgePage.error(entries.editor(board, session, id.toString(), entry.isEmpty()),
          HttpStatus.INTERNAL_SERVER_ERROR, "Could not save the entry.").addObject("draft", form);
    }
    redirect.addAttribute("entry", id);
    redirect.addFlashAttribute("knowledgeNotice", "Entry saved.");
    return new ModelAndView("redirect:/r/{id}/knowledge");
  }
}
