package org.tubalabs.canai.http.knowledge;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.tubalabs.canai.board.knowledge.LessonDbo;
import org.tubalabs.canai.board.memories.CategoryAliases;
import org.tubalabs.canai.board.memories.MemoryDbo;

class KnowledgeFilterTest {
  private final MemoryDbo entry = MemoryDbo.draft("example.md", List.of("Board"), "Keep C++.")
      .toBuilder().title("Labels").memorySummary("Language options").build();
  private final LessonDbo lesson = LessonDbo.builder().entryId(UUID.randomUUID())
      .revision(UUID.randomUUID()).categories(List.of("Board")).summary("Check labels")
      .content("Test the C++ option.").build();

  @Test
  void matchesLiteralTextAcrossTitlesSummariesAndBodies() {
    assertThat(new KnowledgeFilter(null, "LABEL").matches(entry)).isTrue();
    assertThat(new KnowledgeFilter("", " language ").matches(entry)).isTrue();
    assertThat(new KnowledgeFilter("", "label").matches(lesson)).isTrue();
    for (final String text : List.of(" ", " C++ ", "c++")) {
      final KnowledgeFilter filter = new KnowledgeFilter("board", text);
      assertThat(filter.matches(entry)).isTrue();
      assertThat(filter.matches(lesson)).isTrue();
    }
    assertThat(new KnowledgeFilter("", ".*").matches(entry)).isFalse();
    assertThat(new KnowledgeFilter("Other", "label").matches(lesson)).isFalse();
  }

  @Test
  void resolvesMergedCategoriesAndKeepsAmbiguousEntriesInTheUnfilteredList() {
    final CategoryAliases aliases = new CategoryAliases(Map.of("OLD", "Board"));
    final KnowledgeFilter filter = new KnowledgeFilter(" old ", "label")
        .resolve(aliases, List.of("Board"));
    assertThat(filter.matches(entry)).isTrue();
    assertThat(filter.matches(lesson)).isTrue();
    final MemoryDbo legacy = entry.toBuilder().category(List.of("Board", "UI")).build();
    assertThat(filter.matches(legacy)).isFalse();
    assertThat(new KnowledgeFilter(null, null).matches(legacy)).isTrue();
  }
}
