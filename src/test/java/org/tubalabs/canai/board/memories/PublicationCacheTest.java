package org.tubalabs.canai.board.memories;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.api.io.TempDir;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.tubalabs.canai.board.knowledge.KnowledgeBatch;
import org.tubalabs.canai.board.knowledge.KnowledgeChange;
import org.tubalabs.canai.board.knowledge.KnowledgeConflict;
import org.tubalabs.canai.board.knowledge.KnowledgeOrigin;
import org.tubalabs.canai.board.knowledge.KnowledgeVersion;
import org.tubalabs.canai.board.knowledge.LessonDbo;
import org.tubalabs.canai.board.ticket.TicketDbo;
import org.tubalabs.canai.board.ticket.TicketId;
import org.tubalabs.canai.board.ticket.TicketPriority;
import org.tubalabs.canai.board.ticket.boardstate.TicketStatus;
import org.tubalabs.canai.board.ticket.persistence.TicketGitRepoStorage;
import org.tubalabs.canai.board.ticket.persistence.records.ChildRecords;
import org.tubalabs.canai.board.ticket.work.TicketMergeDbo;
import org.tubalabs.canai.integration.ai.EngineChoice;
import org.tubalabs.canai.integration.git.MergeRefs;
import org.tubalabs.canai.tools.CanaiDirectory;

@ExtendWith(MockitoExtension.class)
class PublicationCacheTest {
  private final TicketId id = new TicketId("CA-261218-ABC234");
  private final EngineChoice engine = new EngineChoice("fixture", null, null);
  private final TicketDbo ticket = new TicketDbo(id, 1, "Example", "", TicketPriority.LOW,
      TicketStatus.RUNNING, Optional.empty(), engine, engine, false,
      OffsetDateTime.parse("2026-12-18T00:00:00Z"), Optional.empty(), 0, "");
  private final TicketGitRepoStorage store = mock(TicketGitRepoStorage.class);
  @Mock
  private ChildRecords<TicketMergeDbo> merges;
  private final UUID exchange = UUID.randomUUID();
  private final String source = "a".repeat(40);
  private final String verified = "b".repeat(40);

  @TempDir
  Path board;
  private RepositoryMemoryService products;
  private MemorySuggestionService reviews;
  private LessonService lessons;

  @BeforeEach
  void open() throws IOException {
    products = (RepositoryMemoryService) MemoryService.products(board);
    reviews = MemorySuggestionService.open(board, products);
    lessons = new LessonService(board, products);
    when(store.merges()).thenReturn(merges);
    checkpoint(exchange);
  }

  private TicketMergeDbo checkpointFor(UUID revision) {
    final MergeRefs refs = new MergeRefs("canai/" + id, source, "test", "c".repeat(40),
        Optional.empty());
    return TicketMergeDbo.builder().ticketId(id).id(TicketMergeDbo.key(id))
        .source(source).inputs(Optional.of(refs)).verified(Optional.of(verified))
        .knowledgeExchange(Optional.of(revision)).build();
  }

  private void checkpoint(UUID revision) {
    final TicketMergeDbo merge = checkpointFor(revision);
    when(merges.find(id, TicketMergeDbo.key(id))).thenReturn(Optional.of(merge));
    when(store.reviewEvidence(id, 1)).thenReturn(Optional.of(merge));
  }

  private KnowledgeBatch batch() throws IOException {
    return new KnowledgeBatch(id, exchange, reviews.snapshot().revisions(),
        List.of(new KnowledgeChange.Create("Rule", "Review me", List.of("UI"))),
        List.of(new KnowledgeChange.Create("Tip", "Advice", List.of("QA"))), List.of());
  }

