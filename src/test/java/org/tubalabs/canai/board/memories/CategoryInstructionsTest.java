package org.tubalabs.canai.board.memories;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.tubalabs.canai.board.CardColor;
import org.tubalabs.canai.board.knowledge.LessonDbo;

class CategoryInstructionsTest {
  @Test
  void persistsColorsIndependentlyAndRejectsStaleEdits(@TempDir Path board) throws IOException {
    final MemoryService catalog = MemoryService.products(board);
    catalog.createCategory("Build");
    catalog.saveCategoryInstructions("Build", "Check logs.", "");
    catalog.saveCategoryColor("Build", Optional.of(CardColor.BLUE), Optional.empty());
    final MemoryService reopened = MemoryService.products(board);
    assertThat(reopened.categoryColors()).containsEntry("BUILD", CardColor.BLUE);
    assertThatThrownBy(() -> reopened.saveCategoryColor(
        "Build", Optional.empty(), Optional.empty()))
        .isInstanceOf(MemoryReviewConflict.class);
    reopened.saveCategoryColor("Build", Optional.empty(), Optional.of(CardColor.BLUE));
    catalog.refreshProducts();
    assertThat(catalog.categoryColors()).isEmpty();
    assertThat(catalog.categoryInstructions(List.of("Build")).getFirst().markdown())
        .isEqualTo("Check logs.");
  }

  @Test
  void rechecksBothFieldsAgainstDiskBeforePublishingEither(@TempDir Path board) throws IOException {
    final MemoryService editor = MemoryService.products(board);
    editor.createCategory("UI");
    final MemoryService other = MemoryService.products(board);
    editor.saveCategory("UI", "", "", "Review focus", "#2AB345");
    assertThatThrownBy(() -> other.saveCategory("UI", "", "#2ab345", "Old", "#000000"))
        .isInstanceOf(MemoryReviewConflict.class);
    final String revision = other.categoryInstructions(List.of("UI")).getFirst().revision();
    assertThatThrownBy(() -> other.saveCategory("UI", revision, "", "Old", ""))
        .isInstanceOf(MemoryReviewConflict.class);
    final MemoryService reopened = MemoryService.products(board);
    assertThat(reopened.categoryColors().get("UI").rgb()).isEqualTo("#2ab345");
    assertThat(reopened.categoryInstructions(List.of("UI")).getFirst().markdown())
        .isEqualTo("Review focus");
    reopened.saveCategory("UI", revision, "#2ab345", "", "");
    editor.refresh();
    assertThat(editor.categoryColors()).isEmpty();
    assertThat(editor.categoryInstructions(List.of("UI")).getFirst().markdown()).isEmpty();
  }

  @Test
  void preservesLegacyNamesAndMarkdownAcrossReopenAndRefresh(@TempDir Path board,
      @TempDir Path other) throws IOException {
    final Path directory = Files.createDirectories(board.resolve(".canai/memories"));
    final Path legacy = directory.resolve(".categories.yml");
    final String names = "categories: [UI, Testing]\n";
    Files.writeString(legacy, names);
    final MemoryService catalog = MemoryService.products(board);
    assertThat(catalog.categoryInstructions(catalog.listCategories()))
        .extracting(CategoryInstructionsDbo::markdown).containsOnly("");
    final String body = "\n  **Check**  \n\n    ${ticket.title} ✓\n\n";
    catalog.saveCategoryInstructions("UI", body, "");
    assertThat(Files.readString(legacy)).contains(catalog.aliases().reference("UI"),
        catalog.aliases().reference("Testing")).doesNotContain("UI", "Testing");
    catalog.createCategory("Storage");
    final MemoryService reopened = MemoryService.products(board);
    final CategoryInstructionsDbo saved = new CategoryInstructionsDbo("UI", body);
    assertThat(reopened.categoryInstructions(List.of("ui", "ＵＩ"))).containsExactly(saved);
    assertThat(reopened.getMemories()).isEmpty();
    final MemoryService separate = MemoryService.products(other);
    separate.createCategory("UI");
    assertThat(separate.categoryInstructions(List.of("UI")))
        .extracting(CategoryInstructionsDbo::markdown).containsExactly("");
    assertThatThrownBy(() -> reopened.saveCategoryInstructions("UI", "Lost edit", ""))
        .isInstanceOf(MemoryReviewConflict.class);
    reopened.saveCategoryInstructions("UI", "  \n", saved.revision());
    catalog.refresh();
    assertThat(catalog.listCategories()).containsExactly("Storage", "Testing", "UI");
    assertThat(catalog.categoryInstructions(List.of("UI")))
        .extracting(CategoryInstructionsDbo::markdown).containsExactly("");
  }

  @Test
  void discoversBothKnowledgeSourcesAndKeepsConfiguredCategoriesEditable(@TempDir Path board)
      throws IOException {
    final MemoryService catalog = MemoryService.products(board);
    catalog.createProduct("Policy", List.of("Visual design"), "Product rule");
    final LessonService lessons = new LessonService(board, catalog);
    final LessonDbo lesson = lessons.create("Keyboard", "Advice", List.of("Accessibility"),
        Optional.empty());
    catalog.saveCategoryInstructions("Visual design", "Use hierarchy.", "");
    catalog.saveCategoryInstructions("Accessibility", "Check focus.", "");
    lessons.delete(lesson.entryId());
    final MemoryService reopened = MemoryService.products(board);
    assertThat(reopened.listCategories()).containsExactly("Accessibility", "Visual design");
    assertThat(reopened.categoryInstructions(List.of("Visual  Design", "Accessibility")))
        .extracting(CategoryInstructionsDbo::markdown)
        .containsExactly("Check focus.", "Use hierarchy.");
    assertThatThrownBy(() -> reopened.saveCategoryInstructions("Unknown", "Draft", ""))
        .isInstanceOf(MemoryReviewConflict.class);
  }
}
