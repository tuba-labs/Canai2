package org.tubalabs.canai.board.ticket;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;

import java.time.OffsetDateTime;
import java.util.Map;
import java.util.Optional;
import org.junit.jupiter.api.Test;

class TicketStatusTest {
  @Test
  void exposesTypedRunningProgress() {
    final TicketSubState progress = TicketSubState.valueOf("IMPLEMENTING");
    assertThat(progress).isSameAs(TicketStatus.RUNNING.substate().IMPLEMENTING);
    assertThat(progress.status()).isSameAs(TicketStatus.RUNNING);
  }

  @Test
  void aTicketOnlyAcceptsSubstatesOwnedByItsStatus() {
    final TicketSubState step = TicketStatus.RUNNING.substate().IMPLEMENTING;
    final TicketDbo ticket = new TicketDbo(new TicketId("CA-260101-ABC234"), 1, "Title", "",
        TicketPriority.MEDIUM, TicketStatus.RUNNING, Optional.of(step),
        Optional.empty(), Optional.empty(), true, OffsetDateTime.parse("2026-01-01T00:00:00Z"),
        Optional.empty(), 0);

    assertThat(ticket.ticketSubState()).contains(step);
    assertThatIllegalArgumentException()
        .isThrownBy(() -> ticket.toBuilder().status(TicketStatus.TEST).build());
    assertThat(ticket.toBuilder().status(TicketStatus.TEST)
        .ticketSubState(Optional.empty()).build().ticketSubState()).isEmpty();
  }

  @Test
  void resolvesStableStatusNamesToSingletons() {
    final Map<String, TicketStatus> statuses = Map.of(
        "TODO", TicketStatus.TODO, "RUNNING", TicketStatus.RUNNING,
        "TEST", TicketStatus.TEST, "DONE", TicketStatus.DONE);

    for (final Map.Entry<String, TicketStatus> entry : statuses.entrySet()) {
      final TicketStatus status = entry.getValue();
      assertThat(TicketStatus.valueOf(entry.getKey())).isSameAs(status);
      assertThat(status.name()).isEqualTo(entry.getKey());
    }
  }
}
