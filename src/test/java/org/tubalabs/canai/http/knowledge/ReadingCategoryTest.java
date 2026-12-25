package org.tubalabs.canai.http.knowledge;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;
import java.util.Set;
import org.junit.jupiter.api.Test;
import org.tubalabs.canai.board.memories.CategoryInstructionsDbo;
import org.tubalabs.canai.board.memories.MemoryDbo;

class ReadingCategoryTest {
  @Test
  void countsEachProductOnceAndUsesAnExistingUncategorizedSection() {
    final MemoryDbo first = MemoryDbo.draft("a.md", List.of("UI"), "Alpha");
    final MemoryDbo second = MemoryDbo.draft("b.md", List.of("ui"), "Beta");
    final MemoryDbo legacy = new MemoryDbo("c.md", true, List.of("UI", "API"), "C", "Body");
    final MemoryDbo explicit = MemoryDbo.draft("d.md", List.of("Uncategorized"), "D");
    final List<ReadingCategory> sections = ReadingCategory.group(List.of(
        new CategoryInstructionsDbo("API", "Read first"),
        new CategoryInstructionsDbo("UI", ""),
        new CategoryInstructionsDbo("Uncategorized", "Sort later")),
        Set.of(explicit, legacy, second, first));
    assertThat(sections).containsExactly(
        new ReadingCategory("API", "Read first", List.of(), true),
        new ReadingCategory("UI", "", List.of(first, second), true),
        new ReadingCategory("Uncategorized", "Sort later", List.of(legacy, explicit), true));
    assertThat(CategoryCounts.forReader(sections, 4)).containsExactly(
        new CategoryCounts("", "All categories", 3, 1),
        new CategoryCounts("0", "API", 0, 0),
        new CategoryCounts("1", "UI", 1, 1),
        new CategoryCounts("2", "Uncategorized", 2, 0));
  }

  @Test
  void emptyReaderStillHasAnAllCategoriesRow() {
    assertThat(CategoryCounts.forReader(List.of(), 199))
        .containsExactly(new CategoryCounts("", "All categories", 0, 0));
  }

  @Test
  void removesTicketLinksAndIdsFromEveryExportedField() {
    final String id = "CA-261220-ABC234";
    final MemoryDbo entry = MemoryDbo.draft("old.md", List.of("UI"), "Rule " + id,
        "See https://internal.example/r/team/tickets/" + id);
    final HandbookChapter result = HandbookChapter.from(
        new ReadingCategory("Topic " + id, "See " + id, List.of(entry), true));
    assertThat(result).isEqualTo(new HandbookChapter("Topic [ticket]", "See [ticket]",
        List.of(new HandbookChapter.Entry("Rule [ticket]", "See [ticket]"))));
  }
}
