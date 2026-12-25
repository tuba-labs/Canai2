package org.tubalabs.canai.board.ticket.persistence;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.Test;
import org.tubalabs.canai.board.ticket.ReleaseCandidate;
import org.tubalabs.canai.board.ticket.TicketDbo;
import org.tubalabs.canai.board.ticket.TicketDraft;
import org.tubalabs.canai.board.ticket.TicketId;
import org.tubalabs.canai.board.ticket.boardstate.TicketStatus;
import org.tubalabs.canai.board.ticket.persistence.records.TicketDocuments;
import org.tubalabs.canai.integration.git.MergeRefs;
import org.tubalabs.canai.tools.CanaiDirectory;
import org.tubalabs.canai.tools.IdGenerator;

class TicketPublicationTest extends TicketRepositoryFixture {
  @Test
  void reusesUntouchedIndexesAndIgnoresUnchangedOrFailedReads() throws IOException {
    final TicketDbo draft = create();
    final TicketId done = store.tickets().saveTicket(create().toBuilder()
        .status(TicketStatus.DONE).build()).id();
    final TicketBoard board = new TicketBoard(checkout, CLOCK, () -> DEFAULTS,
        new TicketDocuments());
    board.refresh();
    final PublishedTickets original = board.cache.view();
    final TicketPublication unchanged = new TicketPublication(original);
    unchanged.change(draft.id(), original.require(draft.id()), false);
    unchanged.change(done, null, true);
    assertThat(unchanged.finish(original.pointers(), true)).isSameAs(original);

    store.tickets().saveTicket(draft.toBuilder().title("Edited").build());
    board.cache.refresh(true, false, false);
    final PublishedTickets edited = board.cache.view();
    assertThat(edited.archive()).isSameAs(original.archive());
    assertThat(edited.require(draft.id()).header().title()).isEqualTo("Edited");
    assertThat(edited.activeRevisions().get(draft.id()))
        .isNotEqualTo(original.activeRevisions().get(draft.id()));

    board.cache.reload(true);
    final PublishedTickets reloaded = board.cache.view();
    assertThat(reloaded.active()).isSameAs(edited.active());
    assertThat(reloaded.activeRevisions()).isSameAs(edited.activeRevisions());
    assertThat(reloaded.require(done).revision()).isNotEqualTo(edited.require(done).revision());
  }

  @Test
  void pinnedReaderSurvivesChildEditArchiveAndReopen() throws Exception {
    final TicketDbo draft = create();
    final TicketId id = draft.id();
    final TicketId other = create().id();
    final TicketGitRepoStorage pinned = store.display();
    final Map<TicketId, UUID> revisions = pinned.activeRevisions();
    final UUID original = revisions.get(id);
    assertThat(store.activeRevisions()).isSameAs(revisions);
    assertThatThrownBy(() -> revisions.remove(id))
        .isInstanceOf(UnsupportedOperationException.class);

    final CountDownLatch archived = new CountDownLatch(1);
    final CountDownLatch resume = new CountDownLatch(1);
    try (final ExecutorService pool = Executors.newVirtualThreadPerTaskExecutor()) {
      final Future<TicketGitRepoStorage> writer = pool.submit(() -> {
        store.comments().add(id, "tester", "New child");
        final TicketGitRepoStorage edited = store.display();
        final TicketDbo done = store.tickets().saveTicket(draft.toBuilder()
            .status(TicketStatus.DONE).build());
        archived.countDown();
        assertThat(resume.await(10, TimeUnit.SECONDS)).isTrue();
        store.tickets().saveTicket(done.toBuilder().status(TicketStatus.TODO).build());
        return edited;
      });
      try {
        assertThat(archived.await(10, TimeUnit.SECONDS)).isTrue();
        assertThat(pinned.comments().list(id)).isEmpty();
        assertThat(pinned.tickets().find(id)).contains(draft);
        assertThat(pinned.activeRevisions()).containsEntry(id, original);
        final TicketGitRepoStorage done = store.display();
        assertThat(done.activeRevisions()).containsOnlyKeys(other);
        assertThat(done.metadata(id).status()).isEqualTo(TicketStatus.DONE);
        assertThat(done.comments().list(id)).hasSize(1);
      } finally {
        resume.countDown();
      }
      final TicketGitRepoStorage edited = writer.get();
      assertThat(edited.metadata(id)).isEqualTo(draft.metadata());
      assertThat(edited.comments().list(id)).hasSize(1);
      assertThat(edited.activeRevisions().get(id)).isNotEqualTo(original);
      assertThat(store.activeRevisions()).containsEntry(id, store.displayRevision(id))
          .containsEntry(other, revisions.get(other));
      assertThat(store.displayRevision(id)).isNotIn(original, edited.displayRevision(id));
      assertThat(pinned.activeRevisions()).containsEntry(id, original);
    }
  }

