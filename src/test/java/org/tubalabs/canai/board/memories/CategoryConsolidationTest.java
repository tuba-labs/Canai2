package org.tubalabs.canai.board.memories;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.awaitility.Awaitility.await;
import static org.junit.jupiter.api.Assertions.assertTimeoutPreemptively;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.FutureTask;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.tubalabs.canai.board.categories.CategoryChange;
import org.tubalabs.canai.board.categories.CategoryReview;
import org.tubalabs.canai.board.knowledge.KnowledgeOrigin;
import org.tubalabs.canai.board.knowledge.KnowledgeVersion;
import org.tubalabs.canai.board.knowledge.LessonDbo;
import org.tubalabs.canai.board.ticket.TicketDbo;
import org.tubalabs.canai.board.ticket.TicketId;
import org.tubalabs.canai.board.ticket.boardstate.TicketStatus;
import org.tubalabs.canai.board.ticket.evidence.TicketFilter;
import org.tubalabs.canai.board.ticket.evidence.TicketSearch;
import org.tubalabs.canai.board.ticket.memory.TicketMemoryCategoryDbo;
import org.tubalabs.canai.board.ticket.persistence.TicketRepositoryFixture;
import org.tubalabs.canai.tools.CanaiDirectory;

class CategoryConsolidationTest extends TicketRepositoryFixture {
  private MemoryService catalog;
  private CategoryConsolidation queue;
  private LessonService lessons;

  @BeforeEach
  void setup() throws IOException {
    reopen();
    catalog.createCategory("prompt");
    catalog.createCategory("prompts");
    catalog.createCategory("workflow");
  }

  private void reopen() throws IOException {
    catalog = MemoryService.products(checkout);
    store.resolveCategoriesWith(catalog);
    queue = new CategoryConsolidation(store, catalog);
    lessons = new LessonService(checkout, catalog);
  }

  @Test
  void directMergeKeepsRunningTicketAndDestinationSettings() throws IOException {
    final TicketDbo running = store.tickets().saveTicket(create().toBuilder()
        .status(TicketStatus.RUNNING)
        .ticketSubState(Optional.of(TicketStatus.RUNNING.substate().IMPLEMENTING)).build());
    store.categories().add(running.id(), "prompt", "Editor");
    final List<TicketMemoryCategoryDbo> links = store.categoryLinks(running.id());
    catalog.saveCategory("prompt", "", "", "Discard", "#112233");
    catalog.saveCategory("prompts", "", "", "Keep", "#abcdef");
    final MemoryDbo product = catalog.createProduct("Rule", List.of("prompt"), "Body");
    final LessonDbo lesson = lessons.create("Advice", "Text", List.of("prompt"), Optional.empty());
    final KnowledgeVersion pinned = catalog.current();
    final String revision = catalog.categoryInstructions(List.of("prompt")).getFirst().revision();
    store.readSnapshot(running.id(), () -> {
      assertTimeoutPreemptively(Duration.ofSeconds(5),
          () -> catalog.mergeCategory("prompt", revision, "#112233", "prompts"));
      return null;
    });
    assertThat(store.categories().find(running.id(), "prompts")).isPresent();
    open();
    reopen();
    assertThat(catalog.listCategories()).containsExactly("prompts", "workflow");
    assertThat(catalog.categoryInstructions(List.of("prompt", "prompts")))
        .containsExactly(new CategoryInstructionsDbo("prompts", "Keep"));
    assertThat(catalog.categoryColors()).containsOnlyKeys("PROMPTS");
    assertThat(catalog.categoryColors().get("PROMPTS").rgb()).isEqualTo("#abcdef");
    assertThat(store.tickets().find(running.id())).contains(running);
    assertThat(store.categoryLinks(running.id())).isEqualTo(links);
    assertThat(store.unresolvedMemories(catalog)).isEmpty();
    assertThat(catalog.getMemoriesByCategory(List.of("prompts")))
        .containsExactly(product.toBuilder().category(List.of("prompts")).build());
    assertThat(lessons.byCategory("prompts"))
        .containsExactly(lesson.toBuilder().categories(List.of("prompts")).build());
    assertThat(KnowledgeVersion.read(checkout, pinned.revision())).isEqualTo(pinned);
    catalog.mergeCategory("prompts", catalog.categoryInstructions(List.of("prompts"))
        .getFirst().revision(), "#abcdef", "workflow");
    assertThat(catalog.categoryInstructions(List.of("prompt")))
        .containsExactly(new CategoryInstructionsDbo("workflow", ""));
    assertThat(store.categories().find(running.id(), "workflow")).isPresent();
  }