  @Test
  void readersKeepCompleteSnapshotsAcrossPublicationAndApproval() throws Exception {
    final MemoryCache original = products.cache();
    final LessonService.View initial = lessons.view();
    final CountDownLatch staged = new CountDownLatch(1);
    final CountDownLatch commit = new CountDownLatch(1);
    when(store.beginManualTest(ticket, Optional.empty())).thenAnswer(call -> {
      staged.countDown();
      assertThat(commit.await(10, TimeUnit.SECONDS)).isTrue();
      return ticket;
    });
    try (final ExecutorService workers = Executors.newVirtualThreadPerTaskExecutor()) {
      final Future<TicketDbo> result = workers.submit(() ->
          reviews.beginManualTest(store, ticket, batch()));
      try {
        assertThat(staged.await(10, TimeUnit.SECONDS)).isTrue();
        assertThat(products.cache()).isSameAs(original);
        assertThat(reviews.pending(id)).isEmpty();
        assertThat(lessons.list()).isEmpty();
        assertThat(products.listCategories()).isEmpty();
      } finally {
        commit.countDown();
      }
      assertThat(result.get(10, TimeUnit.SECONDS)).isSameAs(ticket);
    }
    final MemoryCache published = products.cache();
    assertThat(initial.categories()).isEmpty();
    assertThat(initial.lessons()).isEmpty();
    assertThat(lessons.view().categories()).containsExactly("QA");
    assertThat(original.lessons().list()).isEmpty();
    assertThat(original.reviews().pending()).isEmpty();
    assertThat(published.lessons().list()).hasSize(1);
    assertThat(published.categories()).containsExactly("QA");
    final MemorySuggestionDbo pending = published.reviews().pending().getFirst();
    final KnowledgeVersion before = products.current();
    assertThat(before.snapshot().products()).isEmpty();
    reviews.accept(pending.id(), "", new MemoryReview.Edit(MemoryReview.Mode.NEW,
        "Review me", false));
    assertThat(published.reviews().history()).isEmpty();
    assertThat(published.all()).isEmpty();
    final KnowledgeVersion accepted = products.current();
    assertThat(accepted.origins()).containsEntry(pending.entryId(), pending.origin().orElseThrow());
    assertThat(accepted.snapshot().products()).containsOnlyKeys(pending.entryId());
    assertThat(KnowledgeVersion.read(board, before.revision())).isEqualTo(before);
    assertThat(MemoryService.products(board).current()).isEqualTo(accepted);
  }

  @Test
  void acceptingAnUpdateAsAdviceKeepsTheProductAndAttributesOnlyTheLesson() throws IOException {
    final MemoryDbo product = products.createProduct("Schedule", List.of("UI"), "Friday.");
    final KnowledgeChange.Update update = new KnowledgeChange.Update(product.entryId(),
        "Verify the schedule", "Check on Monday.", "Testing", List.of(), List.of());
    final KnowledgeBatch batch = new KnowledgeBatch(id, exchange, reviews.snapshot().revisions(),
        List.of(update), List.of(), List.of());
    reviews.beginManualTest(store, ticket, batch);
    final MemorySuggestionDbo item = reviews.pending(id).getFirst().suggestion();
    final MemoryReview.Edit edit = new MemoryReview.Edit(MemoryReview.Mode.MERGE,
        "Advance the clock to Monday.", true);
    assertThatThrownBy(() -> reviews.acceptAsLesson(item.id(), item.ticket(), "stale", edit))
        .isInstanceOf(MemoryReviewConflict.class);
    assertThat(reviews.pending(id).getFirst().suggestion()).isEqualTo(item);
    assertThat(lessons.list()).isEmpty();
    reviews.acceptAsLesson(item.id(), item.ticket(), product.revision(), edit);
    final KnowledgeVersion saved = MemoryService.products(board).current();
    assertThat(saved).isEqualTo(products.current());
    assertThat(saved.snapshot().products()).containsOnlyKeys(product.entryId())
        .containsEntry(product.entryId(), product);
    assertThat(saved.origins()).isEmpty();
    assertThat(saved.snapshot().lessons().values()).singleElement().satisfies(lesson -> {
      assertThat(lesson.entryId()).isNotEqualTo(product.entryId());
      assertThat(lesson.summary()).isEqualTo(update.summary());
      assertThat(lesson.content()).isEqualTo(edit.body());
      assertThat(lesson.categories()).containsExactly("Testing");
      assertThat(lesson.origin()).isEqualTo(item.origin().orElseThrow());
    });
    assertThat(reviews.counts().get(id)).isEqualTo(new MemorySuggestionService.Counts(1, 1));
    assertThat(reviews.history()).singleElement().satisfies(review -> {
      assertThat(review.proposal()).isEqualTo(item.proposal());
      assertThat(review.asLesson()).isTrue();
      assertThat(review.publication().orElseThrow().result().entryId())
          .isIn(saved.snapshot().lessons().keySet());
    });
  }

