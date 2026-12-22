package org.tubalabs.canai.board.memories;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.io.IOException;
import java.nio.file.Files;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.tubalabs.canai.board.CardColor;
import org.tubalabs.canai.board.categories.CategoryReview;
import org.tubalabs.canai.board.knowledge.KnowledgeOrigin;
import org.tubalabs.canai.board.knowledge.KnowledgeVersion;
import org.tubalabs.canai.board.knowledge.LessonDbo;
import org.tubalabs.canai.board.ticket.TicketId;
import org.tubalabs.canai.board.ticket.persistence.TicketRepositoryFixture;
import org.tubalabs.canai.tools.CanaiDirectory;

class CategoryRemovalTest extends TicketRepositoryFixture {
  private MemoryService catalog;
  private CategoryRemoval removal;
  private LessonService lessons;

  @BeforeEach
  void reopen() throws IOException {
    catalog = MemoryService.products(checkout);
    store.resolveCategoriesWith(catalog);
    removal = new CategoryRemoval(store, catalog);
    lessons = new LessonService(checkout, catalog);
  }

  @Test
  void movesMergedEntriesWithoutChangingTheirIdentityOrTheDestinationSettings() throws IOException {
    final TicketId ticket = create().id();
    final KnowledgeOrigin origin = new KnowledgeOrigin(ticket, UUID.randomUUID(), "a".repeat(40));
    final MemoryDbo product = catalog.createProduct("Title", List.of("Draft"), "Body");
    final LessonDbo lesson = lessons.create("Advice", "Details", List.of("Draft"),
        Optional.of(origin));
    catalog.createCategory("Drafts");
    catalog.createCategory("Published");
    catalog.saveCategoryInstructions("Published", "Keep", "");
    catalog.saveCategoryInstructions("Drafts", "Remove", "");
    catalog.saveCategoryColor("Drafts", Optional.of(CardColor.BLUE), Optional.empty());
    store.categories().add(ticket, "Draft", "Editor");
    final CategoryConsolidation queue = new CategoryConsolidation(store, catalog);
    final CategoryReview merge = queue.scan().propose("Drafts", "Draft", "Same thing");
    queue.suggest(List.of(merge));
    queue.approve(merge.proposal().id(), "Drafts", "");
    final String revision = removal.review("Drafts").revision();
    assertThatThrownBy(() -> removal.remove("Drafts", revision, Optional.of(" draft ")))
        .isInstanceOf(IllegalArgumentException.class);
    assertThat(removal.remove("Drafts", revision, Optional.of(" published ")))
        .contains("Published");
    reopen();
    assertThat(catalog.listCategories()).containsExactly("Published");
    assertThat(catalog.aliases()).isEqualTo(CategoryAliases.NONE);
    assertThat(catalog.categoryColors()).isEmpty();
    assertThat(catalog.categoryInstructions(List.of("Drafts", "Published")))
        .extracting(CategoryInstructionsDbo::markdown).containsExactly("", "Keep");
    assertThat(catalog.find(product.entryId())).contains(
        product.toBuilder().category(List.of("Published")).build());
    final LessonDbo moved = lessons.find(lesson.entryId()).orElseThrow();
    assertThat(moved.revision()).isNotEqualTo(lesson.revision());
    assertThat(moved).isEqualTo(lesson.toBuilder().categories(List.of("Published"))
        .revision(moved.revision()).build());
    assertThat(store.categoryLinks(ticket)).hasSize(1);
    assertThat(store.unresolvedMemories(catalog)).hasSize(1);
  }

  @Test
  void deletesOnlyTheReviewedEntriesAndKeepsEarlierSnapshots() throws IOException {
    final MemoryDbo keep = catalog.createProduct("Keep", List.of("Other"), "Untouched");
    final MemoryDbo product = catalog.createProduct("Rule", List.of("UI"), "Body");
    final LessonDbo lesson = lessons.create("Summary", "Advice", List.of("ui"), Optional.empty());
    final KnowledgeVersion before = catalog.current();
    final CategoryContents contents = removal.review("UI");
    assertThat(contents.products()).containsExactly(product);
    assertThat(contents.lessons()).containsExactly(lesson);
    removal.remove("UI", contents.revision(), Optional.empty());
    assertThat(catalog.current().snapshot().lessons()).isEmpty();
    assertThat(catalog.getMemories()).containsExactly(keep);
    reopen();
    assertThat(catalog.listCategories()).containsExactly("Other");
    assertThat(lessons.list()).isEmpty();
    assertThat(catalog.getMemories()).containsExactly(keep);
    assertThat(KnowledgeVersion.read(checkout, before.revision())).isEqualTo(before);
    catalog.createCategory("Empty");
    removal.remove("Empty", removal.review("Empty").revision(), Optional.empty());
    reopen();
    assertThat(catalog.listCategories()).containsExactly("Other");
  }