  @Test
  void directMergeRejectsStaleSourceSettingsAndRetiredTargets() throws IOException {
    catalog.saveCategory("prompt", "", "", "Changed", "#123456");
    final String revision = catalog.categoryInstructions(List.of("prompt")).getFirst().revision();
    assertThatThrownBy(() -> catalog.mergeCategory("prompt", "", "#123456", "prompts"))
        .isInstanceOf(MemoryReviewConflict.class);
    assertThatThrownBy(() -> catalog.mergeCategory("prompt", revision, "", "prompts"))
        .isInstanceOf(MemoryReviewConflict.class);
    catalog.mergeCategory("prompts", "", "", "workflow");
    assertThatThrownBy(() -> catalog.mergeCategory("prompt", revision, "#123456", "prompts"))
        .isInstanceOf(MemoryReviewConflict.class);
    assertThatThrownBy(() -> catalog.mergeCategory("prompts", "", "", "prompt"))
        .isInstanceOf(MemoryReviewConflict.class);
    assertThat(catalog.listCategories()).containsExactly("prompt", "workflow");
  }

  @Test
  void investigationMergeUsesReviewedLinksDuringAnOpenRead() throws IOException {
    final TicketId unrelated = create().id();
    final CategoryApplication application = new CategoryApplication(store, catalog, true);
    final CategoryChange merge = new CategoryChange(CategoryChange.Action.MERGE,
        "Use examples.", "#21acbf", "prompts", "prompt", "Same usage");
    final String before = application.preview("prompt", merge).expected();
    store.categories().add(create().id(), "prompts", "Editor");
    final UUID exchange = UUID.randomUUID();
    assertThatThrownBy(() -> application.apply("prompt", merge,
        new CategoryDecisionDbo(exchange, before, "prompt", "", "", false)))
        .isInstanceOf(MemoryReviewConflict.class);
    final String current = application.preview("prompt", merge).expected();
    store.readSnapshot(unrelated, () -> {
      assertTimeoutPreemptively(Duration.ofSeconds(5), () -> application.apply("prompt", merge,
          new CategoryDecisionDbo(exchange, current, "prompt", "", "", false)));
      return null;
    });
    reopen();
    assertThat(catalog.aliases().canonical("prompts")).isEqualTo("prompt");
    assertThat(catalog.categoryInstructions(List.of("prompt")))
        .containsExactly(new CategoryInstructionsDbo("prompt", "Use examples."));
    assertThat(new CategoryRemoval(store, catalog).review("prompt").color().rgb())
        .isEqualTo("#21acbf");
  }

  @Test
  void refusesAnInterruptedTicketPublicationUntilRecovery() throws IOException {
    final TicketId ticket = create().id();
    final UUID proposal = propose().proposal().id();
    final Path journal = checkout.resolve(CanaiDirectory.NAME).resolve(".ticket-work")
        .resolve(ticket.value());
    final Path plan = Files.createFile(Files.createDirectories(journal).resolve("plan.yml"));
    assertThatThrownBy(() -> queue.approve(proposal, "prompt", ""))
        .isInstanceOf(IOException.class).hasMessageContaining("interrupted ticket write");
    assertThat(catalog.aliases()).isEqualTo(CategoryAliases.NONE);
    Files.delete(plan);
    Files.delete(journal);
    queue.approve(proposal, "prompt", "");
    assertThat(catalog.aliases().canonical("prompts")).isEqualTo("prompt");
  }

