package org.tubalabs.canai.board.investigation;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.io.IOException;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import java.util.stream.IntStream;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.tubalabs.canai.board.investigation.CreationBatch.Draft;
import org.tubalabs.canai.board.investigation.CreationStateDbo.Status;
import org.tubalabs.canai.board.investigation.TurnDbo.Kind;
import org.tubalabs.canai.board.ticket.TicketDbo;
import org.tubalabs.canai.board.ticket.TicketDraft;
import org.tubalabs.canai.board.ticket.TicketId;
import org.tubalabs.canai.board.ticket.TicketMetadata;
import org.tubalabs.canai.board.ticket.TicketPriority;
import org.tubalabs.canai.board.ticket.persistence.TicketGitRepoStorage.Origin;
import org.tubalabs.canai.board.ticket.persistence.TicketRepositoryFixture;
import org.tubalabs.canai.integration.ai.AIEffort;
import org.tubalabs.canai.integration.ai.AIModel;
import org.tubalabs.canai.integration.ai.EngineChoice;

@Tag("automated-integration")
class CreationLedgerTest extends TicketRepositoryFixture {
  private static final EngineChoice CODER = new EngineChoice("second", new AIModel("code"),
      AIEffort.LOW);
  private final UUID turn = UUID.randomUUID();
  private Conversation chat;

  private TicketCreation order(int maximum, boolean ready) throws IOException {
    final InvestigationStore investigations = new InvestigationStore(checkout);
    final InvestigationDbo header = investigations.create("Trees");
    final TicketOrder order = new TicketOrder(true, maximum, ready, true, false, ENGINE, CODER);
    final TurnDbo message = new TurnDbo(header.id(), turn, 1, Kind.BREAKDOWN, CLOCK.instant(),
        Optional.empty(), Optional.empty(), Optional.of(order));
    final ExchangeDbo plan = ExchangeDbo.begin(turn, 1).toBuilder()
        .status(ExchangeDbo.Status.COMPLETED).build();
    chat = new Conversation(header, List.of(new Conversation.Turn(message, "", List.of(), plan,
        "Estimated tickets: 1000", List.of(), List.of(), List.of())));
    final TicketCreation creation = investigations.creation(chat, turn);
    creation.save(creation.read().toBuilder().status(Status.RUNNING).user("Reviewer").build());
    return creation;
  }

  private static Draft draft(int n, Integer... links) {
    return new Draft(n, "Tree " + n, "Model tree " + n, List.of("Four seasons"),
        List.of("Trees"), List.of(), List.of(links));
  }

  private static CreationBatch batch(Draft... drafts) {
    return new CreationBatch(List.of(drafts), "More trees", false);
  }

  @Test
  void thousandTicketsInFortyBatchesWithNoReviewGraph() throws IOException {
    final TicketCreation creation = order(1000, false);
    final CreationLedger ledger = creation.ledger(store);
    for (int first = 1; first <= 1000; first += 25) {
      final CreationStateDbo before = creation.read();
      final List<Draft> drafts = IntStream.range(first, first + 25)
          .mapToObj(n -> n == 1 ? draft(n) : draft(n, 1)).toList();
      ledger.stage(before, new CreationBatch(drafts, first == 976 ? "" : "Continue",
          first == 976));
      ledger.publish(before);
    }
    assertThat(creation.read().status()).isEqualTo(Status.COMPLETE);
    assertThat(creation.read().registered()).isEqualTo(1000);
    assertThat(creation.receipts()).hasSize(1000);
    final TicketId first = ledger.page(1).getFirst().id();
    assertThat(ledger.page(976)).hasSize(25).allSatisfy(entry ->
        assertThat(entry.prerequisites()).containsExactly(first));
    assertThat(store.tickets().listActive()).hasSize(1000).allSatisfy(ticket -> {
      assertThat(ticket.ready()).isFalse();
      assertThat(ticket.suggestedDesignEngine()).isEqualTo(ENGINE);
      assertThat(ticket.suggestedImplementationEngine()).isEqualTo(CODER);
      assertThat(ticket.skipDesign()).isTrue();
      assertThat(ticket.aiTests()).isFalse();
    }).extracting(TicketMetadata::title).doesNotHaveDuplicates();
  }

