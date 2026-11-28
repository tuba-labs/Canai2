package org.tubalabs.canai.board.ticket.persistence;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.FileTime;
import java.time.YearMonth;
import java.util.ArrayDeque;
import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.Test;
import org.tubalabs.canai.board.ticket.TicketDbo;
import org.tubalabs.canai.board.ticket.TicketId;
import org.tubalabs.canai.board.ticket.TicketOptimisticLockingException;
import org.tubalabs.canai.board.ticket.TicketStatus;
import org.tubalabs.canai.board.ticket.TicketStorageException;
import org.tubalabs.canai.board.ticket.comments.TicketCommentDbo;

class FileTicketsTest extends TicketRepositoryFixture {
  @Test
  void reservesFullIdsAcrossActiveAndArchivedDirectories() throws IOException {
    final TicketId done = new TicketId("CA-260518-ABC234");
    final TicketId active = new TicketId("CA-260519-ABC234");
    final TicketId next = new TicketId("CA-260519-DEF567");
    final ArrayDeque<TicketId> candidates = new ArrayDeque<>(
        List.of(done, active, done, active, next));
    store = new TicketGitRepoStorage(checkout, date -> candidates.remove(), CLOCK);
    final TicketDbo first = create();
    store.tickets().saveTicket(first.toBuilder().status(TicketStatus.DONE).build());
    assertThat(create().id()).isEqualTo(active);
    assertThat(create().id()).isEqualTo(next);
    assertThat(candidates).isEmpty();
    assertThat(archived(done)).isDirectory();
    open();
    assertThat(store.tickets().listActive()).extracting(data -> data.id())
        .containsExactly(active, next);
    assertThat(store.history().listArchived(YearMonth.of(2026, 11)))
        .extracting(data -> data.id()).containsExactly(done);
  }

  @Test
  void roundTripsCoreMetadataAndMovesTheWholeTicket() throws IOException {
    final TicketDbo initial = create();
    final TicketId id = initial.id();
    final Path description = active(id).resolve("description.md");
    Files.setLastModifiedTime(description, FileTime.fromMillis(10000));
    final FileTime savedTime = Files.getLastModifiedTime(description);
    final TicketDbo running = store.tickets().saveTicket(initial.toBuilder()
        .status(TicketStatus.RUNNING)
        .ticketSubState(Optional.of(TicketStatus.RUNNING.substate().DESIGNING))
        .ready(true).suggestedDesignEngine(Optional.of(ENGINE))
        .suggestedImplementationEngine(Optional.of(ENGINE)).build());

    assertThat(Files.getLastModifiedTime(description)).isEqualTo(savedTime);
    assertThat(Files.readString(active(id).resolve("ticket.yml")))
        .contains("RUNNING", "DESIGNING", id.value())
        .doesNotContain("First line", "class:", "testGoals");
    open();
    final TicketDbo restored = store.tickets().find(id).orElseThrow();
    assertThat(restored).isEqualTo(running);
    assertThat(restored.status()).isSameAs(TicketStatus.RUNNING);
    assertThat(restored.ticketSubState().orElseThrow()).isSameAs(
        TicketStatus.RUNNING.substate().DESIGNING);
    final TicketCommentDbo comment = store.comments().add(id, "Petter", "Keep this.");
    final TicketDbo done = store.tickets().saveTicket(running.toBuilder().status(TicketStatus.DONE)
        .ticketSubState(Optional.empty()).build());
    assertThat(done.completed()).isPresent();
    assertThat(active(id)).doesNotExist();
    assertThat(store.tickets().listActive()).isEmpty();
    open();
    assertThat(store.history().archiveMonths()).containsExactly(YearMonth.of(2026, 11));
    assertThat(store.tickets().find(id)).contains(done);
    final TicketDbo reopened = store.tickets()
        .saveTicket(done.toBuilder().status(TicketStatus.TODO).build());
    assertThat(reopened.id()).isEqualTo(id);
    assertThat(reopened.completed()).isEmpty();
    assertThat(archived(id)).doesNotExist();
    assertThat(store.comments().find(id, comment.id())).contains(comment);
    assertThat(store.tickets().listActive()).containsExactly(reopened.metadata());
  }

  @Test
  void rejectsStaleCoreWritesAndProtectsLifecycleFields() {
    final TicketDbo initial = create();
    final TicketDbo edited = store.tickets()
        .saveTicket(initial.toBuilder().title("Edited").build());
    assertThat(edited.version()).isEqualTo(initial.version() + 1);
    assertThatThrownBy(() -> store.tickets().saveTicket(initial))
        .isInstanceOf(TicketOptimisticLockingException.class);
    assertThatThrownBy(
        () -> store.tickets().saveTicket(edited.toBuilder().responseVersion(5).build()))
        .isInstanceOf(IllegalArgumentException.class);
    assertThatThrownBy(() -> store.tickets()
        .saveTicket(edited.toBuilder().created(edited.created().plusDays(1)).build()))
        .isInstanceOf(IllegalArgumentException.class);
    assertThat(store.tickets().find(initial.id())).contains(edited);
    assertThatThrownBy(() -> initial.toBuilder().title("line\nbreak").build())
        .isInstanceOf(IllegalArgumentException.class);
    assertThatThrownBy(() -> ENGINE.toBuilder().harness("provider\n").build())
        .isInstanceOf(IllegalArgumentException.class);
  }

  @Test
  void failedStagingAndOccupiedMoveDestinationsLeaveTheLastSavedTicketVisible() throws IOException {
    final TicketDbo initial = create();
    assertThat(store.tickets().listActive()).containsExactly(initial.metadata());
    assertThatThrownBy(() -> store.tickets().saveTicket(initial.toBuilder().text("\uD800").build()))
        .isInstanceOf(TicketStorageException.class);
    assertThat(store.tickets().find(initial.id())).contains(initial);
    final Path destination = Files.createDirectories(archived(initial.id()));
    Files.writeString(destination.resolve("user-data"), "Keep me");
    assertThatThrownBy(
        () -> store.tickets().saveTicket(initial.toBuilder().status(TicketStatus.DONE).build()))
        .isInstanceOf(TicketStorageException.class);
    assertThat(store.tickets().listActive()).containsExactly(initial.metadata());
    assertThat(store.tickets().find(initial.id())).contains(initial);
    assertThat(Files.readString(destination.resolve("user-data"))).isEqualTo("Keep me");
  }
}