  @Test
  void approvesOnceDuringOpenReadAndPreservesBothOriginalLinks() throws IOException {
    final TicketId unrelated = create().id();
    final TicketDbo archived = create();
    final TicketId active = create().id();
    store.categories().add(active, "prompts", "Editor");
    store.categories().add(archived.id(), "prompts", "Editor");
    store.tickets().saveTicket(archived.toBuilder().status(TicketStatus.DONE).build());
    final List<TicketMemoryCategoryDbo> first = store.categoryLinks(active);
    final List<TicketMemoryCategoryDbo> second = store.categoryLinks(archived.id());
    catalog.saveCategoryInstructions("prompt", "One", "");
    catalog.saveCategoryInstructions("prompts", "Two", "");
    final UUID proposal = propose().proposal().id();
    store.readSnapshot(unrelated, () -> {
      assertTimeoutPreemptively(Duration.ofSeconds(5),
          () -> queue.approve(proposal, "prompt", "Resolved"));
      return null;
    });
    open();
    reopen();
    assertThat(catalog.aliases().canonical("prompts")).isEqualTo("prompt");
    assertThat(catalog.categoryInstructions(List.of("prompts", "prompt")))
        .containsExactly(new CategoryInstructionsDbo("prompt", "Resolved"));
    assertThat(store.categoryLinks(active)).isEqualTo(first);
    assertThat(store.categoryLinks(archived.id())).isEqualTo(second);
  }

  @Test
  void approvesWhileUnrelatedTicketUpdateOwnsItsWriteLock() throws IOException {
    final TicketDbo unrelated = create();
    final UUID proposal = propose().proposal().id();
    store.readConsistently(unrelated.id(), () -> {
      assertTimeoutPreemptively(Duration.ofSeconds(5), () -> queue.approve(proposal, "prompt", ""));
      return store.tickets().saveTicket(unrelated.toBuilder().title("Updated").build());
    });
    open();
    reopen();
    assertThat(store.metadata(unrelated.id()).title()).isEqualTo("Updated");
    assertThat(catalog.aliases().canonical("prompts")).isEqualTo("prompt");
  }

  @Test
  void overlappingApprovalCannotOverwriteTheFirstDecision() throws Exception {
    final UUID first = propose().proposal().id();
    final CategoryReview other = queue.scan().propose("workflow", "prompt", "Same usage");
    queue.suggest(List.of(other));
    final CategoryConsolidation concurrent = new CategoryConsolidation(store, catalog);
    final FutureTask<Void> second = new FutureTask<>(() -> {
      concurrent.approve(other.proposal().id(), "workflow", "");
      return null;
    });
    synchronized (catalog) {
      final Thread worker = Thread.ofPlatform().daemon().start(second);
      await().until(() -> worker.getState() == Thread.State.BLOCKED);
      queue.approve(first, "prompts", "");
    }
    assertThatThrownBy(() -> second.get(5, TimeUnit.SECONDS))
        .isInstanceOf(ExecutionException.class).hasCauseInstanceOf(MemoryReviewConflict.class);
    reopen();
    assertThat(catalog.aliases().canonical("prompt")).isEqualTo("prompts");
    assertThat(catalog.listCategories()).containsExactly("prompts", "workflow");
  }

