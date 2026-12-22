package org.tubalabs.canai.http.knowledge;

import java.util.List;
import java.util.Locale;
import java.util.Objects;
import org.springframework.web.servlet.ModelAndView;
import org.springframework.web.servlet.mvc.support.RedirectAttributes;
import org.tubalabs.canai.board.knowledge.LessonDbo;
import org.tubalabs.canai.board.memories.CategoryAliases;
import org.tubalabs.canai.board.memories.MemoryCategoryName;
import org.tubalabs.canai.board.memories.MemoryDbo;

final class KnowledgeFilter {
  private final String category;
  private final String text;
  private final String key;
  private final String query;

  KnowledgeFilter(String category, String text) {
    this.category = Objects.requireNonNullElse(category, "").strip();
    this.text = Objects.requireNonNullElse(text, "").strip();
    key = MemoryCategoryName.key(this.category);
    query = this.text.toLowerCase(Locale.ROOT);
  }

  KnowledgeFilter resolve(CategoryAliases aliases, List<String> catalog) {
    if (key.isEmpty()) {
      return this;
    }
    final String canonical = aliases.canonical(category);
    final String target = MemoryCategoryName.key(canonical);
    final String name = catalog.stream().filter(item -> MemoryCategoryName.key(item).equals(target))
        .findFirst().orElse(canonical);
    return new KnowledgeFilter(name, text);
  }

  void showOn(ModelAndView view) {
    view.addObject("category", category).addObject("text", text);
  }

  boolean matches(MemoryDbo entry) {
    return matchesCategory(entry.category())
        && matchesText(entry.title(), entry.memorySummary(), entry.memory());
  }

  boolean matches(LessonDbo lesson) {
    return matchesCategory(lesson.categories()) && matchesText(lesson.summary(), lesson.content());
  }

  private boolean matchesCategory(List<String> names) {
    return key.isEmpty() || MemoryCategoryName.assigned(names).map(MemoryCategoryName::key)
        .filter(key::equals).isPresent();
  }

  private boolean matchesText(String... fields) {
    for (final String field : fields) {
      if (query.isEmpty() || field.toLowerCase(Locale.ROOT).contains(query)) {
        return true;
      }
    }
    return false;
  }

  void afterSave(RedirectAttributes redirect, List<String> names, String... fields) {
    new KnowledgeFilter(matchesCategory(names) ? category : "", matchesText(fields) ? text : "")
        .redirect(redirect);
  }

  void redirect(RedirectAttributes redirect) {
    if (!category.isEmpty()) {
      redirect.addAttribute("category", category);
    }
    if (!text.isEmpty()) {
      redirect.addAttribute("text", text);
    }
  }
}