  @Test
  void refreshPublishesMovesFailuresAndReleasePointerTogether() throws IOException {
    final TicketDbo item = create();
    final TicketGitRepoStorage before = store.display();
    final TicketGitRepoStorage external = new TicketGitRepoStorage(checkout, new IdGenerator(),
        CLOCK, () -> DEFAULTS);
    external.tickets().saveTicket(item.toBuilder().status(TicketStatus.DONE).build());
    final String commit = "a".repeat(40);
    final ReleaseCandidate release = new ReleaseCandidate(commit, "test", "deploy", "rc");
    final TicketId id = external.tickets().newDraftId();
    final TicketDbo draft = external.tickets().createTicket(
        TicketDraft.release(release, id, CLOCK.instant(), ENGINE, ENGINE));
    external.releases().start(id, draft.version(),
        new MergeRefs("test", commit, "deploy", commit, Optional.of("rc")), ignored -> true);
    final TicketDbo pending = external.tickets().createTicket(
        new TicketDraft("Interrupted", "", item.priority(), false, ENGINE, ENGINE));
    final Path work = Files.createDirectory(checkout.resolve(CanaiDirectory.NAME)
        .resolve(".ticket-work").resolve(pending.id().value()));
    final List<TicketGitRepoStorage> changes = new ArrayList<>();
    store.onDisplayChange(() -> changes.add(store.display()));
    store.refresh();

    assertThat(changes).hasSize(1);
    final TicketGitRepoStorage after = changes.getFirst();
    assertThat(after.displayRevision()).isNotEqualTo(before.displayRevision());
    assertThat(after.activeRevisions()).containsOnlyKeys(id)
        .containsEntry(id, after.displayRevision(id));
    assertThat(after.releases().active()).contains(external.metadata(id));
    assertThat(after.history().archiveMonths()).hasSize(1);
    assertThat(after.metadata(item.id()).status()).isEqualTo(TicketStatus.DONE);
    assertThat(after.cachedIds()).containsExactlyInAnyOrder(item.id(), id, pending.id());
    assertThatThrownBy(() -> after.metadata(pending.id())).isInstanceOf(TicketDataException.class);
    assertThat(before.releases().active()).isEmpty();
    assertThat(before.activeRevisions()).containsOnlyKeys(item.id());
    assertThat(before.tickets().find(item.id())).contains(item);

    Files.move(work, checkout.resolve("reviewed"));
    store.reconcileActive();
    assertThat(changes).hasSize(2);
    final TicketGitRepoStorage recovered = changes.getLast();
    assertThat(recovered.activeRevisions()).containsEntry(id, after.displayRevision(id))
        .containsEntry(pending.id(), recovered.displayRevision(pending.id()));
    assertThat(recovered.tickets().find(pending.id())).contains(pending);
    assertThatThrownBy(() -> after.metadata(pending.id())).isInstanceOf(TicketDataException.class);
  }
}
