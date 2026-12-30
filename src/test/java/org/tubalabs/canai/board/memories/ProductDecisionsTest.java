package org.tubalabs.canai.board.memories;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.io.IOException;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.tubalabs.canai.board.InvalidSetting;
import org.tubalabs.canai.board.knowledge.KnowledgeChange;
import org.tubalabs.canai.board.knowledge.KnowledgeOrigin;
import org.tubalabs.canai.board.knowledge.ProductFinding;
import org.tubalabs.canai.board.memories.MemoryReview.Edit;
import org.tubalabs.canai.board.memories.MemoryReview.Mode;
import org.tubalabs.canai.board.memories.MemorySuggestionDbo.Decision;
import org.tubalabs.canai.board.memories.MemorySuggestionDbo.Outcome;
import org.tubalabs.canai.board.memories.ProductDecision.Action;
import org.tubalabs.canai.board.ticket.TicketId;
import org.tubalabs.canai.board.ticket.memory.ConnectedMemoryDbo;
import org.tubalabs.canai.board.ticket.persistence.TicketRepositoryFixture;

class ProductDecisionsTest extends TicketRepositoryFixture {
  private static final List<String> FACTS = List.of("Show speed.", "Hide fuel.");
  private MemoryService catalog;
  private MemorySuggestionService reviews;
  private MemoryDbo saved;
  private UUID proposal;
  private TicketId ticket;

  @BeforeEach
  void prepareReview() throws IOException {
    catalog = MemoryService.products(checkout);
    reviews = catalog.suggestions(checkout);
    saved = catalog.createProduct("Dashboard", List.of("Cars"), "Show fuel.");
    ticket = create().id();
    proposal = reviews.submit(new MemoryProposal.Update(saved.memoryId(), List.of(), List.of(),
        "Show speed and hide fuel."), Optional.of(ticket));
  }

  @Test
  void keepsIdentityAndLinksAndAllowsSeparateApprovalAfterReopen() throws IOException {
    store.memories().connect(ticket, saved.entryId().toString(), "Editor");
    final List<ConnectedMemoryDbo> links = store.memories().list(ticket);
    final ProductDecision split = new ProductDecision(Action.SPLIT_KEEP, saved.revision(),
        false, FACTS);
    reviews.resolve(proposal, split, 20, store);
    assertThatThrownBy(() -> reviews.resolve(proposal, split, 20, store))
        .isInstanceOf(MemoryReviewConflict.class);
    final MemoryService reopened = MemoryService.products(checkout);
    final MemorySuggestionService queue = reopened.suggestions(checkout);
    assertThat(reopened.getMemories()).containsExactly(saved);
    assertThat(store.memories().list(ticket)).isEqualTo(links);
    assertThat(queue.history()).singleElement().satisfies(item -> {
      assertThat(item.id()).isEqualTo(proposal);
      assertThat(item.decision().orElseThrow().label()).contains("Split", "kept");
    });
    assertThat(queue.pending(ticket)).extracting(item -> item.suggestion().proposal().content())
        .containsExactlyElementsOf(FACTS);
    final Edit edit = new Edit(Mode.NEW, FACTS.getFirst(), false);
    assertThatThrownBy(() -> queue.accept(proposal, "", edit))
        .isInstanceOf(MemoryReviewConflict.class);
    final List<MemoryReview> pending = queue.pending();
    queue.accept(pending.getFirst().suggestion().id(), "", edit);
    queue.reject(pending.getLast().suggestion().id());
    assertThat(queue.pending()).isEmpty();
    assertThat(reopened.getMemories()).extracting(MemoryDbo::memory)
        .containsExactlyInAnyOrder(saved.memory(), FACTS.getFirst());
    assertThat(queue.history()).hasSize(3);
  }