  @Test
  void resolvesHistoricalLinksAndEntriesThroughChainedMerges() throws IOException {
    final TicketDbo archived = create();
    final TicketId active = create().id();
    for (final String name : List.of("prompt", "prompts", "workflow")) {
      store.categories().add(active, name, "Editor");
    }
    store.categories().add(archived.id(), "Prompt", "Editor");
    store.tickets().saveTicket(archived.toBuilder().status(TicketStatus.DONE).build());
    final MemoryDbo product = catalog.createProduct("Title", List.of("prompt"), "Keep text.");
    final KnowledgeOrigin origin = new KnowledgeOrigin(active, UUID.randomUUID(), "a".repeat(40));
    final LessonDbo lesson = lessons.create("Advice", "Details", List.of("prompt"),
        Optional.of(origin));
    final KnowledgeVersion before = catalog.current();
    final List<TicketMemoryCategoryDbo> originals = store.categoryLinks(active);
    final CategoryReview review = propose();
    assertThat(review.other().tickets()).hasSize(2);
    assertThat(review.other().products()).hasSize(1);
    assertThat(review.other().lessons()).hasSize(1);
    assertThat(catalog.current()).isEqualTo(before);
    queue.approve(review.proposal().id(), "prompts", "");
    open();
    reopen();
    assertThat(queue.pending()).isEmpty();
    assertThat(catalog.listCategories()).containsExactly("prompts", "workflow");
    assertThat(catalog.createCategory(" ＰＲＯＭＰＴ ")).isEqualTo("prompts");
    assertThat(catalog.getMemoriesByCategory(List.of("Prompt")))
        .containsExactly(product.toBuilder().category(List.of("prompts")).build());
    assertThat(lessons.byCategory("prompt"))
        .containsExactly(lesson.toBuilder().categories(List.of("prompts")).build());
    assertThat(store.categoryLinks(active)).isEqualTo(originals);
    assertThat(store.categories().list(active)).extracting(TicketMemoryCategoryDbo::categoryId)
        .containsExactlyInAnyOrder("prompts", "workflow");
    assertThat(store.categories().find(archived.id(), "prompts")).isPresent();
    assertThat(store.unresolvedMemories(catalog)).isEmpty();
    assertThat(new TicketSearch(store).search(new TicketFilter(Optional.empty(),
        Optional.of("prompt"), Optional.empty()), Optional.empty(), 20).tickets()).hasSize(2);
    assertThat(KnowledgeVersion.read(checkout, before.revision())).isEqualTo(before);
    final KnowledgeVersion current = catalog.current();
    assertThat(KnowledgeVersion.read(checkout, current.revision()).aliases().canonical("PROMPT"))
        .isEqualTo("prompts");
    catalog.rename(product.entryId(), "Renamed");
    catalog.createCategory("templates");
    final CategoryReview next = queue.scan().propose("templates", "prompts", "Same usage");
    queue.suggest(List.of(next));
    queue.approve(next.proposal().id(), "templates", "");
    reopen();
    assertThat(catalog.createProduct("New", List.of("prompt"), "New text.").category())
        .containsExactly("templates");
    assertThat(lessons.create("New", "Body", List.of("prompts"), Optional.empty()).categories())
        .containsExactly("templates");
    store.categories().remove(active, "prompt");
    assertThat(store.categories().list(active)).extracting(TicketMemoryCategoryDbo::categoryId)
        .containsExactly("workflow");
  }

  @Test
  void suppressesBothDirectionsUntilRelevantEvidenceChanges() throws IOException {
    final LessonDbo lesson = lessons.create("Summary", "Text", List.of("prompt"), Optional.empty());
    final UUID proposal = propose().proposal().id();
    store.readSnapshot(create().id(), () -> {
      assertTimeoutPreemptively(Duration.ofSeconds(5), () -> queue.reject(proposal));
      return null;
    });
    assertThatThrownBy(() -> queue.approve(proposal, "prompt", ""))
        .isInstanceOf(MemoryReviewConflict.class);
    reopen();
    catalog.createProduct("Other", List.of("workflow"), "Unrelated.");
    lessons.update(lesson.entryId(), "Summary", "Text", List.of("prompt"));
    final CategoryReview reversed = queue.scan().propose("prompt", "prompts", "New reason");
    assertThat(queue.suggest(List.of(reversed))).isZero();
    assertThat(queue.pending()).isEmpty();
    lessons.update(lesson.entryId(), "Summary", "Changed", List.of("prompt"));
    assertThat(propose().proposal().id()).isNotNull();
  }

