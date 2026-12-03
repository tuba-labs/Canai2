package org.tubalabs.canai.board.ticket.persistence;

import java.io.IOException;
import java.nio.file.Path;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.Optional;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.io.TempDir;
import org.tubalabs.canai.board.BoardSettingsDbo;
import org.tubalabs.canai.board.ticket.TicketDbo;
import org.tubalabs.canai.board.ticket.TicketDraft;
import org.tubalabs.canai.board.ticket.TicketId;
import org.tubalabs.canai.board.ticket.TicketPriority;
import org.tubalabs.canai.integration.ai.AIEffort;
import org.tubalabs.canai.integration.ai.AIModel;
import org.tubalabs.canai.integration.ai.EngineChoice;
import org.tubalabs.canai.tools.IdGenerator;

public abstract class TicketRepositoryFixture {
  protected static final Clock CLOCK = Clock.fixed(Instant.parse("2026-11-28T01:30:00Z"),
      ZoneOffset.UTC);
  protected static final EngineChoice ENGINE = new EngineChoice("fixture", new AIModel("sample"),
      AIEffort.HIGH);
  protected static final BoardSettingsDbo DEFAULTS = BoardSettingsDbo.builder()
      .suggestedDesignEngine(Optional.of(ENGINE))
      .suggestedImplementationEngine(Optional.of(ENGINE)).build();
  @TempDir
  protected Path checkout;
  protected TicketGitRepoStorage store;

  @BeforeEach
  protected void open() throws IOException {
    store = new TicketGitRepoStorage(checkout, new IdGenerator(), CLOCK, () -> DEFAULTS);
  }

  protected TicketDbo create() {
    return store.tickets().createTicket(new TicketDraft("Ticket title",
        "First line\r\nSecond line.\n", TicketPriority.HIGH, false, ENGINE, ENGINE));
  }

  protected Path active(TicketId id) {
    return checkout.resolve(".canai/tickets").resolve(id.value());
  }

  protected Path archived(TicketId id) {
    return checkout.resolve(".canai/tickets_done/2026-11").resolve(id.value());
  }
}
