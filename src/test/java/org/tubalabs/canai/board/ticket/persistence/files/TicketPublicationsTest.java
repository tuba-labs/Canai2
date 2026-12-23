package org.tubalabs.canai.board.ticket.persistence.files;

import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;

import java.nio.file.Path;
import java.util.List;
import java.util.concurrent.FutureTask;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import org.junit.jupiter.api.Test;
import org.tubalabs.canai.board.ticket.TicketId;

class TicketPublicationsTest {
  @Test
  void rechecksAnAlreadyReadTicketAndNewMembershipBeforeDeciding() throws Exception {
    final TicketPublications publications = new TicketPublications();
    final TicketId first = new TicketId("CA-261223-ABC234");
    final Path original = Path.of(first.value());
    final Path added = Path.of("CA-261223-DEF567");
    final AtomicBoolean updated = new AtomicBoolean();
    final FutureTask<Void> update = new FutureTask<>(() -> {
      publications.publish(first, () -> {
        updated.set(true);
        return null;
      });
      return null;
    });
    publications.review(() -> updated.get() ? List.of(original, added) : List.of(original),
        path -> {
          if (!updated.get()) {
            final Thread worker = Thread.ofPlatform().daemon().start(update);
            await().until(() -> worker.getState() == Thread.State.WAITING);
            return "before";
          }
          return path.equals(original) ? "after" : "new";
        }, evidence -> assertThat(evidence).containsExactly("after", "new"));
    update.get(5, TimeUnit.SECONDS);
  }
}
