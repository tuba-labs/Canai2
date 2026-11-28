package org.tubalabs.canai.board.ticket.persistence;

import java.io.IOException;
import java.nio.file.Path;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.io.TempDir;
import org.tubalabs.canai.board.ticket.TicketDbo;
import org.tubalabs.canai.board.ticket.TicketId;
import org.tubalabs.canai.board.ticket.TicketPriority;
import org.tubalabs.canai.integration.ai.AIEffort;
import org.tubalabs.canai.integration.ai.AIModel;
import org.tubalabs.canai.integration.ai.EngineChoice;
import org.tubalabs.canai.tools.IdGenerator;

abstract class TicketRepositoryFixture {
  static final Clock CLOCK = Clock.fixed(Instant.parse("2026-11-28T01:30:00Z"), ZoneOffset.UTC);
  static final EngineChoice ENGINE = new EngineChoice("fixture", new AIModel("sample"),
      AIEffort.HIGH);
  @TempDir
  Path checkout;
  TicketGitRepoStorage store;

  @BeforeEach
  void open() throws IOException {
    store = new TicketGitRepoStorage(checkout, new IdGenerator(), CLOCK);
  }

  TicketDbo create() {
    return store.tickets().createTicket("Ticket title", "First line\r\nSecond line.\n",
        TicketPriority.HIGH);
  }

  Path active(TicketId id) {
    return checkout.resolve(".canai/tickets").resolve(id.value());
  }

  Path archived(TicketId id) {
    return checkout.resolve(".canai/tickets_done/2026-11").resolve(id.value());
  }
}
