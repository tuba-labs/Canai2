package org.tubalabs.canai.board.memories;

import static java.nio.charset.StandardCharsets.UTF_8;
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
import org.tubalabs.canai.board.ticket.TicketDraft;
import org.tubalabs.canai.board.ticket.TicketId;
import org.tubalabs.canai.board.ticket.TicketOptimisticLockingException;
import org.tubalabs.canai.board.ticket.TicketPriority;
import org.tubalabs.canai.board.ticket.boardstate.TicketStatus;
import org.tubalabs.canai.board.ticket.evidence.TicketFilter;
import org.tubalabs.canai.board.ticket.evidence.TicketSearch;
import org.tubalabs.canai.board.ticket.memory.TicketMemoryCategoryDbo;
import org.tubalabs.canai.board.ticket.persistence.TicketRepositoryFixture;
import org.tubalabs.canai.integration.ai.prompts.PromptType;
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
    final UUID exchange = store.prompts().create(running.id(), PromptType.TICKET_CLASSIFICATION,
        ENGINE, "Select prompt", Optional.of(pinned.revision())).id();
    store.readSnapshot(running.id(), () -> {
      assertThatThrownBy(() -> catalog.mergeCategory("prompt", revision, "#112233", "prompts"))
          .isInstanceOf(MemoryReviewConflict.class);
      assertThat(store.categoryLinks(running.id())).isEqualTo(links);
      return null;
    });
    store.readSnapshot(create().id(), () -> {
      assertTimeoutPreemptively(Duration.ofSeconds(5),
          () -> catalog.mergeCategory("prompt", revision, "#112233", "prompts"));
      return null;
    });
    assertThat(store.categories().find(running.id(), "prompts")).isPresent();
    open();
    reopen();
    assertThat(catalog.listCategories()).containsExactly("prompts", "workflow");
    assertThat(catalog.categoryInstructions(List.of("prompts")))
        .containsExactly(new CategoryInstructionsDbo("prompts", "Keep"));
    assertThat(catalog.categoryColors()).containsOnlyKeys("PROMPTS");
    assertThat(catalog.categoryColors().get("PROMPTS").rgb()).isEqualTo("#abcdef");
    assertThat(store.tickets().find(running.id())).contains(running);
    assertThat(store.categoryLinks(running.id())).singleElement().satisfies(link -> {
      assertThat(link).isEqualTo(links.getFirst());
      assertThat(catalog.aliases().canonical(link.categoryId())).isEqualTo("prompts");
      assertThat(link.timestamp()).isEqualTo(links.getFirst().timestamp());
      assertThat(link.userId()).isEqualTo("Editor");
    });
    assertThat(store.prompts().find(running.id(), exchange).orElseThrow().message())
        .isEqualTo("Select prompt");
    assertThat(store.unresolvedMemories(catalog)).isEmpty();
    assertThat(catalog.getMemoriesByCategory(List.of("prompts")))
        .containsExactly(product.toBuilder().category(List.of("prompts")).build());
    assertThat(lessons.byCategory("prompts"))
        .containsExactly(lesson.toBuilder().categories(List.of("prompts"))
            .revision(lessons.find(lesson.entryId()).orElseThrow().revision()).build());
    assertThat(KnowledgeVersion.read(checkout, pinned.revision())).isEqualTo(pinned);
    catalog.mergeCategory("prompts", catalog.categoryInstructions(List.of("prompts"))
        .getFirst().revision(), "#abcdef", "workflow");
    assertThat(catalog.categoryInstructions(List.of("workflow")))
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
    assertThat(catalog.aliases().targets()).isEmpty();
    assertThat(catalog.listCategories()).doesNotContain("prompts");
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
    assertThat(catalog.aliases().targets()).isEmpty();
    Files.delete(plan);
    Files.delete(journal);
    queue.approve(proposal, "prompt", "");
    assertThat(catalog.aliases().targets()).isEmpty();
    assertThat(catalog.listCategories()).doesNotContain("prompts");
  }

  @Test
  void approvesOnceDuringOpenReadAndMovesBothLinks() throws IOException {
    final TicketId unrelated = create().id();
    final TicketDbo archived = create();
    final TicketId active = create().id();
    store.categories().add(active, "prompts", "Editor");
    store.categories().add(archived.id(), "prompts", "Editor");
    store.tickets().saveTicket(archived.toBuilder().status(TicketStatus.DONE).build());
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
    assertThat(catalog.aliases().targets()).isEmpty();
    assertThat(catalog.listCategories()).doesNotContain("prompts");
    assertThat(catalog.categoryInstructions(List.of("prompt")))
        .containsExactly(new CategoryInstructionsDbo("prompt", "Resolved"));
    for (final TicketId ticket : List.of(active, archived.id())) {
      assertThat(store.categories().list(ticket)).extracting(TicketMemoryCategoryDbo::categoryId)
          .containsExactly("prompt");
    }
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
    assertThat(catalog.aliases().targets()).isEmpty();
    assertThat(catalog.listCategories()).doesNotContain("prompts");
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
    assertThat(catalog.aliases().canonical("prompt")).isEqualTo("prompt");
    assertThat(catalog.listCategories()).containsExactly("prompts", "workflow");
  }

  @Test
  void persistsLinksAndEntriesThroughChainedMerges() throws IOException {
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
    assertThat(catalog.aliases().targets()).isEmpty();
    assertThat(catalog.getMemoriesByCategory(List.of("prompts")))
        .containsExactly(product.toBuilder().category(List.of("prompts")).build());
    assertThat(lessons.byCategory("prompts"))
        .containsExactly(lesson.toBuilder().categories(List.of("prompts"))
            .revision(lessons.find(lesson.entryId()).orElseThrow().revision()).build());
    assertThat(store.categoryLinks(active)).containsExactlyInAnyOrderElementsOf(originals);
    assertThat(store.categories().list(active)).extracting(TicketMemoryCategoryDbo::categoryId)
        .containsExactlyInAnyOrder("prompts", "workflow");
    assertThat(store.categories().find(archived.id(), "prompts")).isPresent();
    assertThat(store.unresolvedMemories(catalog)).isEmpty();
    assertThat(new TicketSearch(store).search(new TicketFilter(Optional.empty(),
        Optional.of("prompts"), Optional.empty()), Optional.empty(), 20).tickets()).hasSize(2);
    assertThat(KnowledgeVersion.read(checkout, before.revision())).isEqualTo(before);
    final KnowledgeVersion current = catalog.current();
    assertThat(KnowledgeVersion.read(checkout, current.revision()).aliases().canonical("PROMPT"))
        .isEqualTo("PROMPT");
    catalog.rename(product.entryId(), "Renamed");
    catalog.createCategory("templates");
    final CategoryReview next = queue.scan().propose("templates", "prompts", "Same usage");
    queue.suggest(List.of(next));
    queue.approve(next.proposal().id(), "templates", "");
    reopen();
    assertThat(catalog.find(product.entryId()).orElseThrow().category())
        .containsExactly("templates");
    assertThat(lessons.find(lesson.entryId()).orElseThrow().categories())
        .containsExactly("templates");
    assertThat(catalog.listCategories()).containsExactly("templates", "workflow");
    store.categories().remove(active, "templates");
    assertThat(store.categories().list(active)).extracting(TicketMemoryCategoryDbo::categoryId)
        .containsExactly("workflow");
  }

  @Test
  void registrationStagedBeforeApprovalCannotPublishARetiredLink() throws IOException {
    final UUID proposal = propose().proposal().id();
    final TicketDraft draft = new TicketDraft("Test", "", TicketPriority.HIGH, false, ENGINE,
        ENGINE);
    assertThatThrownBy(() -> store.register(draft, List.of("prompt"), List.of(), List.of(),
        "Editor", List.of(), Optional.empty(), List.of(), Optional.empty(),
        ignored -> queue.approve(proposal, "prompts", "")))
        .isInstanceOf(TicketOptimisticLockingException.class);
    assertThat(store.history().allIds()).isEmpty();
    assertThat(catalog.listCategories()).containsExactly("prompts", "workflow");
  }

  @Test
  void removesLegacyAliasesAndMigratesTheirEntriesAndLinks() throws IOException {
    final MemoryDbo entry = MemoryDbo.draft("old.md", List.of("Legacy"), "Keep this.");
    Files.writeString(checkout.resolve(CanaiDirectory.NAME).resolve("memories/old.md"),
        MemoryFile.write(entry));
    final TicketId id = create().id();
    store.categories().add(id, "Legacy", "Tester");
    store.categories().add(id, "prompt", "Tester");
    final Path directory = checkout.resolve(CanaiDirectory.NAME).resolve("memories/.categories");
    final Path alias = Files.createDirectories(directory)
        .resolve(UUID.nameUUIDFromBytes("LEGACY".getBytes(UTF_8)) + ".alias");
    Files.writeString(alias, "{\"retired\":\"Legacy\",\"survivor\":\"prompt\"}");
    reopen();
    final KnowledgeVersion before = catalog.current();
    assertThat(before.aliases().canonical("Legacy")).isEqualTo("prompt");
    queue.approve(propose().proposal().id(), "prompts", "");
    open();
    reopen();
    assertThat(alias).doesNotExist();
    assertThat(catalog.aliases().targets()).isEmpty();
    assertThat(catalog.find(entry.entryId()).orElseThrow().category()).containsExactly("prompts");
    assertThat(store.categories().list(id)).extracting(TicketMemoryCategoryDbo::categoryId)
        .containsExactly("prompts");
    assertThat(KnowledgeVersion.read(checkout, before.revision())).isEqualTo(before);
  }

  @Test
  void suppressesBothDirectionsUntilRelevantEvidenceChanges() throws IOException {
    final LessonDbo lesson = lessons.create("Summary", "Text", List.of("prompt"), Optional.empty());
    final UUID proposal = propose().proposal().id();
    final CategoryAliases before = catalog.aliases();
    store.readSnapshot(create().id(), () -> {
      assertTimeoutPreemptively(Duration.ofSeconds(5), () -> queue.reject(proposal));
      return null;
    });
    assertThatThrownBy(() -> queue.approve(proposal, "prompt", ""))
        .isInstanceOf(MemoryReviewConflict.class);
    reopen();
    assertThat(catalog.aliases()).isEqualTo(before);
    assertThat(lessons.list()).containsExactly(lesson);
    final CategoryReview stale = queue.scan().propose("workflow", "prompts", "Overlap");
    queue.suggest(List.of(stale));
    catalog.saveCategory("workflow", "", "", "New", "#112233");
    assertThatThrownBy(() -> queue.approve(stale.proposal().id(), "prompts", ""))
        .isInstanceOf(MemoryReviewConflict.class);
    reopen();
    assertThat(catalog.aliases()).isEqualTo(before);
    assertThat(catalog.categoryColors().get("WORKFLOW").rgb()).isEqualTo("#112233");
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
    assertThat(catalog.aliases().targets()).isEmpty();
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
    assertThat(catalog.categoryInstructions(List.of("prompts")))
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
    final TicketId first = create().id();
    final TicketId second = create().id();
    store.categories().add(first, "prompts", "Already moved");
    store.categories().add(second, "prompt", "Editor");
    final MemoryDbo product = catalog.createProduct("Rule", List.of("prompt"), "Keep");
    final LessonDbo lesson = lessons.create("Tip", "Advice", List.of("prompt"), Optional.empty());
    final CategoryInstructionFiles files = MemoryFiles.products(checkout).instructions();
    files.merges().prepare(new CategoryMergeDbo(new CategoryInstructionsDbo("prompt", "One"),
        new CategoryInstructionsDbo("prompts", "Two"), "Resolved\n").toBuilder()
        .version(catalog.current().revision()).retiredColor("").build());
    files.save(new CategoryInstructionsDbo(catalog.aliases().reference("prompts"), "Resolved\n"));
    reopen();
    reopen();
    assertThat(catalog.categoryInstructions(List.of("prompts")))
        .containsExactly(new CategoryInstructionsDbo("prompts", "Resolved\n"));
    assertThat(files.load()).hasSize(1);
    assertThat(files.merges().pending()).isEmpty();
    for (final TicketId id : List.of(first, second)) {
      assertThat(store.categories().list(id)).extracting(TicketMemoryCategoryDbo::categoryId)
          .containsExactly("prompts");
    }
    assertThat(catalog.find(product.entryId()).orElseThrow().category()).containsExactly("prompts");
    assertThat(lessons.find(lesson.entryId()).orElseThrow().categories())
        .containsExactly("prompts");
  }

  private CategoryReview propose() throws IOException {
    final CategoryReview review = queue.scan().propose("prompts", "prompt", "Same usage");
    assertThat(queue.suggest(List.of(review))).isOne();
    return queue.pending().getFirst();
  }
}
