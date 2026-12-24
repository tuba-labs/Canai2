package org.tubalabs.canai.board.ticket.persistence;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.io.IOException;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.tubalabs.canai.board.ticket.TicketDbo;
import org.tubalabs.canai.board.ticket.TicketDraft;
import org.tubalabs.canai.board.ticket.TicketId;
import org.tubalabs.canai.board.ticket.TicketOptimisticLockingException;
import org.tubalabs.canai.board.ticket.TicketPriority;
import org.tubalabs.canai.board.ticket.boardstate.TicketStatus;
import org.tubalabs.canai.board.ticket.persistence.MemoryTickets.Failure;
import org.tubalabs.canai.board.ticket.persistence.TicketGitRepoStorage.Origin;
import org.tubalabs.canai.board.ticket.testablegoal.TicketTestableGoalDbo;

class MemoryTicketsTest extends TicketRepositoryFixture {
  private final TicketDraft draft = new TicketDraft("Example", "Description", TicketPriority.HIGH,
      false, ENGINE, ENGINE);

  @Test
  void fileAndMemoryEnforceTheSameVersionSnapshotAndBatchContract() throws IOException {
    check(store);
    check(new MemoryTickets(CLOCK, DEFAULTS).store);
  }

  private void check(TicketGitRepoStorage repository) {
    final UUID batch = UUID.randomUUID();
    final Origin origin = new Origin(UUID.randomUUID(), UUID.randomUUID(), Optional.of(batch));
    final TicketDbo initial = repository.register(draft, List.of(), List.of("First"), List.of(),
        "tester", List.of(), Optional.of(origin), List.of());
    final TicketId id = initial.id();
    assertThat(initial.version()).isOne();
    assertThatThrownBy(() -> repository.tickets().saveTicket(initial))
        .isInstanceOf(TicketOptimisticLockingException.class);
    repository.batches().publish(batch);
    final TicketTestableGoalDbo second = repository.goals().add(id, 1, "tester", "Second");
    final List<TicketTestableGoalDbo> snapshot = repository.readSnapshot(id, () -> {
      assertThat(repository.metadata(id).version()).isOne();
      return repository.goals().list(id, false);
    });
    assertThatThrownBy(() -> repository.readSnapshot(id, () ->
        repository.goals().add(id, 2, "tester", "Invalid")))
        .isInstanceOf(IllegalStateException.class);
    repository.goals().edit(id, second.id(), 1, "Edited");
    assertThat(snapshot).extracting(TicketTestableGoalDbo::text).containsExactly("First", "Second");
    final TicketDbo newer = repository.tickets().saveTicket(initial.toBuilder()
        .title("Updated").status(TicketStatus.TEST).build());
    assertThat(newer.version()).isEqualTo(2);
    assertThat(newer.responseVersion()).isOne();
    assertThatThrownBy(() -> repository.tickets().saveTicket(initial))
        .isInstanceOf(TicketOptimisticLockingException.class);
    assertThat(repository.tickets().find(id)).contains(newer);
    assertThat(repository.goals().list(id, false)).extracting(TicketTestableGoalDbo::text)
        .containsExactly("First", "Edited");
  }

  @Test
  void failuresAndRecordsAreIsolatedEvenForIdenticalIds() throws IOException {
    final MemoryTickets one = new MemoryTickets(CLOCK, DEFAULTS);
    final MemoryTickets two = new MemoryTickets(CLOCK, DEFAULTS);
    one.failNext(Failure.BEFORE_REGISTRATION);
    final TicketId id = two.store.tickets().createTicket(draft).id();
    assertThatThrownBy(() -> one.store.tickets().createTicket(draft))
        .isInstanceOf(TicketStorageException.class);
    assertThat(one.store.history().allIds()).isEmpty();
    one.store.tickets().createTicket(draft.toBuilder().candidateId(Optional.of(id)).build());
    one.store.goals().add(id, 1, "tester", "Local");
    assertThat(two.store.goals().list(id, false)).isEmpty();
  }
}
