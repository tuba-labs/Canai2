package org.tubalabs.canai.board.memories;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class RepositoryMemoryServiceTest {
  @TempDir
  Path checkout;

  @Test
  void previewsOnlyCurrentEntryDraftsWithoutSavingThem() throws IOException {
    final MemoryService service = MemoryService.products(checkout);
    final MemoryDbo entry = service.createProduct("Filters", List.of("Board"), "Saved text");
    assertThat(service.preview(entry.entryId(), entry.revision(), "My\r\ndraft").memory())
        .isEqualTo("My\ndraft");
    assertThat(service.find(entry.entryId())).contains(entry);
    assertThatThrownBy(() -> service.preview(entry.entryId(), entry.revision(), "  "))
        .isInstanceOf(IllegalArgumentException.class);
    service.rename(entry.entryId(), "Updated");
    assertThatThrownBy(() -> service.preview(entry.entryId(), entry.revision(), "Draft"))
        .isInstanceOf(MemoryReviewConflict.class);
    service.deleteMemory(service.find(entry.entryId()).orElseThrow());
    assertThatThrownBy(() -> service.preview(entry.entryId(), entry.revision(), "Draft"))
        .isInstanceOf(MemoryReviewConflict.class);
  }

  @Test
  void keepsLegacyHeadersEditableButMatchesOnlySingleAssignments() throws IOException {
    final Path directory = Files.createDirectories(checkout.resolve(".canai/memories"));
    final String detail = "First line\r\n" + "a".repeat(189);
    Files.writeString(directory.resolve("workflow.md"), "Git, UI\r\n" + detail);
    Files.writeString(directory.resolve("build.md"), "Build\nRun tests.");
    Files.writeString(directory.resolve("uncategorized"), "\nGeneral note.");
    Files.createFile(directory.resolve(".gitkeep"));

    final MemoryService service = MemoryService.open(checkout);

    final MemoryDbo regular = new MemoryDbo("workflow.md", false, List.of("Git", "UI"),
        "First line", detail.replace("\r\n", "\n"));
    assertThat(service.getMemoriesByCategory(List.of("Git", "UI", "Git"))).isEmpty();
    assertThat(service.getMemoriesByCategory(List.of())).isEmpty();
    assertThat(service.listCategories()).containsExactly("Build", "Git", "UI");
    assertThat(service.getMemories()).containsExactlyInAnyOrder(regular,
        new MemoryDbo("build.md", true, List.of("Build"), "Run tests.", "Run tests."),
        new MemoryDbo("uncategorized", true, List.of(), "General note.", "General note."));
    final MemoryDbo fixed = regular.toBuilder().category(List.of("UI")).build();
    service.saveReviewed(fixed, regular.revision());
    assertThat(service.getMemoriesByCategory(List.of("Git", "UI", "UI"))).containsExactly(fixed);
  }

  @Test
  void classifiesSavesAndKeepsEditsAndDeletionsInSyncWithTheCheckout() throws IOException {
    final MemoryService service = MemoryService.open(checkout);
    final Path file = checkout.resolve(".canai/memories/build.md");
    final String fact = "\uD83D\uDCDD".repeat(199);
    final MemoryDbo draft = new MemoryDbo("build.md", false, List.of("Build"), "", fact);

    service.saveMemory(draft);

    assertThat(Files.readString(file)).isEqualTo("Build\n" + fact);
    assertThat(service.getMemories()).containsExactly(
        draft.toBuilder().isFact(true).memorySummary(fact).build());

    final String detail = "First line\n" + "a".repeat(189);
    service.saveMemory(draft.toBuilder().category(List.of("Git")).isFact(true)
        .memory(detail).build());

    assertThat(Files.readString(file)).isEqualTo("Git\n" + detail);
    assertThat(service.getMemories()).containsExactly(
        new MemoryDbo("build.md", false, List.of("Git"), "First line", detail));
    assertThat(service.listCategories()).containsExactly("Git");
    assertThat(MemoryService.open(checkout).getMemories()).isEqualTo(service.getMemories());

    service.deleteMemory(draft);

    assertThat(file).doesNotExist();
    assertThat(service.getMemories()).isEmpty();
    assertThat(MemoryService.open(checkout).getMemories()).isEmpty();
  }

  @Test
  void rejectsInvalidAssignmentsBeforeSavingOrReplacingAProduct() throws IOException {
    final MemoryService catalog = MemoryService.products(checkout);
    final MemoryDbo saved = catalog.createProduct("Rules", List.of("UI"), "Original");
    for (final List<String> invalid : List.of(List.<String>of(), List.of("UI", "Build"),
        List.of("UI", "UI"), List.of("UI, Build"), List.of(" "))) {
      final MemoryDbo edit = saved.toBuilder().category(invalid).build();
      assertThatThrownBy(() -> catalog.createProduct("Other", invalid, "Draft"))
          .isInstanceOf(IllegalArgumentException.class);
      assertThatThrownBy(() -> catalog.saveMemory(edit))
          .isInstanceOf(IllegalArgumentException.class);
      assertThatThrownBy(() -> catalog.saveReviewed(edit, saved.revision()))
          .isInstanceOf(IllegalArgumentException.class);
    }
    catalog.refresh();
    assertThat(catalog.getMemories()).containsExactly(saved);
  }

  @Test
  void persistsEmptyCategoriesAndReusesExistingNames() throws IOException {
    final Path directory = Files.createDirectories(checkout.resolve(".canai/memories"));
    Files.writeString(directory.resolve("workflow.md"), "Build\nRun the tests.");
    final MemoryService service = MemoryService.open(checkout);

    assertThat(service.createOrFindCategory("build"))
        .isEqualTo(new CategoryCreation("Build", false));
    assertThat(service.createOrFindCategory("  Release  notes  "))
        .isEqualTo(new CategoryCreation("Release notes", true));
    assertThat(service.createCategory("release notes")).isEqualTo("Release notes");
    assertThatThrownBy(() -> service.createCategory("Build, Release"))
        .isInstanceOf(IllegalArgumentException.class);
    assertThat(MemoryService.open(checkout).listCategories())
        .containsExactly("Build", "Release notes");
    assertThat(service.getMemoriesByCategory(List.of("Release notes"))).isEmpty();
  }

  @Test
  void aFailedWriteLeavesTheSavedMemoryIntact() throws IOException {
    final MemoryService service = MemoryService.open(checkout);
    final MemoryDbo saved = new MemoryDbo("build.md", true, List.of("Build"), "Run tests.",
        "Run tests.");
    service.saveMemory(saved);

    final MemoryDbo invalid = saved.toBuilder().memory("\uD800").build();
    assertThatThrownBy(() -> service.saveMemory(invalid)).isInstanceOf(UncheckedIOException.class);
    assertThat(service.getMemories()).containsExactly(saved);
    assertThat(Files.readString(checkout.resolve(".canai/memories/build.md")))
        .isEqualTo("Build\nRun tests.");
  }
}
