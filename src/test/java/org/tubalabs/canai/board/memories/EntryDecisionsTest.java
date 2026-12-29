package org.tubalabs.canai.board.memories;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.io.IOException;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.NullSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.tubalabs.canai.board.knowledge.KnowledgeBatch;
import org.tubalabs.canai.board.knowledge.KnowledgeChange;
import org.tubalabs.canai.board.knowledge.KnowledgeChange.Remove;
import org.tubalabs.canai.board.knowledge.KnowledgeConflict;
import org.tubalabs.canai.board.knowledge.KnowledgeSnapshot;
import org.tubalabs.canai.board.knowledge.LessonDbo;
import org.tubalabs.canai.board.memories.EntryDecision.Action;
import org.tubalabs.canai.board.ticket.TicketDbo;
import org.tubalabs.canai.board.ticket.boardstate.TicketStatus;
import org.tubalabs.canai.board.ticket.persistence.TicketRepositoryFixture;

class EntryDecisionsTest extends TicketRepositoryFixture {
  private final UUID exchange = UUID.randomUUID();
  private MemoryService products;
  private LessonService lessons;
  private MemorySuggestionService reviews;
  private MemoryDbo product;
  private LessonDbo lesson;
  private KnowledgeSnapshot original;

  @BeforeEach
  void prepare() throws IOException {
    products = MemoryService.products(checkout);
    lessons = new LessonService(checkout, products);
    reviews = products.suggestions(checkout);
    product = products.createProduct("Friday", List.of("Calendar"), "Deliver on Friday.");
    lesson = lessons.create("Timer", "Force a scheduled run.", List.of("Testing"),
        Optional.empty());
    original = reviews.snapshot();
  }

  private Remove remove(UUID id) {
    return new Remove(id, "Immediate delivery", "No timer remains.", "Brief section 4");
  }

  private EntryDecision pendingRemoval() throws IOException {
    reviews.propose(exchange, original.revisions(), List.of(remove(product.entryId())), List.of());
    return new EntryDecision(reviews.pendingChat(exchange).getFirst().id(), Action.REMOVE,
        product.revision(), Optional.empty(), Optional.of(exchange));
  }

  @Test
  void protectsCurrentAndArchivedLinksIncludingFilenames() throws IOException {
    final TicketDbo ticket = create();
    final EntryDecision choice = pendingRemoval();
    store.memories().connect(ticket.id(), product.memoryId(), "Tester");
    blocked(choice, "linked");
    store.memories().disconnect(ticket.id(), product.memoryId());
    store.memories().connect(ticket.id(), product.entryId().toString(), "Tester");
    store.tickets().saveTicket(ticket.toBuilder()
        .status(TicketStatus.DONE).build());
    assertThat(archived(ticket.id())).exists();
    blocked(choice, "linked");
    assertThat(reviews.snapshot()).isEqualTo(original);
  }

  @Test
  void unknownRemovalTargetsCannotBecomeNewEntriesOrQueuePartialReviews() throws IOException {
    final List<KnowledgeChange> valid = List.of(remove(product.entryId()));
    final List<KnowledgeChange> unknown = List.of(remove(UUID.randomUUID()));
    final KnowledgeBatch batch = new KnowledgeBatch(create().id(), exchange, original.revisions(),
        valid, unknown, List.of());
    assertThatThrownBy(() -> reviews.validate(batch)).isInstanceOf(KnowledgeConflict.class);
    assertThatThrownBy(() -> reviews.propose(exchange, original.revisions(), valid, unknown))
        .isInstanceOf(KnowledgeConflict.class);
    assertThat(reviews.queue().size()).isZero();
    assertThat(reviews.snapshot()).isEqualTo(original);
  }

  @Test
  void rejectsMixedWrongKindStaleAndConflictingBatchesBeforeQueuingAnything() throws IOException {
    final Remove removal = remove(product.entryId());
    final Remove advice = remove(lesson.entryId());
    final Map<UUID, String> versions = original.revisions();
    assertThatThrownBy(() -> reviews.propose(exchange, versions, List.of(advice), List.of(removal)))
        .isInstanceOf(KnowledgeConflict.class);
    assertThatThrownBy(() -> reviews.propose(exchange,
        Map.of(product.entryId(), product.revision()), List.of(removal), List.of(advice)))
        .isInstanceOf(KnowledgeConflict.class);
    final KnowledgeChange.Update update = new KnowledgeChange.Update(product.entryId(), "Title",
        "Content", "Calendar", List.of(), List.of());
    for (final KnowledgeChange other : List.of(removal, update)) {
      assertThatThrownBy(() -> reviews.propose(exchange, versions,
          List.of(removal, other), List.of(advice))).isInstanceOf(KnowledgeConflict.class);
      assertThatThrownBy(() -> new KnowledgeBatch(create().id(), exchange, versions,
          List.of(other), List.of(removal), List.of())).isInstanceOf(KnowledgeConflict.class);
    }
    assertThat(reviews.queue().size()).isZero();
    assertThat(reviews.snapshot()).isEqualTo(original);
  }

