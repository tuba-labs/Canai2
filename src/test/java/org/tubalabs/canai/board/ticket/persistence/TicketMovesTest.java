package org.tubalabs.canai.board.ticket.persistence;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.tubalabs.canai.board.ticket.TicketDbo;
import org.tubalabs.canai.board.ticket.TicketDraft;
import org.tubalabs.canai.board.ticket.TicketId;
import org.tubalabs.canai.board.ticket.TicketOptimisticLockingException;
import org.tubalabs.canai.board.ticket.TicketPriority;
import org.tubalabs.canai.board.ticket.attachments.TicketAttachmentUpload;
import org.tubalabs.canai.board.ticket.boardstate.TicketStatus;
import org.tubalabs.canai.board.ticket.input.TicketInputDbo;
import org.tubalabs.canai.board.ticket.persistence.TicketMoves.Review;
import org.tubalabs.canai.board.ticket.work.TicketLeaseDbo;
import org.tubalabs.canai.tools.IdGenerator;

class TicketMovesTest extends TicketRepositoryFixture {
  private final TicketDraft draft = new TicketDraft("Move me", "Text\r\n", TicketPriority.HIGH,
      false, ENGINE, ENGINE, "feature");
  @TempDir
  Path other;
  private TicketGitRepoStorage target;

  @BeforeEach
  void openTarget() throws IOException {
    target = new TicketGitRepoStorage(other, new IdGenerator(), CLOCK, () -> DEFAULTS);
  }

  @Test
  void transfersOneIntactTicketAndPublishesBothViews() throws IOException {
    final byte[] bytes = {0, -1, 7};
    final TicketAttachmentUpload file = new TicketAttachmentUpload("evidence.bin",
        "application/octet-stream", () -> new ByteArrayInputStream(bytes));
    final TicketDbo ticket = store.register(draft, List.of("Research"), List.of("Goal"),
        List.of(file), "Tester");
    final TicketId id = ticket.id();
    store.addHumanComment(id, ticket.version(), "Tester", "Before the move", List.of());
    final TicketGitRepoStorage.Children children = store.children(id);
    final byte[] history = Files.readAllBytes(active(id).resolve("ticket.jsonl"));
    final TicketGitRepoStorage before = store.display();
    final UUID revision = target.displayRevision();

    move(store.moves().inspect(id));

    assertThat(before.metadata(id)).isEqualTo(ticket.metadata());
    assertThat(store.display().tickets().listActive()).isEmpty();
    assertThat(target.displayRevision()).isNotEqualTo(revision);
    assertThat(target.display().tickets().listActive()).containsExactly(ticket.metadata());
    assertThat(active(id)).doesNotExist();
    open();
    openTarget();
    assertThat(store.tickets().find(id)).isEmpty();
    assertThat(target.tickets().find(id)).contains(ticket);
    assertThat(target.children(id)).isEqualTo(children);
    assertThat(target.comments().list(id)).hasSize(1);
    assertThat(other.resolve(checkout.relativize(active(id))).resolve("ticket.jsonl"))
        .hasBinaryContent(history);
    final ByteArrayOutputStream output = new ByteArrayOutputStream();
    target.attachments().copyContent(id, file.id(), output);
    assertThat(output.toByteArray()).isEqualTo(bytes);
  }

  @Test
  void onlyMovesRunningWorkWithAnActualBlockerAndKeepsTheRoundAnswerable() throws IOException {
    final TicketDbo running = store.tickets().saveTicket(create().toBuilder()
        .status(TicketStatus.RUNNING)
        .ticketSubState(Optional.of(TicketStatus.RUNNING.substate().DESIGNING)).build());
    final TicketId id = running.id();
    reject(store.moves().inspect(id), "needs input");
    final TicketInputDbo round = store.input().request(id, running.version(), "Which board?");
    move(store.moves().inspect(id));
    openTarget();
    assertThat(target.input().current(id)).contains(round);
    assertThat(target.display().blocker(id).orElseThrow().reference()).isEqualTo(round.id());
    target.input().answer(id, round.ticketVersion(), round.id(), "This one");
    assertThat(target.metadata(id).ready()).isTrue();
    assertThat(store.tickets().find(id)).isEmpty();
  }