  @ParameterizedTest
  @EnumSource(value = Action.class, names = {"DELETE", "SPLIT_DELETE"})
  void requiresConfirmationAndRejectsStaleLinkedAndConflictingDeletions(Action action)
      throws IOException {
    final List<String> facts = action == Action.DELETE ? List.of() : FACTS;
    final ProductDecision decision = new ProductDecision(action, saved.revision(), true, facts);
    assertThatThrownBy(() -> reviews.resolve(proposal,
        new ProductDecision(action, saved.revision(), false, facts), 20, store))
        .isInstanceOf(IllegalArgumentException.class);
    store.memories().connect(ticket, saved.memoryId(), "Editor");
    blocked(decision, "linked", saved, 1);
    store.memories().disconnect(ticket, saved.memoryId());
    final UUID conflict = reviews.submit(new MemoryProposal.Update(saved.memoryId(),
        List.of(), List.of(), "Show temperature."), Optional.empty());
    blocked(decision, "pending", saved, 2);
    reviews.reject(conflict);
    final MemoryDbo changed = saved.toBuilder().memory("Show time.").build();
    MemoryService.products(checkout).saveReviewed(changed, saved.revision());
    blocked(decision, "changed", changed, 1);
  }

  private void blocked(ProductDecision decision, String reason, MemoryDbo expected, int count)
      throws IOException {
    assertThatThrownBy(() -> reviews.resolve(proposal, decision, 20, store))
        .isInstanceOf(MemoryReviewConflict.class).hasMessageContaining(reason);
    final MemoryService reopened = MemoryService.products(checkout);
    assertThat(reopened.getMemories()).containsExactly(expected);
    assertThat(reopened.suggestions(checkout).pending()).hasSize(count)
        .extracting(item -> item.suggestion().id()).contains(proposal);
  }

  @ParameterizedTest
  @EnumSource(value = Action.class, names = {"DELETE", "SPLIT_DELETE"})
  void commitsRemovalWithTheDecisionAndOnlyRequestedReplacements(Action action)
      throws IOException {
    final List<String> facts = action == Action.DELETE ? List.of() : FACTS;
    reviews.resolve(proposal, new ProductDecision(action, saved.revision(), true, facts), 20, store);
    final MemoryService reopened = MemoryService.products(checkout);
    assertThat(reopened.getMemories()).isEmpty();
    final MemorySuggestionService queue = reopened.suggestions(checkout);
    assertThat(queue.pending()).extracting(review -> review.suggestion().proposal().content())
        .containsExactlyElementsOf(facts);
    assertThat(queue.history()).singleElement().satisfies(item -> {
      final Decision decision = item.decision().orElseThrow();
      assertThat(decision.previous()).contains(saved);
      assertThat(decision.deleted()).isTrue();
      assertThat(decision.outcome()).isEqualTo(facts.isEmpty() ? Outcome.REJECTED : Outcome.SPLIT);
      assertThat(item.proposal().content()).isEqualTo("Show speed and hide fuel.");
    });
  }

  @Test
  void rejectsImplicitDispositionAndInvalidDraftsWithoutPartialWrites() throws IOException {
    assertThatThrownBy(() -> reviews.resolve(proposal,
        new ProductDecision(Action.SPLIT, saved.revision(), false, FACTS), 20, store))
        .isInstanceOf(InvalidSetting.class);
    for (final String invalid : List.of("ONE ", "   ", saved.memory(), "12345678901")) {
      final ProductDecision split = new ProductDecision(Action.SPLIT_DELETE, saved.revision(),
          true, List.of("One", invalid));
      assertThatThrownBy(() -> reviews.resolve(proposal, split, 10, store))
          .isInstanceOf(InvalidSetting.class);
    }
    assertThat(reviews.pending()).hasSize(1);
    assertThat(catalog.getMemories()).containsExactly(saved);
    assertThat(reviews.history()).isEmpty();
  }

  @Test
  void preservesImplementationOriginAndRequiresTheSameEntryEvenWithIdenticalText()
      throws IOException {
    reviews.reject(proposal);
    final MemorySuggestionFiles files = new MemorySuggestionFiles(checkout);
    final KnowledgeOrigin origin = new KnowledgeOrigin(ticket, UUID.randomUUID(), "a".repeat(40));
    final KnowledgePublicationDbo batch = new KnowledgePublicationDbo(origin, 1, "b".repeat(40), 1);
    final MemorySuggestionDbo update = reviews.history().getFirst().toBuilder().id(UUID.randomUUID())
        .sequence(2).entryId(saved.entryId()).decision(Optional.empty())
        .origin(Optional.of(origin)).build();
    files.save(update);
    files.knowledge().prepare(batch);
    files.knowledge().publish(batch);
    catalog.refresh();
    final MemoryReview review = reviews.pending().getFirst();
    final MemoryDbo other = saved.toBuilder().entryId(UUID.randomUUID()).build();
    assertThat(new MemoryReview(update, Optional.of(other), review.aliases()).canSplit()).isFalse();
    reviews.resolve(update.id(), new ProductDecision(Action.SPLIT_KEEP, saved.revision(),
        false, FACTS), 20, store);
    final MemorySuggestionService reopened = MemoryService.products(checkout).suggestions(checkout);
    assertThat(reopened.pending(ticket)).hasSize(2).allSatisfy(item ->
        assertThat(item.suggestion().origin()).contains(origin));
    assertThat(reopened.history()).extracting(MemorySuggestionDbo::id)
        .containsExactlyInAnyOrder(update.id(), proposal);
  }