  @Test
  void ticketCanProceedWhileCompetingChatReviewsStillRequireResolution() throws IOException {
    final EntryDecision choice = pendingRemoval();
    final MemoryService other = MemoryService.products(checkout);
    final MemorySuggestionService reopened = other.suggestions(checkout);
    final UUID ticketExchange = UUID.randomUUID();
    final KnowledgeBatch batch = new KnowledgeBatch(create().id(), ticketExchange,
        original.revisions(), List.of(remove(product.entryId())),
        List.of(new KnowledgeChange.Create("New", "Advice", List.of("Testing"))), List.of());
    reopened.validate(batch);
    assertThat(reopened.pendingChat(exchange)).extracting(MemorySuggestionDbo::id)
        .containsExactly(choice.id());
    assertThatThrownBy(() -> reopened.propose(UUID.randomUUID(), original.revisions(),
        List.of(remove(product.entryId())), List.of())).isInstanceOf(KnowledgeConflict.class);
    reopened.submit(new MemoryProposal.Update(product.memoryId(), List.of(), List.of(),
        "Change Friday."), Optional.empty());
    blocked(choice, "pending");
    reviews.reject(choice.id());
    reviews.validate(batch);
    assertThat(reviews.snapshot()).isEqualTo(original);
    assertThat(reviews.pendingChat(exchange)).isEmpty();
  }

  @Test
  void editedReplacementsRequireThePendingExchangeAndOriginalRevision() throws IOException {
    final KnowledgeChange.Update update = new KnowledgeChange.Update(product.entryId(),
        "Delivery", "Deliver on Tuesday.", "Calendar", List.of(), List.of());
    reviews.propose(exchange, original.revisions(), List.of(update), List.of());
    final MemorySuggestionDbo item = reviews.pendingChat(exchange).getFirst();
    final MemoryReview.Edit edit = new MemoryReview.Edit(MemoryReview.Mode.NEW,
        "Deliver on Tuesday morning.", false);
    final Optional<String> body = Optional.of(edit.body());
    final String revision = product.revision();
    blocked(new EntryDecision(item.id(), Action.REPLACE, revision, Optional.empty(),
        Optional.empty(), body), "changed");
    blocked(new EntryDecision(item.id(), Action.REJECT, revision, Optional.empty(),
        Optional.of(exchange), body), "changed");
    assertThatThrownBy(() -> reviews.preview(item.id(), Optional.empty(), "", edit))
        .isInstanceOf(MemoryReviewConflict.class);
    assertThat(reviews.preview(item.id(), Optional.empty(), revision, edit).memory())
        .isEqualTo(edit.body());
    final MemoryDbo newer = product.toBuilder().memory("Deliver on Monday.").build();
    MemoryService.products(checkout).saveReviewed(newer, revision);
    for (final String expected : List.of(revision, newer.revision())) {
      assertThatThrownBy(() -> reviews.preview(item.id(), Optional.empty(), expected, edit))
          .isInstanceOf(MemoryReviewConflict.class);
      blocked(new EntryDecision(item.id(), Action.REPLACE, expected, Optional.empty(),
          Optional.of(exchange), body), "changed");
    }
    assertThat(products.getMemories()).containsExactly(newer);
    assertThat(reviews.pendingChat(exchange)).containsExactly(item);
  }

