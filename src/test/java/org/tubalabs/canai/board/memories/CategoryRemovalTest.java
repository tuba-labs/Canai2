package org.tubalabs.canai.board.memories;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.junit.jupiter.api.Assertions.assertTimeoutPreemptively;

import com.google.common.jimfs.Configuration;
import com.google.common.jimfs.Jimfs;
import java.io.IOException;
import java.nio.file.FileSystem;
import java.nio.file.Files;
import java.time.Duration;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.tubalabs.canai.board.CardColor;
import org.tubalabs.canai.board.categories.CategoryChange;
import org.tubalabs.canai.board.categories.CategoryReview;
import org.tubalabs.canai.board.knowledge.KnowledgeOrigin;
import org.tubalabs.canai.board.knowledge.KnowledgeVersion;
import org.tubalabs.canai.board.knowledge.LessonDbo;
import org.tubalabs.canai.board.ticket.TicketId;
import org.tubalabs.canai.board.ticket.memory.ConnectedMemoryDbo;
import org.tubalabs.canai.board.ticket.memory.TicketMemoryCategoryDbo;
import org.tubalabs.canai.board.ticket.persistence.TicketRepositoryFixture;
import org.tubalabs.canai.problems.Problem;
import org.tubalabs.canai.tools.CanaiDirectory;

class CategoryRemovalTest extends TicketRepositoryFixture {
  private MemoryService catalog;
  private CategoryRemoval removal;
  private LessonService lessons;
  private FileSystem memory;

  private void seed(List<String> categories, MemoryDbo... entries) throws IOException {
    memory = Jimfs.newFileSystem(Configuration.unix());
    checkout = Files.createDirectory(memory.getPath("/board"));
    final MemoryFiles files = MemoryFiles.products(checkout);
    if (!categories.isEmpty()) {
      files.saveCategories(categories);
    }
    for (final MemoryDbo entry : entries) {
      files.save(files.path(entry.memoryId()), entry);
    }
    open();
    reopen();
  }

  @AfterEach
  void closeBoard() throws IOException {
    if (memory != null) {
      memory.close();
    }
  }

  private void reopen() throws IOException {
    catalog = MemoryService.products(checkout);
    store.resolveCategoriesWith(catalog);
    removal = new CategoryRemoval(store, catalog);
    lessons = new LessonService(checkout, catalog);
  }

  private Optional<String> removeDuringTicketRead(String name, String revision,
      Optional<String> destination) {
    final TicketId unrelated = create().id();
    return store.readSnapshot(unrelated, () -> assertTimeoutPreemptively(Duration.ofSeconds(5),
        () -> removal.remove(name, revision, destination)));
  }

  @Test
  void investigationDeletionChecksLinksAndRequiresAnExplicitChoice() throws IOException {
    final MemoryDbo product = MemoryDbo.draft("policy.md", List.of("UI"), "Policy",
        "Use contrast.");
    seed(List.of("Layout"), product);
    final TicketId id = create().id();
    catalog.saveCategory("Layout", "", "", "Keep spacing.", "#21acbf");
    final CategoryApplication application = new CategoryApplication(store, catalog, true);
    final CategoryChange delete = new CategoryChange(CategoryChange.Action.DELETE,
        null, null, null, null, "Obsolete");
    final CategoryPreview before = application.preview("UI", delete);
    assertThatThrownBy(() -> new CategoryApplication(store, catalog, false).preview("UI", delete))
        .isInstanceOf(IllegalArgumentException.class);
    store.categories().add(id, "UI", "Editor");
    final UUID exchange = UUID.randomUUID();
    assertThatThrownBy(() -> application.apply("UI", delete, new CategoryDecisionDbo(exchange,
        before.expected(), "", "", "", true))).isInstanceOf(MemoryReviewConflict.class);
    final CategoryPreview current = application.preview("UI", delete);
    assertThat(current.selected().tickets()).hasSize(1);
    assertThat(current.selected().products()).hasSize(1);
    assertThatThrownBy(() -> application.apply("UI", delete, new CategoryDecisionDbo(exchange,
        current.expected(), "", "", "", false))).isInstanceOf(IllegalArgumentException.class);
    application.apply("UI", delete, new CategoryDecisionDbo(exchange,
        current.expected(), "", "", "Layout", false));
    catalog.refresh();
    assertThat(store.categoryLinks(id)).hasSize(1);
    assertThat(catalog.find(product.entryId()).orElseThrow().category()).containsExactly("Layout");
    assertThat(removal.review("Layout").instructions()).isEqualTo("Keep spacing.");
    assertThat(removal.review("Layout").color().rgb()).isEqualTo("#21acbf");
    final CategoryPreview last = application.preview("Layout", delete);
    application.apply("Layout", delete, new CategoryDecisionDbo(UUID.randomUUID(),
        last.expected(), "", "", "", true));
    reopen();
    assertThat(catalog.find(product.entryId())).isEmpty();
  }

