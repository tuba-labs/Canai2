package org.tubalabs.canai.board.memories;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.tubalabs.canai.board.knowledge.KnowledgeOrigin;
import org.tubalabs.canai.board.ticket.TicketId;
import org.tubalabs.canai.board.ticket.persistence.TicketGitRepoStorage;
import org.tubalabs.canai.board.ticket.work.ImplementationRevision;
import org.tubalabs.canai.board.ticket.work.TicketMergeDbo;
import org.tubalabs.canai.integration.git.MergeRefs;

class KnowledgePublicationTest {
  @Test
  void recoveryRequiresTheExactTestedExchangeSourceAndResult() {
    final TicketId id = new TicketId("CA-261218-8YWVQV");
    final UUID exchange = UUID.randomUUID();
    final String source = "a".repeat(40);
    final String verified = "b".repeat(40);
    final KnowledgeOrigin origin = new KnowledgeOrigin(id, exchange, source);
    final KnowledgePublicationDbo receipt = new KnowledgePublicationDbo(origin, 1, verified, 1);
    final TicketGitRepoStorage store = mock(TicketGitRepoStorage.class);
    final MergeRefs inputs = new MergeRefs("canai/" + id, source, "test", "c".repeat(40),
        Optional.empty());
    final TicketMergeDbo tested = TicketMergeDbo.builder().ticketId(id)
        .id(TicketMergeDbo.testedKey(id, 1)).source(source).inputs(Optional.of(inputs))
        .verified(Optional.of(verified)).knowledgeExchange(Optional.of(exchange)).build();
    assertThat(receipt.eligible(store)).isFalse();
    when(store.reviewEvidence(id, 1)).thenReturn(Optional.of(tested));
    assertThat(receipt.eligible(store)).isTrue();
    final KnowledgeOrigin superseded = new KnowledgeOrigin(id, UUID.randomUUID(), source);
    final KnowledgeOrigin other = new KnowledgeOrigin(id, exchange, "d".repeat(40));
    assertThat(new KnowledgePublicationDbo(superseded, 1, verified, 1).eligible(store)).isFalse();
    assertThat(new KnowledgePublicationDbo(other, 1, verified, 1).eligible(store)).isFalse();
    assertThat(new KnowledgePublicationDbo(origin, 1, source, 1).eligible(store)).isFalse();
    assertThat(new KnowledgePublicationDbo(origin, 2, verified, 2).eligible(store)).isFalse();

    final TicketMergeDbo review = tested.toBuilder().reviewOnly(true).inputs(Optional.empty())
        .verified(Optional.empty()).publicationIteration(Optional.of(1))
        .implementation(Optional.of(new ImplementationRevision(exchange, source))).build();
    when(store.reviewEvidence(id, 1)).thenReturn(Optional.of(review));
    assertThat(new KnowledgePublicationDbo(origin, 1, source, 1).eligible(store)).isTrue();
    assertThat(new KnowledgePublicationDbo(superseded, 1, source, 1).eligible(store)).isFalse();
    assertThat(new KnowledgePublicationDbo(other, 1, source, 1).eligible(store)).isFalse();
    assertThat(receipt.eligible(store)).isFalse();
  }
}
