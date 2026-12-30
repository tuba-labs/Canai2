package org.tubalabs.canai.board.investigation;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import java.util.stream.IntStream;
import org.tubalabs.canai.board.investigation.CreationBatch.Draft;
import org.tubalabs.canai.board.investigation.CreationStateDbo.Status;
import org.tubalabs.canai.board.investigation.TurnDbo.Kind;
import org.tubalabs.canai.board.ticket.TicketId;
import org.tubalabs.canai.board.ticket.TicketMetadata;
import org.tubalabs.canai.board.ticket.persistence.TicketRepositoryFixture;
import org.tubalabs.canai.integration.ai.AIEffort;
import org.tubalabs.canai.integration.ai.AIModel;
import org.tubalabs.canai.integration.ai.EngineChoice;
import org.tubalabs.canai.integration.ai.prompts.contract.PromptReply.CreationPlan.Assignment;

abstract class CreationOrderFixture extends TicketRepositoryFixture {
  static final EngineChoice CODER = new EngineChoice("second", new AIModel("code"),
      AIEffort.LOW);
  final UUID turn = UUID.randomUUID();
  Conversation chat;

  TicketCreation order(int maximum, boolean ready) throws IOException {
    return order(new TicketOrder(true, maximum, ready, true, false, ENGINE, CODER));
  }

  TicketCreation order(TicketOrder order, Assignment... assignments) throws IOException {
    final InvestigationStore investigations = new InvestigationStore(checkout);
    final InvestigationDbo header = investigations.create("Trees");
    final TurnDbo message = new TurnDbo(header.id(), turn, 1, Kind.BREAKDOWN, CLOCK.instant(),
        Optional.empty(), Optional.empty(), Optional.of(order));
    final ExchangeDbo plan = ExchangeDbo.begin(turn, 1).toBuilder()
        .status(ExchangeDbo.Status.COMPLETED).build();
    chat = new Conversation(header, List.of(new Conversation.Turn(message, "", List.of(), plan,
        "Plant trees", List.of(), List.of(), List.of(), List.of(plan), List.of(),
        Optional.empty(), Optional.empty(), List.of(), Optional.empty(), Optional.empty(),
        List.of(assignments), List.of(), List.of(), 1000, false, Optional.empty())));
    final TicketCreation creation = investigations.creation(chat, turn);
    creation.save(creation.read().toBuilder().status(Status.RUNNING).user("Reviewer").build());
    return creation;
  }

  static Draft draft(int n, Integer... links) {
    return new Draft(n, "Tree " + n, "Model tree " + n, List.of("Four seasons"),
        List.of("Trees"), List.of(), List.of(links));
  }

  static CreationBatch trees(int first, boolean complete) {
    final List<Draft> drafts = IntStream.range(first, first + 25)
        .mapToObj(n -> n == 1 ? draft(n) : draft(n, 1)).toList();
    return new CreationBatch(drafts, complete ? "" : "Continue", complete);
  }

  void checkThousandTickets() throws IOException {
    final TicketCreation creation = order(1000, false);
    final CreationLedger ledger = creation.ledger(store);
    for (int first = 1; first <= 1000; first += 25) {
      final CreationStateDbo before = creation.read();
      assertThat(before.status()).isEqualTo(Status.RUNNING);
      assertThat(before.registered()).isEqualTo(first - 1);
      ledger.stage(before, trees(first, first == 976));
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
}