  @Test
  void movesAndThenDeletesPublishedLessonsAcrossRestarts() throws IOException {
    final KnowledgeOrigin origin = new KnowledgeOrigin(create().id(), UUID.randomUUID(),
        "a".repeat(40));
    final KnowledgeFiles knowledge = new KnowledgeFiles(checkout);
    final KnowledgePublicationDbo publication = new KnowledgePublicationDbo(origin, 1,
        "b".repeat(40), 1);
    final LessonDbo lesson = new LessonDbo(UUID.randomUUID(), "Summary", "Body",
        List.of("Original"), origin);
    knowledge.save(lesson);
    knowledge.prepare(publication);
    knowledge.publish(publication);
    reopen();
    removal.remove("Original", removal.review("Original").revision(), Optional.of("New"));
    reopen();
    assertThat(lessons.byCategory("New")).extracting(LessonDbo::origin).containsExactly(origin);
    removal.remove("New", removal.review("New").revision(), Optional.empty());
    reopen();
    assertThat(lessons.list()).isEmpty();
    assertThat(catalog.listCategories()).isEmpty();
  }

  @Test
  void rejectsChangedContentsAndInvalidDestinationsBeforeWriting() throws IOException {
    final MemoryDbo product = catalog.createProduct("Rule", List.of("UI"), "Body");
    final String revision = removal.review("UI").revision();
    for (final String target : List.of("  ", " ui ", "a,b")) {
      assertThatThrownBy(() -> removal.remove("UI", revision, Optional.of(target)))
          .isInstanceOf(IllegalArgumentException.class);
    }
    final MemoryService other = MemoryService.products(checkout);
    other.saveCategoryInstructions("UI", "New rule", "");
    assertThatThrownBy(() -> removal.remove("UI", revision, Optional.empty()))
        .isInstanceOf(MemoryReviewConflict.class);
    final String edited = removal.review("UI").revision();
    other.createProduct("Another", List.of("UI"), "Unreviewed");
    assertThatThrownBy(() -> removal.remove("UI", edited, Optional.of("New")))
        .isInstanceOf(MemoryReviewConflict.class);
    assertThat(catalog.listCategories()).containsExactly("UI");
    assertThat(catalog.getMemories()).contains(product).hasSize(2);
  }

  @Test
  void guardsLegacyEntriesSharedWithOtherCategories() throws IOException {
    Files.writeString(Files.createDirectories(checkout.resolve(CanaiDirectory.NAME)
        .resolve("memories")).resolve("old.md"), "UI, Other\nKeep");
    reopen();
    final CategoryContents reviewed = removal.review("UI");
    assertThat(reviewed.ambiguous()).isTrue();
    assertThatThrownBy(() -> removal.remove("UI", reviewed.revision(), Optional.empty()))
        .isInstanceOf(MemoryReviewConflict.class);
    assertThat(catalog.find("old.md")).isPresent();
  }

  @Test
  void resumesAnInterruptedMoveWithoutMovingNewEntries() throws IOException {
    final MemoryDbo product = catalog.createProduct("Rule", List.of("UI"), "Body");
    final LessonDbo lesson = lessons.create("Summary", "Advice", List.of("UI"), Optional.empty());
    final CategoryRemovalFiles files = MemoryFiles.products(checkout).removals();
    files.prepare(new CategoryRemovalDbo("UI", Optional.of("New"), catalog.current().revision(),
        "", Optional.empty()));
    final LessonDbo moved = lessons.update(lesson.entryId(), "Summary", "Advice", List.of("New"));
    reopen();
    reopen();
    assertThat(lessons.list()).containsExactly(moved);
    assertThat(catalog.listCategories()).containsExactly("New");
    assertThat(catalog.find(product.entryId()).orElseThrow().category()).containsExactly("New");
    files.prepare(new CategoryRemovalDbo("New", Optional.empty(), catalog.current().revision(),
        "", Optional.empty()));
    catalog.createProduct("Unreviewed", List.of("New"), "Changed");
    assertThatThrownBy(this::reopen).isInstanceOf(IOException.class)
        .hasMessageContaining("Conflicting edits");
    assertThat(catalog.getMemories()).hasSize(2);
  }
}
