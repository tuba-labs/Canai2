package org.tubalabs.canai.board.prompts.context;

import static org.assertj.core.api.Assertions.assertThat;

import com.fasterxml.jackson.databind.node.ObjectNode;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.tubalabs.canai.board.knowledge.KnowledgeOrigin;
import org.tubalabs.canai.board.knowledge.KnowledgeSnapshot;
import org.tubalabs.canai.board.knowledge.LessonDbo;
import org.tubalabs.canai.board.memories.MemoryDbo;
import org.tubalabs.canai.board.ticket.TicketId;

class PromptMemoriesTest {
  @Test
  void selectsOnceByCategoryOrLinkAndKeepsOnlyShortProductsInline() {
    final String symbol = Character.toString(0x1F984);
    final List<String> categories = List.of("Board", "Editing");
    final MemoryDbo fact = MemoryDbo.draft("fact.md", categories, symbol.repeat(199));
    final MemoryDbo reference = MemoryDbo.draft("detail.md", categories, symbol.repeat(200));
    final MemoryDbo direct = MemoryDbo.draft("manual.md", List.of(), "Direct");
    final KnowledgeOrigin origin = new KnowledgeOrigin(new TicketId("CA-261218-ULYEVP"),
        UUID.randomUUID(), "test");
    final LessonDbo lesson = new LessonDbo(UUID.randomUUID(), "Check first", "Private body",
        categories, origin);
    final KnowledgeSnapshot snapshot = new KnowledgeSnapshot(Map.of(fact.entryId(), fact,
        reference.entryId(), reference, direct.entryId(), direct), Map.of(lesson.entryId(), lesson));

    final ObjectNode result = PromptMemories.resolve(snapshot, List.of("board", "Editing"),
        Set.of(fact.memoryId(), reference.entryId().toString(), direct.entryId().toString()),
        MemoryDbo.DEFAULT_MAX_FACT_CHARACTERS);

    assertThat(result.at("/productKnowledge/facts")).hasSize(2);
    assertThat(result.at("/productKnowledge/facts").toString()).contains(fact.memory(), "Direct");
    assertThat(result.at("/productKnowledge/references")).hasSize(1);
    assertThat(result.at("/productKnowledge/references/0/id").asText())
        .isEqualTo(reference.entryId().toString());
    assertThat(result.at("/lessons/references")).hasSize(1);
    assertThat(result.at("/lessons/references/0/id").asText())
        .isEqualTo(lesson.entryId().toString());
    assertThat(result.toString()).contains("Check first")
        .doesNotContain(".md", lesson.content(), reference.memory());
  }
}
