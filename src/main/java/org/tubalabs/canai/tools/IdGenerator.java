package org.tubalabs.canai.tools;

import java.time.Instant;
import java.util.UUID;
import java.util.concurrent.ThreadLocalRandom;
import org.springframework.stereotype.Service;
import org.tubalabs.canai.board.ticket.TicketId;
import org.tubalabs.canai.board.ticket.TicketIdGenerator;

@Service
public class IdGenerator implements TicketIdGenerator {
  @Override
  public TicketId generateTicketId(Instant date) {
    return TicketId.generate(date, ThreadLocalRandom.current());
  }

  public UUID generateUuid() {
    return UUID.randomUUID();
  }
}
