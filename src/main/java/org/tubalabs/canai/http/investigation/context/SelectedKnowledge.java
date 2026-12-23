package org.tubalabs.canai.http.investigation.context;

import java.io.IOException;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import org.tubalabs.canai.app.board.data.BoardMemoryManager;
import org.tubalabs.canai.app.board.registration.BoardBaseDbo;
import org.tubalabs.canai.board.knowledge.LessonDbo;
import org.tubalabs.canai.board.memories.CategoryInstructionsDbo;
import org.tubalabs.canai.board.memories.LessonService;
import org.tubalabs.canai.board.memories.MemoryDbo;
import org.tubalabs.canai.board.memories.MemoryService;
import org.tubalabs.canai.http.knowledge.KnowledgeFilter;
import org.tubalabs.canai.http.knowledge.KnowledgeFilter.Fields;

final class SelectedKnowledge {
  private SelectedKnowledge() {
  }

  static void append(StringBuilder text, BoardMemoryManager memories, BoardBaseDbo board,
      ContextSelection selection) throws IOException {
    final boolean direct = !selection.products().isEmpty() || !selection.lessons().isEmpty();
    if (!direct && selection.categories().isEmpty()) {
      return;
    }
    final boolean disabled = memories.disabled(board);
    if (disabled && direct) {
      throw ContextSelection.unavailable();
    }
    final MemoryService catalog = memories.forBoard(board);
    final LessonService lessons = disabled ? null : memories.lessonsForBoard(board);
    synchronized (catalog) {
      if (!catalog.listCategories().containsAll(selection.categories())) {
        throw ContextSelection.unavailable();
      }
      for (final CategoryInstructionsDbo item :
          catalog.categoryInstructions(List.copyOf(selection.categories()))) {
        text.append("\nCategory: ").append(item.category()).append("\nInstructions:\n")
            .append(item.markdown()).append('\n');
      }
      if (lessons != null) {
        entries(text, selection, catalog.getMemories(), lessons.display());
      }
    }
  }

  private static void entries(StringBuilder text, ContextSelection selection,
      Set<MemoryDbo> products, List<LessonDbo> lessons) {
    final List<KnowledgeFilter> filters = selection.categories().stream()
        .map(name -> new KnowledgeFilter(name, "")).toList();
    final Set<UUID> missingProducts = new HashSet<>(selection.products());
    final Set<UUID> missingLessons = new HashSet<>(selection.lessons());
    for (final MemoryDbo product : products) {
      final Fields fields = KnowledgeFilter.fields(product);
      if (missingProducts.remove(product.entryId()) || included(filters, fields)) {
        entry(text, "Product knowledge", product.entryId(), fields);
      }
    }
    for (final LessonDbo lesson : lessons) {
      final Fields fields = KnowledgeFilter.fields(lesson);
      if (missingLessons.remove(lesson.entryId()) || included(filters, fields)) {
        entry(text, "Lesson (advisory)", lesson.entryId(), fields);
      }
    }
    if (!missingProducts.isEmpty() || !missingLessons.isEmpty()) {
      throw ContextSelection.unavailable();
    }
  }

  private static boolean included(List<KnowledgeFilter> filters, Fields fields) {
    return filters.stream().anyMatch(filter -> filter.matches(fields));
  }

  private static void entry(StringBuilder text, String kind, UUID id, Fields fields) {
    text.append('\n').append(kind).append(" ").append(id).append(" · ").append(fields.title())
        .append('\n').append(fields.body()).append('\n');
  }
}
