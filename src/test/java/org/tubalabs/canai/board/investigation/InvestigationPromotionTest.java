package org.tubalabs.canai.board.investigation;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.verify;

import com.google.common.jimfs.Configuration;
import com.google.common.jimfs.Jimfs;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.RandomAccessFile;
import java.nio.file.FileSystem;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.Optional;
import java.util.Random;
import java.util.Set;
import java.util.UUID;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.tubalabs.canai.board.CardColor;
import org.tubalabs.canai.board.investigation.Conversation.Turn;
import org.tubalabs.canai.board.investigation.InvestigationPromotion.Registration;
import org.tubalabs.canai.board.investigation.InvestigationPromotion.Selection;
import org.tubalabs.canai.board.investigation.PromotionAttempt.Item;
import org.tubalabs.canai.board.prompts.TicketRewriteDraft;
import org.tubalabs.canai.board.ticket.Maintenance;
import org.tubalabs.canai.board.ticket.TicketDbo;
import org.tubalabs.canai.board.ticket.TicketDraft;
import org.tubalabs.canai.board.ticket.TicketId;
import org.tubalabs.canai.board.ticket.TicketOptimisticLockingException;
import org.tubalabs.canai.board.ticket.TicketPriority;
import org.tubalabs.canai.board.ticket.TicketType;
import org.tubalabs.canai.board.ticket.attachments.TicketAttachmentUpload;
import org.tubalabs.canai.board.ticket.boardstate.TicketStatus;
import org.tubalabs.canai.board.ticket.persistence.MemoryTickets;
import org.tubalabs.canai.board.ticket.persistence.MemoryTickets.Failure;
import org.tubalabs.canai.board.ticket.persistence.TicketGitRepoStorage;
import org.tubalabs.canai.board.ticket.persistence.TicketGitRepoStorage.Origin;
import org.tubalabs.canai.board.ticket.persistence.TicketRepositoryFixture;
import org.tubalabs.canai.board.ticket.persistence.TicketStorageException;
import org.tubalabs.canai.board.ticket.prompts.TicketPromptRequestDbo;
import org.tubalabs.canai.board.ticket.prompts.TicketPromptResponseDbo;
import org.tubalabs.canai.integration.ai.prompts.PromptType;
import org.tubalabs.canai.integration.ai.prompts.RenderedPrompt;
import org.tubalabs.canai.integration.ai.prompts.contract.PromptEngineChoice;
import org.tubalabs.canai.integration.ai.prompts.contract.PromptReply.Proposal;
import org.tubalabs.canai.tools.BoardFileSize;

class InvestigationPromotionTest extends TicketRepositoryFixture {
  private final UUID investigation = UUID.randomUUID();
  private final UUID turn = UUID.randomUUID();
  private final TurnDbo message = new TurnDbo(investigation, turn, 1, TurnDbo.Kind.BREAKDOWN,
      CLOCK.instant(), Optional.empty());
  private final TicketDraft draft = new TicketDraft("Base", "First", TicketPriority.MEDIUM,
      false, ENGINE, ENGINE);
  private final Selection first = selection(1, List.of());
  private final Selection second = selection(2, List.of(1));
  private final Random candidates = new Random(1);
  private FileSystem files;

  private void memoryCheckout() throws IOException {
    files = Jimfs.newFileSystem(Configuration.unix());
    checkout = Files.createDirectory(files.getPath("/board"));
  }

  // Keep production origin and dependency validation, including across a reopened index.
  private void openLinks() throws IOException {
    store = new TicketGitRepoStorage(checkout, at -> TicketId.generate(at, candidates),
        CLOCK, () -> DEFAULTS);
  }

  @AfterEach
  void closeCheckout() throws IOException {
    if (files != null) {
      files.close();
    }
  }

  @Test
  @Tag("automated-integration")
  void recoversRegistrationBeforeTheInvestigationReceivedItsAcknowledgement() throws IOException {
    memoryCheckout();
    final MemoryTickets memory = new MemoryTickets(CLOCK, DEFAULTS);
    final InvestigationStore chat = new InvestigationStore(checkout);
    final InvestigationPromotion promotion = new InvestigationPromotion(chat, memory.store);
    final List<Selection> edits = List.of(first.toBuilder().ready(true).build());
    memory.failNext(Failure.AFTER_REGISTRATION);
    assertThatThrownBy(() -> promotion.create(conversation(List.of(), List.of()), turn,
        edits, "reviewer")).isInstanceOf(TicketStorageException.class);
    final TicketId id = memory.store.history().allIds().getFirst();
    assertThat(chat.receipts.list(message)).isEmpty();
    assertThat(memory.store.batches().pending(id)).isPresent();
    assertThat(memory.store.metadata(id).ready()).isFalse();

    assertThat(promotion.create(conversation(List.of(), edits), turn, edits, "reviewer"))
        .containsExactly(id);
    assertThat(memory.store.history().allIds()).containsExactly(id);
    assertThat(memory.store.batches().pending(id)).isEmpty();
    assertThat(memory.store.metadata(id).ready()).isTrue();
    assertThat(chat.receipts.list(message)).extracting(PromotionDbo::ticketId).containsExactly(id);
    verify(memory.store).register(any(), anyList(), anyList(), anyList(), anyString(), anyList(),
        any(), anyList());
  }