  @ParameterizedTest
  @NullSource
  @ValueSource(strings = "Advance the clock before checking the queue.")
  void individualProductReplacementCanBecomeAdviceOnlyAtTheReviewedRevision(String edited)
      throws IOException {
    final KnowledgeChange.Update update = new KnowledgeChange.Update(product.entryId(),
        "Clock", "Advance time.", "Testing", List.of(), List.of());
    reviews.propose(exchange, original.revisions(), List.of(update), List.of());
    final MemorySuggestionDbo item = reviews.pendingChat(exchange).getFirst();
    blocked(new EntryDecision(item.id(), Action.LESSON, "old", Optional.empty(),
        Optional.of(exchange)), "changed");
    blocked(new EntryDecision(item.id(), Action.LESSON, product.revision(), Optional.empty(),
        Optional.of(UUID.randomUUID())), "changed");
    final Optional<String> body = Optional.ofNullable(edited);
    final EntryDecision accept = new EntryDecision(item.id(), Action.LESSON, product.revision(),
        Optional.empty(), Optional.of(exchange), body);
    products.saveMemory(product.toBuilder().memory("Later").build());
    blocked(accept, "changed");
    products.saveMemory(product);
    reviews.decide(accept, store);
    products.refresh();
    assertThat(products.getMemories()).containsExactly(product);
    assertThat(lessons.list()).hasSize(2).contains(lesson)
        .filteredOn(saved -> !saved.equals(lesson)).singleElement().satisfies(saved -> {
          assertThat(saved.content()).isEqualTo(body.orElse(update.content()));
          assertThat(saved.categories()).containsExactly("Testing");
        });
    assertThat(reviews.pendingChat(exchange)).isEmpty();
    assertThat(reviews.history().getFirst().asLesson()).isTrue();
  }

  @Test
  void chatDraftsCannotEditLessonsOrBypassIndividualReview() throws IOException {
    final KnowledgeChange.Create create = new KnowledgeChange.Create("Alerts",
        "Send alerts immediately.", List.of("Calendar"));
    final KnowledgeChange.Create adviceDraft = new KnowledgeChange.Create("Timer",
        "Use a fake clock.", List.of("Testing"));
    reviews.propose(exchange, original.revisions(), List.of(create), List.of(adviceDraft));
    final List<MemorySuggestionDbo> pending = reviews.pendingChat(exchange);
    final MemoryReview.Edit draft = new MemoryReview.Edit(MemoryReview.Mode.NEW, "Edited", false);
    assertThatThrownBy(() -> reviews.accept(pending.getFirst().id(), "", draft))
        .isInstanceOf(MemoryReviewConflict.class);
    final UUID advice = pending.getLast().id();
    blocked(new EntryDecision(advice, Action.LESSON, "", Optional.empty(), Optional.of(exchange)),
        "changed");
    assertThatThrownBy(() -> reviews.preview(advice, Optional.empty(), "", draft))
        .isInstanceOf(MemoryReviewConflict.class);
    blocked(new EntryDecision(advice, Action.CREATE, "", Optional.empty(), Optional.of(exchange),
        Optional.of(draft.body())), "changed");
    assertThat(reviews.pendingChat(exchange)).containsExactlyElementsOf(pending);
    assertThat(reviews.snapshot()).isEqualTo(original);
  }

  @Test
  void refreshesBothKindsAndRejectsForgedApprovals() throws IOException {
    reviews.propose(exchange, original.revisions(), List.of(remove(product.entryId())),
        List.of(remove(lesson.entryId())));
    final List<MemorySuggestionDbo> pending = reviews.pendingChat(exchange);
    final UUID first = pending.getFirst().id();
    blocked(new EntryDecision(first, Action.LESSON, product.revision(),
        Optional.empty(), Optional.of(exchange)), "changed");
    assertThatThrownBy(() -> reviews.accept(first, product.revision(),
        new MemoryReview.Edit(MemoryReview.Mode.REPLACE, "", false)))
        .isInstanceOf(MemoryReviewConflict.class);
    blocked(new EntryDecision(first, Action.REPLACE, product.revision(),
        Optional.empty(), Optional.of(exchange)), "changed");
    final MemoryService external = MemoryService.products(checkout);
    external.saveReviewed(product.toBuilder().memory("Now Saturday.").build(), product.revision());
    new LessonService(checkout, external).update(lesson.entryId(), "Timer",
        "Use a new clock.", lesson.categories());
    final KnowledgeSnapshot edited = external.current().snapshot();
    blocked(new EntryDecision(first, Action.REMOVE, product.revision(), Optional.empty(),
        Optional.of(exchange)), "changed");
    blocked(new EntryDecision(pending.getLast().id(), Action.REMOVE, lesson.revision().toString(),
        Optional.empty(), Optional.of(exchange)), "changed");
    assertThat(reviews.snapshot()).isEqualTo(edited);
    assertThat(reviews.pendingChat(exchange)).containsExactlyElementsOf(pending);
  }

  private void blocked(EntryDecision choice, String message) throws IOException {
    assertThatThrownBy(() -> reviews.decide(choice, store))
        .isInstanceOf(MemoryReviewConflict.class).hasMessageContaining(message);
    assertThat(reviews.history()).isEmpty();
  }
}
