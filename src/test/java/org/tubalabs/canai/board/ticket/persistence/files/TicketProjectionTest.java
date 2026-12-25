package org.tubalabs.canai.board.ticket.persistence.files;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import java.nio.file.Path;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.tubalabs.canai.board.ticket.TicketId;
import org.tubalabs.canai.board.ticket.persistence.TicketRepositoryFixture;

class TicketProjectionTest extends TicketRepositoryFixture {
  @Test
  void eachCommitAdvancesTheLoadedStateWithoutAStatusChange() throws IOException {
    final TicketId id = create().id();
    final Path root = active(id);
    final TicketFiles files = new TicketFiles(checkout);
    final TicketTransactions writes = new TicketTransactions(files, CLOCK);
    final TicketState state = files.events.load(root).state();
    final String metadata = state.text().get("ticket.yml");
    assertThat(state.sequence()).isOne();

    try (final TicketWrite write = writes.begin(id, root)) {
      write.text("description.md", "Updated");
      write.update();
    }
    assertThat(state.sequence()).isEqualTo(2);
    assertThat(files.events.load(root).state()).isSameAs(state);
    assertThat(files.text(root.resolve("description.md"))).isEqualTo("Updated");

    final UUID child = UUID.randomUUID();
    try (final TicketWrite write = writes.begin(id, root)) {
      write.child("comments", child).text("body.md", "Details");
      write.update();
    }
    assertThat(state.sequence()).isEqualTo(3);
    assertThat(files.events.load(root).state()).isSameAs(state);
    final Path comments = root.resolve("comments");
    assertThat(files.entries(comments)).containsExactly(comments.resolve(child.toString()));
    assertThat(files.text(comments.resolve(child.toString()).resolve("body.md")))
        .isEqualTo("Details");
    assertThat(state.text().get("ticket.yml")).isEqualTo(metadata);
    files.clearEvents();
    assertThat(files.events.load(root).state().text()).isEqualTo(state.text());
  }
}