  @Test
  void failedMarkerWriteExposesNothingUntilRecovery() throws IOException {
    final Path marker = Files.createDirectories(board.resolve(CanaiDirectory.NAME)
        .resolve("knowledge").resolve(exchange.toString()).resolve("published"));
    final KnowledgeVersion original = products.current();
    assertThatThrownBy(() -> reviews.beginManualTest(store, ticket, batch()))
        .isInstanceOf(IOException.class);
    assertThat(products.current()).isSameAs(original);
    assertThat(reviews.queue().size()).isZero();
    assertThat(lessons.list()).isEmpty();
    Files.delete(marker);
    reviews.recover(store);
    reviews.recover(store);
    assertThat(reviews.pending(id)).hasSize(1);
    assertThat(lessons.list()).hasSize(1);
    assertThat(products.current().categories()).containsExactly("QA");
  }

  @Test
  void recoversPendingRemovalOnceAndSkipsOnlyContradictorySuggestions() throws IOException {
    final LessonDbo lesson = lessons.create("Clock", "Force a scheduled run.",
        List.of("QA"), Optional.empty());
    final KnowledgeChange.Remove removal = new KnowledgeChange.Remove(lesson.entryId(),
        "Timer retired.", "No automatic runs remain.", "Scheduling change");
    final KnowledgeBatch batch = new KnowledgeBatch(id, exchange, reviews.snapshot().revisions(),
        List.of(), List.of(removal), List.of());
    final Path marker = Files.createDirectories(board.resolve(CanaiDirectory.NAME)
        .resolve("knowledge").resolve(exchange.toString()).resolve("published"));
    assertThatThrownBy(() -> reviews.beginManualTest(store, ticket, batch))
        .isInstanceOf(IOException.class);
    assertThat(reviews.pending(id)).isEmpty();
    Files.delete(marker);
    final MemoryService restarted = MemoryService.products(board);
    final MemorySuggestionService queue = restarted.suggestions(board);
    queue.recover(store);
    queue.recover(store);
    assertThat(queue.pending(id)).singleElement().satisfies(review ->
        assertThat(review.suggestion().removal()).isTrue());
    final KnowledgeChange.Update update = new KnowledgeChange.Update(lesson.entryId(), "Changed",
        "New check", "QA", List.of(), List.of());
    for (final KnowledgeChange conflict : List.of(removal, update)) {
      final UUID next = UUID.randomUUID();
      checkpoint(next);
      final KnowledgeBatch retry = new KnowledgeBatch(id, next, batch.revisions(),
          List.of(), List.of(conflict), List.of());
      queue.validate(retry);
      queue.beginManualTest(store, ticket, retry);
      assertThat(queue.pending(id)).singleElement().satisfies(review ->
          assertThat(review.suggestion().origin().orElseThrow().exchange()).isEqualTo(exchange));
    }
    assertThat(queue.snapshot().lessons()).containsOnlyKeys(lesson.entryId())
        .containsEntry(lesson.entryId(), lesson);
  }

  @Test
  void pendingUpdateWinsOverTicketRemovalWithoutLosingOtherSuggestions() throws IOException {
    final MemoryDbo product = products.createProduct("Schedule", List.of("UI"), "Friday.");
    final KnowledgeChange.Remove removal = new KnowledgeChange.Remove(product.entryId(),
        "Immediate delivery", "No weekly report", "Updated brief");
    final KnowledgeBatch batch = new KnowledgeBatch(id, exchange, reviews.snapshot().revisions(),
        List.of(removal), batch().lessons(), List.of());
    reviews.validate(batch);
    final UUID pending = reviews.submit(new MemoryProposal.Update(product.memoryId(), List.of(),
        List.of(), "Monday."), Optional.empty());
    reviews.beginManualTest(store, ticket, batch);
    assertThat(reviews.pending(id)).isEmpty();
    assertThat(reviews.snapshot().products()).containsEntry(product.entryId(), product);
    assertThat(reviews.snapshot().lessons()).hasSize(1);
    assertThat(reviews.queue().size()).isOne();
    reviews.reject(pending);
    assertThat(reviews.queue().size()).isZero();
  }

  @Test
  void recoveryRechecksPendingTargetsBeforePublishingOtherLessons() throws IOException {
    final MemoryDbo product = products.createProduct("Schedule", List.of("UI"), "Friday.");
    final KnowledgeChange.Remove removal = new KnowledgeChange.Remove(product.entryId(),
        "Immediate delivery", "No weekly report", "Updated brief");
    final KnowledgeBatch batch = new KnowledgeBatch(id, exchange, reviews.snapshot().revisions(),
        List.of(removal), batch().lessons(), List.of());
    final Path marker = Files.createDirectories(board.resolve(CanaiDirectory.NAME)
        .resolve("knowledge").resolve(exchange.toString()).resolve("published"));
    assertThatThrownBy(() -> reviews.beginManualTest(store, ticket, batch))
        .isInstanceOf(IOException.class);
    Files.delete(marker);
    final UUID conflict = reviews.submit(new MemoryProposal.Update(product.memoryId(), List.of(),
        List.of(), "Monday."), Optional.empty());
    reviews.recover(store);
    assertThat(marker).doesNotExist();
    assertThat(reviews.snapshot().lessons()).isEmpty();
    assertThat(reviews.snapshot().products()).containsEntry(product.entryId(), product);
    reviews.reject(conflict);
    reviews.recover(store);
    assertThat(marker).isRegularFile();
    assertThat(reviews.snapshot().lessons()).hasSize(1);
    assertThat(reviews.pending(id)).hasSize(1);
  }

