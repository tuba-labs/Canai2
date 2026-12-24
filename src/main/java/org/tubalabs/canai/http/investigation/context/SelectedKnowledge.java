package org.tubalabs.canai.http.investigation.context;

import java.io.IOException;
import java.util.List;
import org.tubalabs.canai.board.knowledge.KnowledgeSnapshot;
import org.tubalabs.canai.board.memories.CategoryInstructionsDbo;
import org.tubalabs.canai.board.memories.MemoryService;
import org.tubalabs.canai.board.prompts.context.PromptMemories;

final class SelectedKnowledge {
  private SelectedKnowledge() {
  }

  static void append(StringBuilder text, MemoryService catalog, KnowledgeSnapshot snapshot,
      ContextSelection selection, int factLimit) throws IOException {
    if (!snapshot.products().keySet().containsAll(selection.products())
        || !snapshot.lessons().keySet().containsAll(selection.lessons())) {
      throw ContextSelection.unavailable();
    }
    synchronized (catalog) {
      if (!catalog.listCategories().containsAll(selection.categories())) {
        throw ContextSelection.unavailable();
      }
      for (final CategoryInstructionsDbo item :
          catalog.categoryInstructions(List.copyOf(selection.categories()))) {
        text.append("\nCategory: ").append(item.category()).append("\nInstructions:\n")
            .append(item.markdown()).append('\n');
      }
    }
    text.append(PromptMemories.selection(snapshot, selection.categories(), selection.products(),
        selection.lessons(), factLimit));
  }
}
