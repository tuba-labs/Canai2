package org.tubalabs.canai.board.ticket.evidence;

import static java.util.concurrent.TimeUnit.SECONDS;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.spy;
import static org.tubalabs.canai.board.ticket.persistence.files.EventFixture.at;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import org.junit.jupiter.api.Test;
import org.tubalabs.canai.board.ticket.TicketDbo;
import org.tubalabs.canai.board.ticket.TicketId;
import org.tubalabs.canai.board.ticket.TicketOptimisticLockingException;
import org.tubalabs.canai.board.ticket.boardstate.TicketStatus;
import org.tubalabs.canai.board.ticket.evidence.TicketQueries.Details;
import org.tubalabs.canai.board.ticket.evidence.TicketQueries.Interview;
import org.tubalabs.canai.board.ticket.input.TicketInputDbo.State;
import org.tubalabs.canai.board.ticket.persistence.TicketGitRepoStorage;
import org.tubalabs.canai.board.ticket.persistence.TicketRepositoryFixture;
import org.tubalabs.canai.board.ticket.work.TicketMergeDbo;

class TicketQueriesTest extends TicketRepositoryFixture {
  @Test
  void preservesLegacyInterviewFiles() throws IOException {
    final TicketDbo running = store.tickets().saveTicket(create().toBuilder()
        .status(TicketStatus.RUNNING).build());
    final UUID round = UUID.randomUUID();
    final Path path = Files.createDirectories(active(running.id()).resolve("input")
        .resolve(round.toString()));
    at(path.resolve("metadata.yml")).write("""
        ticketId: "%s"
        id: "%s"
        sequence: 1
        ticketVersion: %d
        resumed: true
        """.formatted(running.id(), round, running.version()));
    at(path.resolve("question.md")).write("Why?");
    at(path.resolve("answer.md")).write("Reason");
    final Interview result = new TicketQueries(store).design(running.id()).rounds().getFirst();
    assertThat(result.state()).isEqualTo(State.RESUMED);
    assertThat(result.questions()).containsExactly(
        new TicketQueries.Question("Why?", Optional.of("Reason"), Optional.empty()));
    assertThat(path.resolve("questions")).doesNotExist();
  }

  @Test
  void serializesAnArchiveAndChildEditWithAnInFlightReadAndRefresh() throws Exception {
    final TicketDbo ticket = create();
    final TicketId id = ticket.id();
    final UUID goal = store.goals().add(id, 0, "human", "Before").id();
    final CountDownLatch reading = new CountDownLatch(1);
    final CountDownLatch writing = new CountDownLatch(1);
    final TicketGitRepoStorage observed = spy(store);
    doAnswer(invocation -> {
      reading.countDown();
      assertThat(writing.await(10, SECONDS)).isTrue();
      return invocation.callRealMethod();
    }).when(observed).description(id);
    try (final ExecutorService pool = Executors.newVirtualThreadPerTaskExecutor()) {
      final Future<Details> result = pool.submit(() -> new TicketQueries(observed).ticket(id));
      assertThat(reading.await(10, SECONDS)).isTrue();
      final Future<?> edit = pool.submit(() -> {
        writing.countDown();
        store.goals().edit(id, goal, 0, "After");
        store.tickets().saveTicket(ticket.toBuilder().text("Changed").status(TicketStatus.DONE)
            .build());
        store.refresh();
      });
      final Details before = result.get(10, SECONDS);
      assertThat(before.summary().status()).isSameAs(TicketStatus.TODO);
      assertThat(before.description()).isEqualTo(ticket.text());
      assertThat(before.goals().getFirst().text()).isEqualTo("Before");
      edit.get(10, SECONDS);
    }
    final Details after = new TicketQueries(store).ticket(id);
    assertThat(after.summary().status()).isSameAs(TicketStatus.DONE);
    assertThat(after.description()).isEqualTo("Changed");
    assertThat(after.goals().getFirst().text()).isEqualTo("After");
  }

  @Test
  void retriesIfAMergeChildChangesDuringTheReleaseLookup() {
    final TicketDbo testing = store.tickets().saveTicket(create().toBuilder()
        .status(TicketStatus.TEST).build());
    final TicketId id = testing.id();
    final TicketGitRepoStorage observed = spy(store);
    doAnswer(invocation -> {
      // Acquiring the index write lock would fail if the origin snapshot was still held.
      assertThat(store.checkpoint(() -> true)).isTrue();
      store.merges().create(id, () -> new TicketMergeDbo(id, TicketMergeDbo.key(id),
          "a".repeat(40), Optional.empty(), Optional.empty()));
      return store.releases();
    }).when(observed).releases();
    assertThatThrownBy(() -> new TicketQueries(observed).history(id))
        .isInstanceOf(TicketOptimisticLockingException.class);
    assertThat(store.metadata(id).version()).isEqualTo(testing.version());
  }

  @Test
  void filtersEntireSensitiveFieldsBeforePagingAndKeepsOrdinaryProse() {
    final String prose = """
        Basic functionality
        https://private-user:private-pass@example.com
        api_key = "private value"
        Authorization: Basic private-auth
        github_pat_private123
        -----BEGIN OPENSSH PRIVATE KEY-----
        private-material
        -----END OPENSSH PRIVATE KEY-----
        .canai/tickets/CA-261218-3CK7MC/attachments/private-doc
        End.
        """;
    assertThat(EvidenceText.safe(prose)).contains("Basic functionality", "End.", "[redacted]")
        .doesNotContain("private", ".canai");
  }
}
