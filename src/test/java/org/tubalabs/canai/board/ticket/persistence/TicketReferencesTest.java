package org.tubalabs.canai.board.ticket.persistence;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.io.IOException;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.tubalabs.canai.board.ticket.TicketDbo;
import org.tubalabs.canai.board.ticket.TicketId;
import org.tubalabs.canai.board.ticket.TicketOptimisticLockingException;
import org.tubalabs.canai.board.ticket.TicketReferenceDbo;
import org.tubalabs.canai.board.ticket.boardstate.TicketStatus;
import org.tubalabs.canai.board.ticket.persistence.records.ChildRecords;
import org.tubalabs.canai.board.ticket.persistence.records.TicketDocuments;

class TicketReferencesTest extends TicketRepositoryFixture {
  @Test
  void storesDirectChildrenAndRemovesBothEndsFromEitherTicket() throws IOException {
    final TicketDbo closed = store.tickets().saveTicket(create().toBuilder()
        .status(TicketStatus.DONE).build());
    final TicketId owner = create().id();
    final TicketId peer = create().id();
    store.references().replace(owner, List.of(), List.of(closed.id(), peer));
    open();
    final ChildRecords<TicketReferenceDbo> rows = rows();
    assertThat(rows.requireAll(owner)).containsExactlyInAnyOrder(
        rows.requireAll(closed.id()).getFirst().reverse(),
        rows.requireAll(peer).getFirst().reverse());
    assertThat(store.references().list(closed.id())).containsExactly(owner);
    assertThat(store.dependencies().list(owner)).isEmpty();
    assertThatThrownBy(() -> store.references().replace(peer, List.of(), List.of(closed.id())))
        .isInstanceOf(TicketOptimisticLockingException.class);
    store.references().replace(closed.id(), List.of(owner), List.of());
    open();
    assertThat(rows().requireAll(closed.id())).isEmpty();
    assertThat(rows().requireAll(owner)).singleElement()
        .extracting(TicketReferenceDbo::target).isEqualTo(peer);
    assertThat(store.tickets().find(closed.id())).contains(closed);
  }

  @Test
  void rejectsInvalidSelectionBeforeWritingAndIgnoresInterruptedPairs() throws IOException {
    final TicketId owner = create().id();
    final TicketId other = create().id();
    assertThatThrownBy(() -> store.references().replace(owner, List.of(),
        List.of(other, new TicketId("CA-261226-ABC234"))))
        .isInstanceOf(IllegalArgumentException.class);
    assertThat(rows().requireAll(other)).isEmpty();
    rows().create(other, () -> new TicketReferenceDbo(other, UUID.randomUUID(), owner));
    open();
    assertThat(store.references().list(other)).isEmpty();
    store.references().replace(owner, List.of(), List.of(other));
    assertThat(store.references().list(other)).containsExactly(owner);
  }

  private ChildRecords<TicketReferenceDbo> rows() {
    return new ChildRecords<>(store.merges().board(), new TicketDocuments().references());
  }
}