  @Test
  void rejectsStaleAndInvalidDecisionsBeforeAnyMutation() throws IOException {
    catalog.saveCategoryInstructions("prompt", "One", "");
    catalog.saveCategoryInstructions("prompts", "Two", "");
    final UUID id = propose().proposal().id();
    assertThatThrownBy(() -> queue.approve(id, "workflow", "Text"))
        .isInstanceOf(IllegalArgumentException.class);
    assertThatThrownBy(() -> queue.approve(id, "prompt", "  "))
        .isInstanceOf(IllegalArgumentException.class);
    final MemoryService other = MemoryService.products(checkout);
    other.saveCategoryInstructions("prompt", "Changed",
        other.categoryInstructions(List.of("prompt")).getFirst().revision());
    assertThatThrownBy(() -> queue.approve(id, "prompts", "Resolved"))
        .isInstanceOf(MemoryReviewConflict.class);
    final UUID next = propose().proposal().id();
    other.createProduct("Unreviewed", List.of("prompt"), "New knowledge.");
    assertThatThrownBy(() -> queue.approve(next, "prompts", "Resolved"))
        .isInstanceOf(MemoryReviewConflict.class);
    final TicketDbo archived = create();
    store.categories().add(archived.id(), "prompt", "Editor");
    store.tickets().saveTicket(archived.toBuilder().status(TicketStatus.DONE).build());
    final UUID linked = propose().proposal().id();
    store.categories().remove(archived.id(), "prompt");
    assertThatThrownBy(() -> queue.approve(linked, "prompts", "Resolved"))
        .isInstanceOf(MemoryReviewConflict.class);
    final UUID unlinked = propose().proposal().id();
    store.categories().add(create().id(), "prompt", "Editor");
    assertThatThrownBy(() -> queue.approve(unlinked, "prompts", "Resolved"))
        .isInstanceOf(MemoryReviewConflict.class);
    assertThat(catalog.aliases()).isEqualTo(CategoryAliases.NONE);
    assertThat(catalog.categoryInstructions(List.of("prompt", "prompts")))
        .extracting(CategoryInstructionsDbo::markdown).containsExactly("Changed", "Two");
  }

  @Test
  void carriesSingleInstructionsAndRejectsOverlappingStaleReviews() throws IOException {
    catalog.saveCategoryInstructions("prompt", "Apply once.", "");
    catalog.createCategory("templates");
    final CategoryReview other = queue.scan().propose("templates", "prompts", "Same usage");
    final CategoryReview first = propose();
    queue.suggest(List.of(other));
    queue.approve(first.proposal().id(), "prompts", "Ignore this unreviewed edit");
    assertThatThrownBy(() -> queue.approve(other.proposal().id(), "templates", ""))
        .isInstanceOf(MemoryReviewConflict.class);
    reopen();
    assertThat(catalog.categoryInstructions(List.of("prompt", "prompts")))
        .containsExactly(new CategoryInstructionsDbo("prompts", "Apply once."));
    assertThatThrownBy(() -> queue.scan().propose("templates", "templates", "Same name"))
        .isInstanceOf(IllegalArgumentException.class);
    assertThatThrownBy(() -> queue.scan().propose("prompts", "unknown", "New name"))
        .isInstanceOf(IllegalArgumentException.class);
  }

  @Test
  void replaysInterruptedApprovalAfterSurvivorWasWritten() throws IOException {
    catalog.saveCategoryInstructions("prompt", "One", "");
    catalog.saveCategoryInstructions("prompts", "Two", "");
    final CategoryInstructionFiles files = MemoryFiles.products(checkout).instructions();
    files.merges().prepare(new CategoryMergeDbo(new CategoryInstructionsDbo("prompt", "One"),
        new CategoryInstructionsDbo("prompts", "Two"), "Resolved\n"));
    files.save(new CategoryInstructionsDbo("prompts", "Resolved\n"));
    reopen();
    reopen();
    assertThat(catalog.categoryInstructions(List.of("prompt", "prompts")))
        .containsExactly(new CategoryInstructionsDbo("prompts", "Resolved\n"));
    assertThat(files.load()).hasSize(1);
  }

  private CategoryReview propose() throws IOException {
    final CategoryReview review = queue.scan().propose("prompts", "prompt", "Same usage");
    assertThat(queue.suggest(List.of(review))).isOne();
    return queue.pending().getFirst();
  }
}
