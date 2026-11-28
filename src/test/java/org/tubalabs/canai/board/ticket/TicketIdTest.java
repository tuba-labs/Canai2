package org.tubalabs.canai.board.ticket;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;

import org.junit.jupiter.api.Test;

class TicketIdTest {
  @Test
  void exposesTheFullIdAndItsSuffix() {
    final TicketId id = new TicketId("CA-260101-ABC234");

    assertThat(id.shortId()).isEqualTo("ABC234");
    assertThat(id.toString()).isEqualTo(id.value());
    assertThat(new TicketId(id.value())).isEqualTo(id);
  }

  @Test
  void rejectsValuesOutsideTheTicketIdFormat() {
    assertThatIllegalArgumentException().isThrownBy(() -> new TicketId("CA-260101-ABC01I"));
    assertThatIllegalArgumentException().isThrownBy(() -> new TicketId("260101-ABC234"));
  }
}
