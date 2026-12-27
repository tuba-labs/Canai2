package org.tubalabs.canai.http.knowledge;

import jakarta.servlet.http.HttpServletResponse;
import jakarta.servlet.http.HttpSession;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.time.LocalDate;
import java.time.ZoneOffset;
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
import org.tubalabs.canai.board.knowledge.KnowledgeRequest.Kind;
import org.tubalabs.canai.board.memories.MemoryDbo;
import org.tubalabs.canai.board.memories.MemoryReviewConflict;
import org.tubalabs.canai.board.memories.MemoryService;
import org.tubalabs.canai.board.memories.ProductSummary;
import org.tubalabs.canai.http.FormToken;

@Controller
@RequestMapping("/r/{id}/knowledge")
@RequiredArgsConstructor
@Slf4j
class EntryController {
  private final KnowledgePage page;
  private final EntryPage entries;
  private final BoardMemoryManager knowledge;

  @GetMapping(params = {"!entry", "!category", "!text"})
  ModelAndView open(@PathVariable("id") String id, HttpSession session) throws IOException {
    final BoardBaseDbo board = page.board(id);
    final ModelAndView view = page.view(board, session, "browse");
    try {
      final List<ReadingCategory> sections = ReadingCategory.read(knowledge.forBoard(board));
      final List<CategoryCounts> counts = CategoryCounts.forReader(sections, page.factLimit(board));
      return view.addObject("sections", sections)
          .addObject("links", ReadingLinks.resolve(sections, knowledge.attachments(board)))
          .addObject("counts", counts).addObject("total", counts.getFirst().total());
    } catch (final IOException | UncheckedIOException e) {
      return KnowledgePage.unavailable(view, e);
    }
  }

  @GetMapping("/handbook.html")
  ModelAndView handbook(@PathVariable("id") String id, HttpServletResponse response)
      throws IOException {
    final MemoryService catalog = knowledge.forBoard(page.board(id));
    final List<HandbookChapter> chapters = ReadingCategory.read(catalog).stream()
        .filter(item -> !item.entries().isEmpty() || !item.instructions().isBlank())
        .map(HandbookChapter::from).toList();
    response.setHeader("Content-Disposition", "attachment; filename=knowledge-handbook.html");
    return new ModelAndView("board/knowledge-handbook").addObject("chapters", chapters)
        .addObject("generated", LocalDate.now(ZoneOffset.UTC).toString());
  }

  @GetMapping({"", "/entries"})
  ModelAndView entries(@PathVariable("id") String id, HttpSession session,
      @RequestParam(name = "entry", defaultValue = "") String entry,
      @ModelAttribute KnowledgeFilter filter) throws IOException {
    return entries.editor(page.board(id), session, entry, false, filter);
  }

  @GetMapping("/new")
  ModelAndView create(@PathVariable("id") String id, HttpSession session,
      @ModelAttribute KnowledgeFilter filter) throws IOException {
    return entries.editor(page.board(id), session, "", true, filter);
  }

  @PostMapping("/new")
  ModelAndView create(@PathVariable("id") String id, HttpSession session,
      RedirectAttributes redirect, @RequestParam("token") String token,
      @RequestParam(name = "createAnother", defaultValue = "false") boolean createAnother,
      @ModelAttribute KnowledgeForm form, @ModelAttribute KnowledgeFilter filter,
      @ModelAttribute KnowledgeUploads uploads)
      throws IOException {
    FormToken.require(session, token, "Reopen the new entry form.");
    return save(page.board(id), session, redirect, form, Optional.empty(), "", filter,
        createAnother, uploads);
  }

  @PostMapping
  ModelAndView edit(@PathVariable("id") String id, HttpSession session, RedirectAttributes redirect,
      @RequestParam("token") String token, @RequestParam("entry") UUID entry,
      @RequestParam("revision") String revision, @ModelAttribute KnowledgeForm form,
      @ModelAttribute KnowledgeFilter filter, @ModelAttribute KnowledgeUploads uploads)
      throws IOException {
    FormToken.require(session, token, "Reopen the entry.");
    return save(page.board(id), session, redirect, form, Optional.of(entry), revision, filter,
        false, uploads);
  }

  private ModelAndView save(BoardBaseDbo board, HttpSession session, RedirectAttributes redirect,
      KnowledgeForm form, Optional<UUID> entry, String revision, KnowledgeFilter filter,
      boolean createAnother, KnowledgeUploads uploads) {
    final UUID id = entry.orElseGet(UUID::randomUUID);
    final boolean creating = entry.isEmpty();
    try {
      final MemoryService catalog = knowledge.forBoard(board);
      final List<String> categories = catalog.listCategories();
      final KnowledgeFilter resolved = filter.resolve(catalog.aliases(), categories);
      final List<String> names = creating ? form.validateNewEntry(resolved, categories)
          : form.validate(true, categories);
      final Optional<MemoryDbo> current = entry.flatMap(catalog::find);
      if (!creating && current.isEmpty()) {
        return entries.editor(board, session, id.toString(), false, filter)
            .addObject("draft", form);
      }
      if (!creating && revision.isEmpty()) {
        return KnowledgePage.error(entries.editor(board, session, id.toString(), false, filter),
            HttpStatus.CONFLICT, "Check the saved version before saving this draft.")
            .addObject("draft", form).addObject("stale", true);
      }
      final String key = current.map(MemoryDbo::memoryId).orElse(id + ".md");
      final int factLimit = page.factLimit(board);
      final MemoryDbo result;
      synchronized (catalog) {
        result = uploads.save(knowledge.attachments(board), Kind.PRODUCT, id, form.body(), body -> {
          final String summary = ProductSummary.forEdit(current, body, form.summary(),
              form.forceFact(), factLimit);
          final MemoryDbo product = MemoryDbo.draft(key, names, summary, body)
              .toBuilder().entryId(id).forceFact(form.forceFact()).build();
          catalog.saveReviewed(product, revision);
          return product;
        });
      }
      redirect.addFlashAttribute("knowledgeNotice", "Entry saved.");
      if (createAnother) {
        resolved.redirect(redirect);
        return new ModelAndView("redirect:/r/{id}/knowledge/new");
      }
      redirect.addAttribute("entry", id);
      resolved.afterSave(redirect, names, result.memorySummary(), result.memory());
    } catch (final KnowledgeForm.Invalid e) {
      final ModelAndView view = entries.editor(board, session, id.toString(), creating, filter);
      return KnowledgePage.error(view, HttpStatus.BAD_REQUEST, e.getMessage())
          .addObject("field", e.field).addObject("draft", form);
    } catch (final MemoryReviewConflict e) {
      final ModelAndView view = entries.editor(board, session, id.toString(), creating, filter);
      return KnowledgePage.error(view, HttpStatus.CONFLICT, e.getMessage())
          .addObject("draft", form).addObject("stale", true);
    } catch (final IOException | UncheckedIOException e) {
      log.error("Could not save entry on board {}", board.id(), e);
      final ModelAndView view = entries.editor(board, session, id.toString(), creating, filter);
      return KnowledgePage.error(view, HttpStatus.INTERNAL_SERVER_ERROR,
          "Could not save the entry.").addObject("draft", form);
    }
    return new ModelAndView("redirect:/r/{id}/knowledge");
  }
}