  @Test
  void rechecksChildEditsReadinessAndWorkerOwnershipAtCommit() {
    final TicketDbo ticket = create();
    final TicketId id = ticket.id();
    final Review first = store.moves().inspect(id);
    store.addHumanComment(id, ticket.version(), "Tester", "Late edit", List.of());
    reject(first, "changed");
    final Review next = store.moves().inspect(id);
    final TicketLeaseDbo lease = store.leases().claim(ticket.metadata(), UUID.randomUUID(),
        Instant.EPOCH).orElseThrow();
    reject(next, "worker");
    store.leases().release(lease);
    store.tickets().saveTicket(ticket.toBuilder().ready(true).build());
    reject(next, "changed");
    reject(store.moves().inspect(id), "ready");
    assertThat(store.metadata(id).ready()).isTrue();
    assertThat(target.tickets().find(id)).isEmpty();
  }

  @Test
  void neverOverwritesPendingActiveOrArchivedDestinations() throws IOException {
    final TicketDbo ticket = create();
    final TicketId id = ticket.id();
    final Review review = store.moves().inspect(id);
    assertThatThrownBy(() -> store.moves().move(id, ticket.version(), review.sequence(),
        store.moves())).isInstanceOf(TicketOptimisticLockingException.class);
    final Path pending = Files.createDirectories(other.resolve(".canai/.ticket-work/" + id));
    reject(review, "unfinished");
    Files.delete(pending);
    final TicketDbo existing = target.tickets().createTicket(draft.toBuilder()
        .candidateId(Optional.of(id)).build());
    reject(review, "already");
    final TicketDbo done = target.tickets().saveTicket(existing.toBuilder()
        .status(TicketStatus.DONE).build());
    reject(review, "already");
    assertThat(store.tickets().find(id)).contains(ticket);
    assertThat(target.tickets().find(id)).contains(done);
  }

  @Test
  void refusesToPublishUnrelatedFilesOrIncompleteAttachments() throws IOException {
    final TicketDbo ticket = create();
    final Path extra = Files.writeString(active(ticket.id()).resolve("local.txt"), "unrelated");
    final Review review = store.moves().inspect(ticket.id());
    assertThatThrownBy(() -> move(review)).isInstanceOf(TicketStorageException.class);
    assertThat(extra).hasContent("unrelated");
    assertThat(store.tickets().find(ticket.id())).contains(ticket);
    Files.delete(extra);
    final TicketAttachmentUpload upload = new TicketAttachmentUpload("notes.txt", "text/plain",
        () -> new ByteArrayInputStream(new byte[]{1, 2, 3}));
    final TicketDbo withFile = store.register(draft, List.of(), List.of(), List.of(upload), "user");
    final Review changed = store.moves().inspect(withFile.id());
    Files.delete(active(withFile.id()).resolve("attachments").resolve(upload.id().toString())
        .resolve("notes.txt"));
    assertThatThrownBy(() -> move(changed)).isInstanceOf(TicketStorageException.class);
    assertThat(store.tickets().find(withFile.id())).contains(withFile);
    assertThat(target.tickets().listActive()).isEmpty();
  }

  @Test
  void keepsTheTicketWithItsInvestigationReceipt() {
    final TicketGitRepoStorage.Origin origin = new TicketGitRepoStorage.Origin(UUID.randomUUID(),
        UUID.randomUUID(), Optional.of(UUID.randomUUID()));
    final TicketDbo linked = store.register(draft, List.of(), List.of(), List.of(), "user",
        List.of(), Optional.of(origin));
    store.batches().publish(origin.batch().orElseThrow());
    reject(store.moves().inspect(linked.id()), "investigation");
    assertThat(target.tickets().listActive()).isEmpty();
  }

  @Test
  void leavesBoardLocalLinksIntactInBothDirections() {
    final TicketId first = create().id();
    final TicketId second = store.register(draft, List.of(), List.of(), List.of(), "user",
        List.of(), Optional.empty(), List.of(first)).id();
    reject(store.moves().inspect(first), second.value());
    reject(store.moves().inspect(second), "prerequisites");
    final TicketId peer = create().id();
    store.references().replace(peer, List.of(), List.of(first));
    reject(store.moves().inspect(peer), "See");
    assertThat(store.references().list(first)).containsExactly(peer);
    assertThat(store.dependencies().list(second)).containsExactly(first);
    assertThat(target.tickets().listActive()).isEmpty();
  }

  private void reject(Review review, String message) {
    assertThatThrownBy(() -> move(review)).isInstanceOf(TicketOptimisticLockingException.class)
        .hasMessageContaining(message);
  }

  private void move(Review review) {
    store.moves().move(review.ticket().id(), review.ticket().version(), review.sequence(),
        target.moves());
  }
}
