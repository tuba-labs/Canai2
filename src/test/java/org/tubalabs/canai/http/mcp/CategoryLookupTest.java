package org.tubalabs.canai.http.mcp;

import static org.assertj.core.api.Assertions.assertThat;

import com.fasterxml.jackson.databind.node.JsonNodeFactory;
import com.fasterxml.jackson.databind.node.ObjectNode;
import java.io.IOException;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import org.junit.jupiter.api.Test;
import org.tubalabs.canai.board.categories.CategoryReview;
import org.tubalabs.canai.board.knowledge.KnowledgeVersion;
import org.tubalabs.canai.board.memories.CategoryConsolidation;
import org.tubalabs.canai.board.memories.LessonService;
import org.tubalabs.canai.board.memories.MemoryService;
import org.tubalabs.canai.board.ticket.persistence.TicketRepositoryFixture;

class CategoryLookupTest extends TicketRepositoryFixture {
  @Test
  void searchesOnlyThePersistedNameInEachRevision() throws IOException {
    final MemoryService catalog = MemoryService.products(checkout);
    catalog.createProduct("Product", List.of("prompt"), "Rule");
    new LessonService(checkout, catalog).create("Lesson", "Tip", List.of("prompts"),
        Optional.empty());
    final String before = catalog.current().revision();
    final CategoryConsolidation queue = new CategoryConsolidation(store, catalog);
    final CategoryReview pair = queue.scan().propose("prompts", "prompt", "Same use");
    queue.suggest(List.of(pair));
    queue.approve(pair.proposal().id(), "prompts", "");
    assertThat(search(before, "prompt")).contains("Product").doesNotContain("Rule", "Lesson");
    assertThat(search(catalog.current().revision(), "PROMPT")).doesNotContain("Product", "Lesson");
    assertThat(search(catalog.current().revision(), "prompts")).contains("Product", "Lesson");
  }

  private String search(String revision, String category) throws IOException {
    final KnowledgeVersion version = KnowledgeVersion.read(checkout, revision);
    final KnowledgeResults results = new KnowledgeResults(version);
    final ObjectNode page = JsonNodeFactory.instance.objectNode();
    results.fill(page, KnowledgeTool.SEARCH_KNOWLEDGE, Map.of("category", category));
    return page.toString();
  }
}