  @Test
  void rejectsOversizeBeforeStartingTheBatchAndKeepsTheOriginal() throws IOException {
    final InvestigationStore chat = new InvestigationStore(checkout);
    final InvestigationFiles files = new InvestigationFiles(checkout);
    final Conversation original = conversation(List.of(), List.of());
    final Turn current = original.latest().orElseThrow();
    final InvestigationFileDbo file = new InvestigationFileDbo(turn, UUID.randomUUID(),
        "large.bin", "application/octet-stream", BoardFileSize.MAX_BYTES + 1);
    final Path content = new InvestigationAttachments(files).content(investigation, file);
    Files.createDirectories(content.getParent());
    try (final RandomAccessFile payload = new RandomAccessFile(content.toFile(), "rw")) {
      payload.setLength(file.size());
    }
    final Conversation review = new Conversation(original.header(), List.of(new Turn(message, "",
        List.of(file), current.attempt(), "", current.proposals(), List.of(), List.of())));
    final Selection large = second.toBuilder().attachmentIds(Set.of(file.id())).build();
    final InvestigationPromotion promotion = new InvestigationPromotion(chat, store);
    assertThatThrownBy(() -> promotion.create(review, turn, List.of(first, large), "tester"))
        .isInstanceOf(IllegalArgumentException.class).hasMessageContaining("50 MiB");
    assertThat(store.history().allIds()).isEmpty();
    assertThat(chat.attempts.pending(message)).isEmpty();
    assertThat(Files.size(content)).isEqualTo(file.size());
    assertThat(promotion.create(review, turn, List.of(first), "tester")).hasSize(1);
  }

  @Test
  void resumesAfterCollisionAndInterruptedReceiptWithoutUnlockingPartialWork() throws IOException {
    final InvestigationStore chat = new InvestigationStore(checkout);
    final TicketDbo collision = create();
    store.tickets().saveTicket(collision.toBuilder().status(TicketStatus.DONE).build());
    final UUID batch = UUID.randomUUID();
    final PromotionDbo receipt = new PromotionDbo(turn, UUID.randomUUID(), 1, collision.id(), false);
    final PromotionDbo next = new PromotionDbo(turn, UUID.randomUUID(), 2,
        store.tickets().newDraftId(), false);
    chat.attempts.begin(message, new PromotionAttempt(batch,
        List.of(new Item(receipt, first), new Item(next, second))));
    final TicketDbo actual = store.register(draft.toBuilder()
        .candidateId(Optional.of(collision.id())).build(), List.of(), List.of(), List.of(),
        "reviewer", List.of(), Optional.of(new Origin(investigation, receipt.id(),
            Optional.of(batch))));
    assertThat(actual.id()).isNotEqualTo(collision.id());
    assertThatThrownBy(() -> store.tickets().saveTicket(actual.toBuilder().ready(true).build()))
        .isInstanceOf(TicketOptimisticLockingException.class);
    assertThat(store.deletion().inspect(actual.id()).blocker()).isPresent();
    open();
    final InvestigationStore restarted = new InvestigationStore(checkout);
    final InvestigationPromotion promotion = new InvestigationPromotion(restarted, store);
    final List<Selection> saved = restarted.attempts.pending(message).orElseThrow().items()
        .stream().map(Item::selection).toList();
    assertThatThrownBy(() -> promotion.create(conversation(List.of(), saved), turn,
        List.of(first), "reviewer")).isInstanceOf(InvestigationConflict.class);
    promotion.create(conversation(List.of(), saved), turn, saved, "reviewer");
    assertThat(restarted.attempts.pending(message)).isEmpty();
    assertThat(store.batches().pending(actual.id())).isEmpty();
    assertThat(store.dependencies().list(next.ticketId())).containsExactly(actual.id());
    assertThat(store.tickets().listActive()).hasSize(2);
    promotion.create(conversation(restarted.receipts.list(message), List.of()), turn,
        saved, "reviewer");
    assertThat(store.tickets().listActive()).hasSize(2);
  }

