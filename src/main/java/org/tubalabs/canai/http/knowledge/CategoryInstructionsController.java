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
import org.tubalabs.canai.app.board.data.BoardTicketManager;
import org.tubalabs.canai.app.board.registration.BoardBaseDbo;
import org.tubalabs.canai.board.CardTint;
import org.tubalabs.canai.board.memories.CategoryCreation;
import org.tubalabs.canai.board.memories.CategoryInstructionsDbo;
import org.tubalabs.canai.board.memories.MemoryCategoryName;
import org.tubalabs.canai.board.memories.MemoryReviewConflict;
import org.tubalabs.canai.board.memories.MemoryService;
import org.tubalabs.canai.http.FormToken;

@Controller
@RequestMapping("/r/{id}/knowledge")
@RequiredArgsConstructor
@Slf4j
class CategoryInstructionsController {
  private final KnowledgePage page;
  private final BoardMemoryManager knowledge;
  private final BoardTicketManager tickets;

  @GetMapping("/categories")
  ModelAndView editor(@PathVariable("id") String id, HttpSession session,
      @RequestParam(name = "category", defaultValue = "") String category) throws IOException {
    final BoardBaseDbo board = page.board(id);
    final ModelAndView view = page.view(board, session, "categories");
    try {
      final MemoryService catalog = knowledge.forBoard(board);
      final List<CategoryInstructionsDbo> entries =
          catalog.categoryInstructions(catalog.listCategories());
      view.addObject("categories", entries);
      final String name = catalog.aliases().canonical(category);
      final Optional<CategoryInstructionsDbo> selected = entries.stream()
          .filter(entry -> category.isEmpty() || entry.category().equals(name)).findFirst();
      if (!category.isEmpty() && selected.isEmpty()) {
        return KnowledgePage.error(view, HttpStatus.NOT_FOUND, "Category unavailable.");
      }
      selected.ifPresent(entry -> {
        final String rgb = Optional.ofNullable(catalog.categoryColors()
            .get(MemoryCategoryName.key(entry.category()))).map(CardTint::rgb).orElse("");
        view.addObject("selected", entry).addObject("expectedColor", rgb)
            .addObject("selectedColor", rgb).addObject("instructions", entry.markdown());
      });
      return view;
    } catch (final IOException | UncheckedIOException e) {
      return KnowledgePage.unavailable(view, e);
    }
  }

  @PostMapping("/categories/create")
  ModelAndView create(@PathVariable String id, HttpSession session, RedirectAttributes redirect,
      @RequestParam String token, @RequestParam(defaultValue = "") String name) throws IOException {
    FormToken.require(session, token, "Reopen the category editor.");
    final BoardBaseDbo board = page.board(id);
    try {
      final CategoryCreation result = knowledge.forBoard(board).createOrFindCategory(name);
      redirect.addAttribute("category", result.name());
      redirect.addFlashAttribute("knowledgeNotice", result.created() ? "Category created."
          : "This name matches an existing category. Opened it without changing its settings.");
      return new ModelAndView("redirect:/r/{id}/knowledge/categories");
    } catch (final IllegalArgumentException e) {
      final ModelAndView view = editor(id, session, "");
      view.setStatus(HttpStatus.BAD_REQUEST);
      return view.addObject("categoryName", name).addObject("categoryNameError", e.getMessage());
    } catch (final IOException | UncheckedIOException e) {
      log.error("Could not create category on board {}", id, e);
      return KnowledgePage.error(page.view(board, session, "categories"),
          HttpStatus.INTERNAL_SERVER_ERROR, "Could not confirm creation. Check the category list "
              + "before trying again.").addObject("unavailable", true);
    }
  }

  @PostMapping("/merges/manual")
  ModelAndView merge(@PathVariable String id, HttpSession session, RedirectAttributes redirect,
      @RequestParam String token, @RequestParam String category, @RequestParam String revision,
      @RequestParam String expectedColor, @RequestParam String destination) throws IOException {
    FormToken.require(session, token, "Reopen the category editor.");
    final BoardBaseDbo board = page.board(id);
    try {
      tickets.forBoard(board);
      knowledge.forBoard(board).mergeCategory(category, revision, expectedColor, destination);
    } catch (final MemoryReviewConflict e) {
      return KnowledgePage.error(editor(id, session, category), HttpStatus.CONFLICT,
          e.getMessage());
    } catch (final IllegalArgumentException e) {
      return KnowledgePage.error(editor(id, session, category), HttpStatus.BAD_REQUEST,
          e.getMessage());
    } catch (final IOException | UncheckedIOException e) {
      return KnowledgePage.unavailable(page.view(board, session, "categories"), e);
    }
    redirect.addAttribute("category", destination);
    redirect.addFlashAttribute("knowledgeNotice",
        "Moved entries and ticket links to " + destination + ". Permanently deleted " + category
            + ".");
    return new ModelAndView("redirect:/r/{id}/knowledge/categories");
  }

  @PostMapping("/categories")
  ModelAndView save(@PathVariable("id") String id, HttpSession session, RedirectAttributes redirect,
      @RequestParam("token") String token, @RequestParam("category") String category,
      @RequestParam("revision") String revision, @RequestParam("instructions") String instructions,
      @RequestParam(defaultValue = "") String expectedColor,
      @RequestParam(defaultValue = "") String color,
      @RequestParam(defaultValue = "false") boolean noColor)
      throws IOException {
    FormToken.require(session, token, "Reopen the category editor.");
    final BoardBaseDbo board = page.board(id);
    final String rgb = noColor ? "" : color;
    try {
      final MemoryService catalog = knowledge.forBoard(board);
      catalog.saveCategory(category, revision, expectedColor,
          instructions.replace("\r\n", "\n").replace('\r', '\n'), rgb);
      if (catalog.displayCategories().filter(names -> names.contains(category)).isPresent()) {
        redirect.addAttribute("category", category);
      }
    } catch (final MemoryReviewConflict e) {
      return KnowledgePage.error(editor(id, session, category), HttpStatus.CONFLICT, e.getMessage())
          .addObject("instructions", instructions).addObject("selectedColor", rgb)
          .addObject("stale", true);
    } catch (final IllegalArgumentException e) {
      return KnowledgePage.error(editor(id, session, category), HttpStatus.BAD_REQUEST,
          e.getMessage()).addObject("instructions", instructions);
    } catch (final IOException | UncheckedIOException e) {
      log.error("Could not save category on board {}", id, e);
      return KnowledgePage.error(editor(id, session, category), HttpStatus.INTERNAL_SERVER_ERROR,
          "Could not save category.").addObject("instructions", instructions);
    }
    redirect.addFlashAttribute("knowledgeNotice", "Category saved.");
    return new ModelAndView("redirect:/r/{id}/knowledge/categories");
  }
}
