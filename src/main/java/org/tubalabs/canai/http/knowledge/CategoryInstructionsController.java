package org.tubalabs.canai.http.knowledge;

import jakarta.servlet.http.HttpSession;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.util.List;
import java.util.Optional;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Controller;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.servlet.ModelAndView;
import org.springframework.web.servlet.mvc.support.RedirectAttributes;
import org.tubalabs.canai.app.board.data.BoardMemoryManager;
import org.tubalabs.canai.app.board.registration.BoardBaseDbo;
import org.tubalabs.canai.board.CardColor;
import org.tubalabs.canai.board.memories.CategoryInstructionsDbo;
import org.tubalabs.canai.board.memories.MemoryCategoryName;
import org.tubalabs.canai.board.memories.MemoryReviewConflict;
import org.tubalabs.canai.board.memories.MemoryService;
import org.tubalabs.canai.http.FormToken;

@Controller
@RequestMapping("/r/{id}/knowledge/categories")
@RequiredArgsConstructor
@Slf4j
class CategoryInstructionsController {
  private final KnowledgePage page;
  private final BoardMemoryManager knowledge;

  @GetMapping
  ModelAndView editor(@PathVariable("id") String id, HttpSession session,
      @RequestParam(name = "category", defaultValue = "") String category) throws IOException {
    final BoardBaseDbo board = page.board(id);
    final ModelAndView view = page.view(board, session, "categories");
    try {
      final MemoryService catalog = knowledge.forBoard(board);
      final List<CategoryInstructionsDbo> entries =
          catalog.categoryInstructions(catalog.listCategories());
      view.addObject("categories", entries).addObject("cardColors", CardColor.values());
      final String name = catalog.aliases().canonical(category);
      final Optional<CategoryInstructionsDbo> selected = entries.stream()
          .filter(entry -> category.isEmpty() || entry.category().equals(name)).findFirst();
      if (!category.isEmpty() && selected.isEmpty()) {
        return KnowledgePage.error(view, HttpStatus.NOT_FOUND, "Category unavailable.");
      }
      selected.ifPresent(entry -> view.addObject("selected", entry)
          .addObject("selectedColor", Optional.ofNullable(catalog.categoryColors()
              .get(MemoryCategoryName.key(entry.category()))).map(Enum::name).orElse(""))
          .addObject("instructions", entry.markdown()));
      return view;
    } catch (final IOException | UncheckedIOException e) {
      return KnowledgePage.unavailable(view, e);
    }
  }

  @PostMapping("/color")
  ModelAndView color(@PathVariable("id") String id, HttpSession session,
      RedirectAttributes redirect, @RequestParam("token") String token,
      @RequestParam("category") String category,
      @RequestParam("color") Optional<CardColor> color,
      @RequestParam("expectedColor") Optional<CardColor> expected) throws IOException {
    FormToken.require(session, token, "Reopen the category editor.");
    final BoardBaseDbo board = page.board(id);
    try {
      knowledge.forBoard(board).saveCategoryColor(category, color, expected);
    } catch (final MemoryReviewConflict e) {
      return KnowledgePage.error(editor(id, session, category), HttpStatus.CONFLICT,
          e.getMessage());
    } catch (final IOException | UncheckedIOException e) {
      log.error("Could not save category color on board {}", id, e);
      return KnowledgePage.error(editor(id, session, category), HttpStatus.INTERNAL_SERVER_ERROR,
          "Could not save category color.");
    }
    redirect.addAttribute("category", category);
    redirect.addFlashAttribute("knowledgeNotice", "Category color saved.");
    return new ModelAndView("redirect:/r/{id}/knowledge/categories");
  }

  @PostMapping
  ModelAndView save(@PathVariable("id") String id, HttpSession session, RedirectAttributes redirect,
      @RequestParam("token") String token, @RequestParam("category") String category,
      @RequestParam("revision") String revision, @RequestParam("instructions") String instructions)
      throws IOException {
    FormToken.require(session, token, "Reopen the category editor.");
    final BoardBaseDbo board = page.board(id);
    try {
      final MemoryService catalog = knowledge.forBoard(board);
      catalog.saveCategoryInstructions(category,
          instructions.replace("\r\n", "\n").replace('\r', '\n'), revision);
      if (catalog.displayCategories().filter(names -> names.contains(category)).isPresent()) {
        redirect.addAttribute("category", category);
      }
    } catch (final MemoryReviewConflict e) {
      return KnowledgePage.error(editor(id, session, category), HttpStatus.CONFLICT, e.getMessage())
          .addObject("instructions", instructions).addObject("stale", true);
    } catch (final IOException | UncheckedIOException e) {
      log.error("Could not save category instructions on board {}", id, e);
      return KnowledgePage.error(editor(id, session, category), HttpStatus.INTERNAL_SERVER_ERROR,
          "Could not save category instructions.").addObject("instructions", instructions);
    }
    redirect.addFlashAttribute("knowledgeNotice", instructions.isBlank()
        ? "Category instructions cleared." : "Category instructions saved.");
    return new ModelAndView("redirect:/r/{id}/knowledge/categories");
  }
}