  @Test
  void readsAnInterruptedReviewSavedBeforeExistingLinks() throws IOException {
    final InvestigationStore chat = new InvestigationStore(checkout);
    final PromotionDbo receipt = new PromotionDbo(turn, UUID.randomUUID(), 1,
        store.tickets().newDraftId(), false);
    final UUID attempt = UUID.randomUUID();
    chat.attempts.begin(message, new PromotionAttempt(attempt, List.of(new Item(receipt, first))));
    final Path saved = new InvestigationFiles(checkout).turn(message).resolve("reviews")
        .resolve(attempt.toString())
        .resolve(receipt.id().toString()).resolve("selection.json");
    final String legacy = Files.readString(saved).replace(",\"dependsOnTicketIds\":[]", "");
    assertThat(legacy).doesNotContain("dependsOnTicketIds");
    Files.writeString(saved, legacy);
    assertThat(chat.attempts.pending(message).orElseThrow().items().getFirst().selection())
        .isEqualTo(first);
  }

  @Test
  void resumesFullEditorWithUploadsRewritesAndReadyOptions() throws IOException {
    final TicketId required = create().id();
    final TicketId related = create().id();
    final TicketRewriteDraft rewrite = new TicketRewriteDraft(store.tickets().newDraftId());
    final TicketPromptRequestDbo request = rewrite.begin(
        new RenderedPrompt(PromptType.TICKET_REWRITE, "Rewrite", null), ENGINE);
    rewrite.finish(new TicketPromptResponseDbo(rewrite.candidate(), request.id(), true, "Saved",
        OffsetDateTime.now(CLOCK), Optional.empty(), Optional.empty(), Optional.empty()));
    final TicketAttachmentUpload extra = new TicketAttachmentUpload("extra.txt", "text/plain",
        () -> new ByteArrayInputStream(new byte[] {1, 2, 3}));
    final TicketDraft fields = draft.toBuilder().ready(true).skipDesign(true)
        .priority(TicketPriority.HIGH).branchSuffix("custom").build();
    final Selection edit = new Selection(1, fields.title(), fields.text(), List.of(),
        List.of(), Set.of(), List.of(), true, true, true);
    final Registration editor = new Registration(edit, fields, List.of(required), List.of(extra),
        rewrite, List.of(related));
    final PromotionDbo receipt = new PromotionDbo(turn, UUID.randomUUID(), 1,
        rewrite.candidate(), false);
    final InvestigationStore chat = new InvestigationStore(checkout);
    chat.attempts.begin(message, new PromotionAttempt(UUID.randomUUID(),
        List.of(new Item(receipt, edit, Optional.of(editor)))));
    open();
    final InvestigationStore restarted = new InvestigationStore(checkout);
    final List<Selection> pending = List.of(edit);
    final TicketId id = new InvestigationPromotion(restarted, store)
        .create(conversation(List.of(), pending), turn, pending, "reviewer").getFirst();
    final TicketDbo ticket = store.tickets().find(id).orElseThrow();
    assertThat(ticket.ready()).isTrue();
    assertThat(ticket.skipDesign()).isTrue();
    assertThat(ticket.priority()).isEqualTo(TicketPriority.HIGH);
    assertThat(ticket.branchName()).isEqualTo("canai/" + id + "_custom");
    assertThat(store.dependencies().list(id)).containsExactly(required);
    assertThat(store.references().list(related)).containsExactly(id);
    assertThat(store.prompts().history(id).getFirst().response().orElseThrow().id())
        .isEqualTo(request.id());
    final ByteArrayOutputStream bytes = new ByteArrayOutputStream();
    store.attachments().copyContent(id, extra.id(), bytes);
    assertThat(bytes.toByteArray()).containsExactly(1, 2, 3);
  }

  @Test
  void resumesReviewedMaintenanceWithAccessAndColor() throws IOException {
    final TicketRewriteDraft rewrite = new TicketRewriteDraft(store.tickets().newDraftId());
    final Maintenance access = new Maintenance(Maintenance.Scope.REPOSITORY, "pom.xml");
    final TicketDraft fields = draft.toBuilder().maintenance(Optional.of(access))
        .color(Optional.of(CardColor.TEAL)).build();
    final Registration editor = new Registration(first, fields, List.of(), List.of(), rewrite);
    final PromotionDbo receipt = new PromotionDbo(turn, UUID.randomUUID(), 1,
        rewrite.candidate(), false);
    new InvestigationStore(checkout).attempts.begin(message, new PromotionAttempt(UUID.randomUUID(),
        List.of(new Item(receipt, first, Optional.of(editor)))));
    open();
    final InvestigationStore restarted = new InvestigationStore(checkout);
    final TicketId id = new InvestigationPromotion(restarted, store)
        .create(conversation(List.of(), List.of(first)), turn, List.of(first), "reviewer").getFirst();
    final TicketDbo ticket = store.tickets().find(id).orElseThrow();
    assertThat(ticket.type()).isEqualTo(TicketType.MAINTENANCE);
    assertThat(ticket.maintenance()).contains(access);
    assertThat(ticket.color()).contains(CardColor.TEAL);
  }