  @Test
  void movesMergedEntriesWithoutChangingTheirIdentityOrTheDestinationSettings() throws IOException {
    final MemoryDbo product = MemoryDbo.draft("title.md", List.of("Draft"), "Title", "Body")
        .toBuilder().entryId(UUID.randomUUID()).build();
    seed(List.of("Drafts", "Published"), product);
    final TicketId ticket = create().id();
    final KnowledgeOrigin origin = new KnowledgeOrigin(ticket, UUID.randomUUID(), "a".repeat(40));
    final LessonDbo lesson = lessons.create("Advice", "Details", List.of("Draft"),
        Optional.of(origin));
    catalog.saveCategory("Published", "", "", "Keep", CardColor.GREEN.rgb());
    catalog.saveCategory("Drafts", "", "", "Remove", CardColor.BLUE.rgb());
    store.categories().add(ticket, "Draft", "Editor");
    final CategoryConsolidation queue = new CategoryConsolidation(store, catalog);
    final CategoryReview merge = queue.scan().propose("Drafts", "Draft", "Same thing");
    queue.suggest(List.of(merge));
    queue.approve(merge.proposal().id(), "Drafts", "");
    final String revision = removal.review("Drafts").revision();
    assertThatThrownBy(() -> removal.remove("Drafts", revision, Optional.of(" drafts ")))
        .isInstanceOf(IllegalArgumentException.class);
    assertThat(removeDuringTicketRead("Drafts", revision, Optional.of(" published ")))
        .contains("Published");
    reopen();
    assertThat(catalog.listCategories()).containsExactly("Published");
    assertThat(catalog.aliases().targets()).isEmpty();
    assertThat(catalog.categoryColors()).hasSize(1).containsEntry("PUBLISHED", CardColor.GREEN);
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
    reopen();
    final MemoryDbo keep = catalog.createProduct("Keep", List.of("Other"), "Untouched");
    final MemoryDbo product = catalog.createProduct("Rule", List.of("UI"), "Body");
    final LessonDbo lesson = lessons.create("Summary", "Advice", List.of("ui"), Optional.empty());
    final KnowledgeVersion before = catalog.current();
    final CategoryContents contents = removal.review("UI");
    assertThat(contents.products()).containsExactly(product);
    assertThat(contents.lessons()).containsExactly(lesson);
    final TicketId ticket = create().id();
    final ConnectedMemoryDbo link = store.memories().connect(ticket, product.memoryId(), "Editor");
    final TicketMemoryCategoryDbo category = store.categories().add(ticket, "UI", "Editor");
    assertThat(store.unresolvedMemories(catalog)).isEmpty();
    removeDuringTicketRead("UI", contents.revision(), Optional.empty());
    assertThat(catalog.current().snapshot().lessons()).isEmpty();
    assertThat(catalog.getMemories()).containsExactly(keep);
    reopen();
    assertThat(catalog.listCategories()).containsExactly("Other");
    assertThat(lessons.list()).isEmpty();
    assertThat(catalog.getMemories()).containsExactly(keep);
    assertThat(KnowledgeVersion.read(checkout, before.revision())).isEqualTo(before);
    assertThat(store.memories().list(ticket)).containsExactly(link);
    assertThat(store.categories().list(ticket)).containsExactly(category);
    assertThat(store.unresolvedMemories(catalog)).extracting(Problem::problemId)
        .containsExactlyInAnyOrder(ticket + "/memory/" + link.id(),
            ticket + "/category/" + category.id());
  }

  @Test
  void deletesEmptyCategoryDuringTicketRead() throws IOException {
    seed(List.of("Empty", "Other"));
    removeDuringTicketRead("Empty", removal.review("Empty").revision(), Optional.empty());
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
    final MemoryDbo product = catalog.createProduct("Rule", List.of("Original"), "Body");
    removeDuringTicketRead("Original", removal.review("Original").revision(), Optional.of("New"));
    reopen();
    assertThat(catalog.listCategories()).containsExactly("New");
    assertThat(catalog.find(product.entryId())).contains(
        product.toBuilder().category(List.of("New")).build());
    assertThat(lessons.find(lesson.entryId()).orElseThrow().categories()).containsExactly("New");
    assertThat(lessons.byCategory("New")).extracting(LessonDbo::origin).containsExactly(origin);
    removal.remove("New", removal.review("New").revision(), Optional.empty());
    reopen();
    assertThat(lessons.list()).isEmpty();
    assertThat(catalog.listCategories()).isEmpty();
  }

  @Test
  void rejectsChangedContentsAndInvalidDestinationsBeforeWriting() throws IOException {
    final MemoryDbo product = MemoryDbo.draft("rule.md", List.of("UI"), "Rule", "Body");
    seed(List.of(), product);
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
  void stopsInterruptedDeletionWhenAReviewedEntryChanged() throws IOException {
    reopen();
    final MemoryDbo product = catalog.createProduct("Rule", List.of("UI"), "Body");
    final CategoryRemovalFiles files = MemoryFiles.products(checkout).removals();
    files.prepare(new CategoryRemovalDbo("UI", Optional.empty(), catalog.current().revision(),
        "", Optional.empty()));
    catalog.rename(product.entryId(), "Revised");
    assertThatThrownBy(this::reopen).isInstanceOf(IOException.class)
        .hasMessageContaining("Conflicting edits");
    assertThat(files.journal()).exists();
    final MemoryFiles products = MemoryFiles.products(checkout);
    assertThat(products.load().values()).map(catalog.aliases()::product)
        .containsExactly(product.toBuilder().memorySummary("Revised").build());
  }

  @Test
  void resumesAnInterruptedMoveWithoutMovingNewEntries() throws IOException {
    reopen();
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
    final MemoryDbo added = catalog.createProduct("Unreviewed", List.of("New"), "Changed");
    assertThatThrownBy(this::reopen).isInstanceOf(IOException.class)
        .hasMessageContaining("Conflicting edits");
    assertThat(MemoryFiles.products(checkout).load().values()).map(catalog.aliases()::product)
        .containsExactlyInAnyOrder(added, product.toBuilder().category(List.of("New")).build());
  }
}