  @Test
  void splitsDiscoveryEvidenceAndReadsUnicodeAtTheConfiguredLimit() throws IOException {
    final ProductScope scope = reviews.scope("Cars",
        catalog.aliases().primary("Cars").orElseThrow());
    final ProductFinding finding = new ProductFinding("Cars", ProductFinding.Kind.PRODUCT,
        "Fuel", "Two dashboard rules.", "Show both", "Manual", "Both are optional elsewhere.");
    reviews.propose(scope, List.of(finding));
    final MemorySuggestionDbo discovered = reviews.pending().getLast().suggestion();
    reviews.resolve(discovered.id(), new ProductDecision(Action.SPLIT, "", false,
        List.of("🚗ABC", "Fuel")), 4, store);
    final MemoryService reopened = MemoryService.products(checkout);
    assertThat(reopened.suggestions(checkout).pending()).filteredOn(item -> item.saved().isEmpty())
        .hasSize(2).allSatisfy(item -> {
          assertThat(item.suggestion().evidence()).isPresent().isEqualTo(discovered.evidence());
          assertThat(item.categories(false)).containsExactly("Cars");
        });
  }

  @Test
  void splitsChatUpdateButNeverALesson() throws IOException {
    reviews.reject(proposal);
    final UUID exchange = UUID.randomUUID();
    reviews.propose(exchange, reviews.snapshot().revisions(), List.of(new KnowledgeChange.Update(
        saved.entryId(), "Speed", "Show speed only.", "Cars", List.of(), List.of())),
        List.of(new KnowledgeChange.Create("Test", "Use a fixture.", List.of("Cars"))));
    final List<MemorySuggestionDbo> chat = reviews.pendingChat(exchange);
    final ProductDecision split = new ProductDecision(Action.SPLIT, "", false, FACTS);
    assertThatThrownBy(() -> reviews.resolve(chat.getLast().id(), split, 20, store))
        .isInstanceOf(MemoryReviewConflict.class);
    reviews.resolve(chat.getFirst().id(), new ProductDecision(Action.SPLIT_KEEP, saved.revision(),
        false, FACTS), 20, store);
    assertThat(reviews.pendingChat(exchange)).containsExactly(chat.getLast());
    assertThat(reviews.pending()).hasSize(3);
  }

  @Test
  void incompleteSplitStaysHiddenUntilTheDeletedEntryReceiptIsRecovered() throws IOException {
    final MemorySuggestionFiles files = new MemorySuggestionFiles(checkout);
    final MemorySuggestionDbo pending = reviews.pending().getFirst().suggestion();
    final UUID split = UUID.randomUUID();
    final Decision decision = new Decision(Outcome.SPLIT, Instant.now(), Optional.of(split),
        Optional.of(saved), true);
    for (final MemorySuggestionDbo fact : new FactProposals(
        ((RepositoryMemoryService) catalog).cache(), reviews.pending().getFirst(), 20)
        .create(split, FACTS)) {
      files.save(fact);
    }
    assertThat(MemoryService.products(checkout).suggestions(checkout).pending()).hasSize(1);
    files.prepareDeletion(pending.toBuilder().decision(Optional.of(decision)).build());
    catalog.deleteMemory(saved);
    final MemorySuggestionService reopened = MemoryService.products(checkout).suggestions(checkout);
    assertThat(reopened.pending()).hasSize(2);
    assertThat(reopened.history().getFirst().decision()).contains(decision);
  }
}