  @Test
  void invalidEdgesOrTooManyTicketsCannotStage() throws IOException {
    final TicketCreation creation = order(2, true);
    final CreationLedger ledger = creation.ledger(store);
    final CreationStateDbo state = creation.read();
    for (final CreationBatch invalid : List.of(batch(draft(1, 2), draft(2, 1)),
        batch(draft(1, 1)), batch(draft(1, 0)), batch(draft(2)), batch(draft(1, 99)),
        batch(draft(1), draft(2, 1, 1)), batch(draft(1), draft(2), draft(3)))) {
      assertThatThrownBy(() -> ledger.stage(state, invalid))
          .isInstanceOf(IllegalArgumentException.class);
    }
    assertThat(store.tickets().listActive()).isEmpty();
    ledger.stage(state, batch(draft(1)));
    ledger.publish(state);
    assertThatThrownBy(() -> ledger.stage(state, batch(draft(1))))
        .isInstanceOf(InvestigationConflict.class);
    assertThatThrownBy(() -> ledger.stage(creation.read(), batch(draft(2), draft(3))))
        .hasMessageContaining("Maximum tickets");
  }

  @Test
  void recoversAllocationBeforeReceiptThenPreservesEditedTicketAcrossBatches() throws IOException {
    final TicketCreation creation = order(2, true);
    final CreationLedger ledger = creation.ledger(store);
    final CreationStateDbo initial = creation.read();
    ledger.stage(initial, batch(draft(1)));
    final TurnDbo message = chat.latest().orElseThrow().message();
    final PromotionAttempt pending = creation.store.attempts.pending(message).orElseThrow();
    final PromotionDbo first = pending.items().getFirst().receipt();
    final TicketDraft draft = TicketDraft.builder().title("Tree 1").text("Model tree 1")
        .priority(TicketPriority.MEDIUM).branchSuffix("").ready(false).skipDesign(true)
        .aiTests(false).designEngine(ENGINE).implementationEngine(CODER).build();
    final TicketDbo allocated = store.register(draft, List.of(), List.of(), List.of(),
        "Reviewer", List.of(), Optional.of(new Origin(chat.header().id(), first.id(),
            Optional.of(pending.id()), Optional.of(turn))));
    assertThat(allocated.id()).isNotEqualTo(first.ticketId());
    assertThat(store.batches().pending(allocated.id())).isPresent();
    open();
    final TicketCreation restarted = new InvestigationStore(checkout).creation(chat, turn);
    final CreationLedger recovered = restarted.ledger(store);
    assertThat(recovered.recover(restarted.read())).isTrue();
    final TicketDbo ready = store.tickets().find(allocated.id()).orElseThrow();
    assertThat(ready.ready()).isTrue();
    store.tickets().saveTicket(ready.toBuilder().ready(false).title("Revised").build());
    recovered.stage(restarted.read(), batch(draft(2, 1)));
    open();
    final TicketCreation next = new InvestigationStore(checkout).creation(chat, turn);
    final CreationLedger second = next.ledger(store);
    assertThat(second.recover(next.read())).isTrue();
    assertThat(second.recover(next.read())).isFalse();
    assertThat(next.read().status()).isEqualTo(Status.LIMIT);
    assertThat(next.read().error()).contains("Start a new order");
    assertThat(store.tickets().listActive()).hasSize(2);
    assertThat(store.metadata(allocated.id()).title()).isEqualTo("Revised");
    assertThat(store.metadata(allocated.id()).ready()).isFalse();
    final TicketId dependent = second.page(2).getFirst().id();
    assertThat(store.dependencies().list(dependent)).containsExactly(allocated.id());
    final TicketDbo ticket = store.tickets().find(dependent).orElseThrow();
    assertThat(ticket.ready()).isTrue();
    assertThat(ticket.skipDesign()).isTrue();
    assertThat(ticket.aiTests()).isFalse();
    assertThat(ticket.suggestedImplementationEngine()).isEqualTo(CODER);
    assertThat(store.origins().list(dependent).getFirst().creation()).contains(turn);
  }
}
