package org.tubalabs.canai.app.report;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import java.net.URI;
import java.nio.file.Path;
import java.time.OffsetDateTime;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.tubalabs.canai.app.board.registration.BoardBaseDbo;
import org.tubalabs.canai.app.report.ReportSnapshot.Status;
import org.tubalabs.canai.board.ticket.TicketId;

class BlogReceiptsTest {
  @Test
  void keepsLegacyPublicationAndDeduplicatesVideoRecovery(@TempDir Path root) throws IOException {
    final BoardBaseDbo board = new BoardBaseDbo("team", "Team", "local", null);
    final ReportJournal journal = new ReportJournal(root.resolve("board"), board);
    final TicketId ticket = new TicketId("CA-261220-ABC234");
    final PublicationDbo first = new PublicationDbo(ticket, 3, "Title", Status.TESTING,
        OffsetDateTime.now(), false, Optional.empty(), Optional.empty(), Optional.empty(),
        Optional.empty());
    journal.confirm(first);
    final BlogReceipts log = journal.receipts();
    assertThat(log.history(ticket)).singleElement().satisfies(row -> {
      assertThat(row.article()).isEmpty();
      assertThat(row.confirmed()).isEqualTo(first.published().toInstant());
    });
    final PublicationDbo video = first.toBuilder().videos(Optional.of(UUID.randomUUID())).build();
    final URI article = URI.create("https://example.org/post");
    log.record(Optional.of(first), video, article);
    log.record(Optional.of(first), video, article);
    assertThat(log.history(ticket)).extracting(BlogReceiptDbo::article)
        .containsExactlyInAnyOrder(Optional.empty(), Optional.of(article));
    assertThat(log.history(new TicketId("CA-261220-XYZ234"))).isEmpty();
  }
}