  @Test
  void recoveryDefersAnUpdateThatWouldOverwriteAPendingRemoval() throws IOException {
    final LessonDbo lesson = lessons.create("Timer", "Advance clock.", List.of("QA"),
        Optional.empty());
    final KnowledgeChange.Update update = new KnowledgeChange.Update(lesson.entryId(), "Changed",
        "New check", "QA", List.of(), List.of());
    final KnowledgeBatch batch = new KnowledgeBatch(id, exchange, reviews.snapshot().revisions(),
        List.of(), List.of(update), List.of());
    final Path marker = Files.createDirectories(board.resolve(CanaiDirectory.NAME)
        .resolve("knowledge").resolve(exchange.toString()).resolve("published"));
    assertThatThrownBy(() -> reviews.beginManualTest(store, ticket, batch))
        .isInstanceOf(IOException.class);
    Files.delete(marker);
    final KnowledgeChange.Remove removal = new KnowledgeChange.Remove(lesson.entryId(),
        "Timer retired.", "No automatic runs remain.", "Scheduling change");
    reviews.propose(UUID.randomUUID(), batch.revisions(), List.of(), List.of(removal));
    reviews.recover(store);
    assertThat(marker).doesNotExist();
    assertThat(reviews.snapshot().lessons()).containsEntry(lesson.entryId(), lesson);
    assertThat(reviews.queue().size()).isOne();
  }

  @Test
  void newerPublicationsSupersedeOnlyEditsAndDeletionsBasedOnOlderRevisions() throws IOException {
    reviews.beginManualTest(store, ticket, batch());
    final UUID lesson = lessons.list().getFirst().entryId();
    final UUID update = UUID.randomUUID();
    checkpoint(update);
    final KnowledgeBatch next = new KnowledgeBatch(id, update, reviews.snapshot().revisions(),
        List.of(), List.of(new KnowledgeChange.Update(lesson, "Next", "Next published", "Build",
            List.of(), List.of())), List.of());
    reviews.validate(next);
    final LessonDbo edit = lessons.update(lesson, "Edit", "Manual edit", List.of("Edit"));
    products.refresh();
    assertThat(lessons.find(lesson)).contains(edit);
    reviews.beginManualTest(store, ticket, next);
    assertThat(lessons.find(lesson).orElseThrow().revision()).isEqualTo(update);
    products.refresh();
    assertThat(lessons.find(lesson).orElseThrow().revision()).isEqualTo(update);
    assertThat(lessons.find(lesson).orElseThrow().content()).isEqualTo("Next published");
    assertThatThrownBy(() -> reviews.beginManualTest(store, ticket, next))
        .isInstanceOf(KnowledgeConflict.class).hasMessageContaining("already been published");
    lessons.delete(lesson);
    products.refresh();
    assertThat(lessons.list()).isEmpty();

    final KnowledgeOrigin origin = new KnowledgeOrigin(id, UUID.randomUUID(), source);
    final LessonDbo incoming = new LessonDbo(lesson, "Latest", "Recovered", List.of("Git"), origin);
    final KnowledgeFiles files = new KnowledgeFiles(board);
    files.save(incoming);
    files.prepare(new KnowledgePublicationDbo(origin, 1, verified, 3));
    when(store.reviewEvidence(id, 1)).thenReturn(Optional.of(checkpointFor(origin.exchange())));
    reviews.recover(store);
    assertThat(lessons.list()).containsExactly(incoming);
    assertThat(products.listCategories()).containsExactly("Git");
    assertThat(lessons.update(lesson, "Manual", "Last edit", List.of("UI")).origin())
        .isEqualTo(origin);
    products.refresh();
    assertThat(lessons.byCategory("ui")).extracting(LessonDbo::content)
        .containsExactly("Last edit");
  }
}
