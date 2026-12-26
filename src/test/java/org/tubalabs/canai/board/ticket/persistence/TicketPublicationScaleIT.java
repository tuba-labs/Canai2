package org.tubalabs.canai.board.ticket.persistence;

import static org.assertj.core.api.Assertions.assertThat;

import com.sun.management.ThreadMXBean;
import java.io.IOException;
import java.lang.management.ManagementFactory;
import java.nio.file.Path;
import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Random;
import java.util.UUID;
import java.util.function.IntFunction;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.tubalabs.canai.board.ticket.TicketId;
import org.tubalabs.canai.board.ticket.TicketMetadata;
import org.tubalabs.canai.board.ticket.boardstate.TicketStatus;
import org.tubalabs.canai.board.ticket.persistence.files.TicketChange;
import org.tubalabs.canai.board.ticket.persistence.files.TicketNotice;
import org.tubalabs.canai.board.ticket.persistence.records.TicketDocuments;

/** Isolate publication work from event replay, file IO and the cost of decoding a ticket. */
@Tag("manual-integration")
class TicketPublicationScaleIT extends TicketRepositoryFixture {
  private final ThreadMXBean threads = ManagementFactory.getPlatformMXBean(ThreadMXBean.class);
  private volatile Object result;

  @Test
  void measure() throws IOException {
    assertThat(threads.isThreadAllocatedMemoryEnabled()).isTrue();
    final TicketMetadata template = create().metadata();
    final TicketDocuments documents = new TicketDocuments();
    final TicketBoard board = new TicketBoard(checkout, CLOCK, () -> DEFAULTS, documents);
    for (final int scale : List.of(1, 10, 100)) {
      final int active = 30 * scale;
      final int archived = 100 * scale;
      final Publications data = new Publications(template, active, archived);
      final PublishedTickets base = data.publish(PublishedTickets.empty(), data.initial);
      assertThat(base.active()).hasSize(active);
      assertThat(base.archive()).hasSize(archived);
      final TicketBoard pinned = new TicketBoard(board, () -> DEFAULTS, documents, base);
      System.out.printf("Active %d archived %d%n", active, archived);
      sample("edit", 120, i -> data.replace(base, data.edits, i));
      sample("child", 120, i -> data.replace(base, data.children, i));
      sample("archive", 120, i -> data.replace(base, data.archives, i));
      sample("reopen", 120, i -> data.replace(base, data.reopened, i));
      sample("refresh", 3, i -> data.publish(base, data.refreshed));
      sample("revisions", 120, i -> pinned.activeRevisions());
    }
  }

  private void sample(String operation, int count, IntFunction<?> run) {
    final long[] allocated = new long[5];
    final long[] nanos = new long[5];
    for (int batch = -2; batch < allocated.length; batch++) {
      final long start = threads.getCurrentThreadAllocatedBytes();
      final long time = System.nanoTime();
      for (int i = 0; i < count; i++) {
        result = run.apply(i);
      }
      if (batch >= 0) {
        nanos[batch] = (System.nanoTime() - time) / count;
        allocated[batch] = (threads.getCurrentThreadAllocatedBytes() - start) / count;
      }
    }
    Arrays.sort(allocated);
    Arrays.sort(nanos);
    System.out.printf("%s %d bytes %d ns/op%n", operation, allocated[2], nanos[2]);
  }

  private static final class Publications {
    private final List<CachedTicket> initial = new ArrayList<>();
    private final List<CachedTicket> refreshed = new ArrayList<>();
    private final List<CachedTicket> edits = new ArrayList<>();
    private final List<CachedTicket> children = new ArrayList<>();
    private final List<CachedTicket> archives = new ArrayList<>();
    private final List<CachedTicket> reopened = new ArrayList<>();

    Publications(TicketMetadata template, int active, int archived) {
      final Random random = new Random(43);
      for (int i = 0; i < active + archived; i++) {
        final TicketId id = TicketId.generate(CLOCK.instant(), random);
        final TicketMetadata open = template.toBuilder().id(id).build();
        final TicketMetadata done = open.toBuilder().status(TicketStatus.DONE)
            .completed(Optional.of(OffsetDateTime.now(CLOCK))).build();
        final TicketMetadata current = i < active ? open : done;
        initial.add(ticket(current, Map.of()));
        refreshed.add(ticket(current, Map.of()));
        if (i < active) {
          edits.add(ticket(open.toBuilder().title("Edited").version(2).build(), Map.of()));
          children.add(ticket(open, Map.of(Path.of("design.md"), "A new design")));
          archives.add(ticket(done, Map.of()));
        } else {
          reopened.add(ticket(open, Map.of()));
        }
      }
    }

    private CachedTicket ticket(TicketMetadata header, Map<Path, Object> records) {
      return new CachedTicket(Path.of(header.id().value()), UUID.randomUUID(), header,
          new TicketTree(Map.of(), Map.of()), records, List.of(), TicketChange.UPDATED,
          new TicketNotice(1, header.created().toInstant(), TicketNotice.Kind.REGISTERED));
    }

    PublishedTickets replace(PublishedTickets base, List<CachedTicket> tickets, int index) {
      final CachedTicket ticket = tickets.get(index % tickets.size());
      final TicketPublication update = new TicketPublication(base);
      update.change(ticket.header().id(), ticket, false);
      return update.finish(base.pointers(), true);
    }

    PublishedTickets publish(PublishedTickets base, List<CachedTicket> tickets) {
      final TicketPublication update = new TicketPublication(base);
      for (final CachedTicket ticket : tickets) {
        update.change(ticket.header().id(), ticket, false);
      }
      return update.finish(base.pointers(), true);
    }
  }
}
