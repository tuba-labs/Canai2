package org.tubalabs.canai.tools;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Instant;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.tubalabs.canai.board.ticket.TicketId;

class IdGeneratorTest {
  private final IdGenerator ids = new IdGenerator();

  @Test
  void generatesTicketIdsUsingTheUtcDate() {
    final TicketId id = ids.generateTicketId(Instant.parse("2025-12-31T23:59:59-02:00"));

    assertThat(id.value()).matches("CA-260101-[A-HJ-NP-Z2-9]{6}");
  }

  @Test
  void generatesVersionFourUuids() {
    final UUID id = ids.generateUuid();

    assertThat(id.version()).isEqualTo(4);
    assertThat(UUID.fromString(id.toString())).isEqualTo(id);
  }
}