  @Test
  void createsOnlyTheMissingChainInOrderAndStopsAtPublishedReceipts() throws IOException {
    memoryCheckout();
    openLinks();
    final InvestigationStore chat = new InvestigationStore(checkout);
    final InvestigationPromotion promotion = new InvestigationPromotion(chat, store);
    final Selection third = selection(3, List.of(2));
    final List<TicketId> chain = promotion.create(conversation(List.of(), List.of()), turn,
        List.of(third), "reviewer");
    assertThat(chain).hasSize(3);
    assertThat(store.dependencies().list(chain.getFirst())).isEmpty();
    assertThat(store.dependencies().list(chain.get(1))).containsExactly(chain.getFirst());
    assertThat(store.dependencies().list(chain.getLast())).containsExactly(chain.get(1));
    assertThat(chain).allSatisfy(id -> assertThat(store.description(id)).isEqualTo("Description"));
    openLinks();
    final InvestigationStore restarted = new InvestigationStore(checkout);
    final InvestigationPromotion next = new InvestigationPromotion(restarted, store);
    final List<PromotionDbo> original = restarted.receipts.list(message);
    final List<TicketId> last = next.create(conversation(original, List.of()), turn,
        List.of(selection(4, List.of(2, 3))), "reviewer");
    assertThat(last).hasSize(1);
    assertThat(store.dependencies().list(last.getFirst()))
        .containsExactlyInAnyOrder(chain.get(1), chain.getLast());
    assertThat(restarted.receipts.list(message)).hasSize(4).containsAll(original);
    assertThat(store.history().allIds()).hasSize(4);
  }

  @Test
  void validatesAllNumbersAndPermitsRemovingAnEdgeBeforePromotion() throws IOException {
    memoryCheckout();
    store = new MemoryTickets(CLOCK, DEFAULTS).store;
    final InvestigationStore chat = new InvestigationStore(checkout);
    final InvestigationPromotion promotion = new InvestigationPromotion(chat, store);
    final Conversation conversation = conversation(List.of(), List.of());
    for (final List<Selection> invalid : List.of(List.of(selection(2, List.of(0))),
        List.of(first, first),
        List.of(first, selection(2, List.of(1, 1))), List.of(first, selection(2, List.of(2))))) {
      assertThatThrownBy(() -> promotion.create(conversation, turn, invalid, "reviewer"))
          .isInstanceOf(IllegalArgumentException.class);
      assertThat(store.history().allIds()).isEmpty();
      assertThat(chat.attempts.pending(message)).isEmpty();
    }
    promotion.create(conversation, turn, List.of(selection(2, List.of())), "reviewer");
    assertThat(store.dependencies().list(store.history().allIds().getFirst())).isEmpty();
  }

  @Test
  void previewsLegacyLinksOnlyForMatchingPublishedOrigins() throws IOException {
    memoryCheckout();
    openLinks();
    final PromotionDbo a = legacy(1);
    final PromotionDbo b = legacy(2);
    assertThat(LegacyDependencies.review(store, store.origins().list(b.ticketId()).getFirst(),
        conversation(List.of(a, b), List.of()))).containsExactly(a.ticketId());
    assertThat(LegacyDependencies.review(store, store.origins().list(b.ticketId()).getFirst(),
        conversation(List.of(a.toBuilder().id(UUID.randomUUID()).build(), b), List.of())))
        .isEmpty();
    assertThat(store.dependencies().list(b.ticketId())).isEmpty();
  }

  private PromotionDbo legacy(int number) {
    final UUID key = UUID.randomUUID();
    final TicketId id = store.register(draft, List.of(), List.of(), List.of(), "reviewer",
        List.of(), Optional.of(new Origin(investigation, key))).id();
    return new PromotionDbo(turn, key, number, id, true);
  }

  private Conversation conversation(List<PromotionDbo> receipts, List<Selection> pending) {
    final PromptEngineChoice engine = PromptEngineChoice.from(ENGINE);
    final List<Proposal> proposals = List.of(first, second, selection(3, List.of(2)),
        selection(4, List.of())).stream().map(item ->
            new Proposal(item.title(), item.text(), engine, engine, List.of(), List.of(),
                List.of(), item.dependsOn())).toList();
    final InvestigationDbo header = new InvestigationDbo(investigation, "Review", false,
        CLOCK.instant(), CLOCK.instant());
    return new Conversation(header, List.of(new Turn(message, "", List.of(),
        ExchangeDbo.begin(turn, 1), "", proposals, receipts, pending)));
  }

  private static Selection selection(int number, List<Integer> links) {
    return new Selection(number, "Title " + number, "Description", List.of(), List.of(),
        Set.of(), links, false, false, true);
  }
}
