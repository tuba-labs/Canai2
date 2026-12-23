package org.tubalabs.canai.board.ticket.persistence;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.fail;

import java.io.IOException;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.jupiter.api.Test;
import org.tubalabs.canai.board.ticket.TicketDbo;
import org.tubalabs.canai.board.ticket.TicketId;
import org.tubalabs.canai.board.ticket.boardstate.TicketStatus;
import org.tubalabs.canai.board.ticket.cancellation.TicketCancellationDbo;

class TicketWithdrawalsTest extends TicketRepositoryFixture {

  @Test
  void reusesTheWithdrawalAfterRestartBeforeArchive() throws IOException {
    final TicketDbo original = store.tickets().saveTicket(create().toBuilder()
        .status(TicketStatus.RUNNING)
        .ticketSubState(Optional.of(TicketStatus.RUNNING.substate().IMPLEMENTING)).build());
    final TicketId id = original.id();
    store.cancellations().request(id, original.version(),
        store.input().request(id, original.version(), "Clarify?").id(), "Reviewer");
    final TicketCancellationDbo pending = store.cancellations().current(id).orElseThrow();
    final AtomicReference<TicketId> reserved = new AtomicReference<>();
    final String head = "c".repeat(40);
    final TicketId created = withdrawals().queue(original, pending, head, reserved::set);
    assertThat(reserved.get()).isEqualTo(created);

    open();
    final TicketCancellationDbo resumed = pending.toBuilder()
        .withdrawal(Optional.of(reserved.get())).build();
    assertThat(withdrawals().queue(original, resumed, head, ignored -> fail("Duplicate withdrawal")))
        .isEqualTo(created);
    assertThat(store.tickets().listActive()).extracting(ticket -> ticket.id())
        .containsExactlyInAnyOrder(id, created);
  }

  private TicketWithdrawals withdrawals() {
    return new TicketWithdrawals((FileTickets) store.tickets(), store.merges());
  }
}
