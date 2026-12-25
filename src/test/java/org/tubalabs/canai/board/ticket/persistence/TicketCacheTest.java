package org.tubalabs.canai.board.ticket.persistence;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;
import static org.tubalabs.canai.board.ticket.persistence.files.EventFixture.at;

import com.fasterxml.jackson.databind.node.ObjectNode;
import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Clock;
import java.time.YearMonth;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.Test;
import org.tubalabs.canai.board.ticket.TicketDbo;
import org.tubalabs.canai.board.ticket.TicketDraft;
import org.tubalabs.canai.board.ticket.TicketId;
import org.tubalabs.canai.board.ticket.TicketOptimisticLockingException;
import org.tubalabs.canai.board.ticket.TicketPriority;
import org.tubalabs.canai.board.ticket.attachments.TicketAttachmentUpload;
import org.tubalabs.canai.board.ticket.boardstate.TicketStatus;
import org.tubalabs.canai.board.ticket.evidence.TicketFilter;
import org.tubalabs.canai.board.ticket.evidence.TicketSearch;
import org.tubalabs.canai.board.ticket.evidence.TicketSummary;
import org.tubalabs.canai.board.ticket.persistence.files.TicketYaml;
import org.tubalabs.canai.board.ticket.prompts.TicketPromptRequestDbo;
import org.tubalabs.canai.integration.ai.prompts.PromptType;
import org.tubalabs.canai.tools.IdGenerator;

class TicketCacheTest extends TicketRepositoryFixture {
  @Test
  void pinsPublishedGenerationsWithoutReadingFilesOrBinaryPayloads() throws IOException {
    final TicketDbo ticket = create();
    final TicketId id = ticket.id();
    final TicketGitRepoStorage before = store.display();
    store.comments().add(id, "staff", "First");
    store.attachments().add(id, "staff", "request.txt", "application/octet-stream",
        new ByteArrayInputStream(new byte[] {(byte) 0xff, 0}));
    final TicketGitRepoStorage after = store.display();
    assertThat(before.comments().list(id)).isEmpty();
    assertThat(after.comments().list(id)).hasSize(1);
    assertThat(after.attachments().list(id)).singleElement().satisfies(file ->
        assertThat(file.size()).isEqualTo(2));
    assertThatThrownBy(() -> before.tickets().saveTicket(ticket))
        .isInstanceOf(UnsupportedOperationException.class);
    Files.move(active(id), checkout.resolve("removed"));
    assertThat(store.display().tickets().find(id)).contains(ticket);
    assertThat(store.display().comments().list(id)).isEqualTo(after.comments().list(id));
    store.reconcileActive();
    assertThat(store.display().tickets().find(id)).isEmpty();
    assertThat(after.tickets().find(id)).contains(ticket);
    Files.move(checkout.resolve("removed"), active(id));
    store.reconcileActive();
    assertThat(store.display().tickets().find(id)).contains(ticket);
    store.deletion().delete(id, ticket.version(), ignored -> {});
    assertThat(store.display().tickets().find(id)).isEmpty();
  }

  @Test
  void protectsArchiveIdsAndDoesNotReportMissingDuringInitialization() throws IOException {
    final TicketDbo done = store.tickets().saveTicket(create().toBuilder()
        .status(TicketStatus.DONE).build());
    final TicketDbo active = create();
    open();
    final TicketGitRepoStorage first = store.display();
    assertThat(first.tickets().listActive()).containsExactly(active.metadata());
    assertThat(first.historyLoaded()).isFalse();
    assertThat(first.cachedIds()).containsExactly(active.id());
    assertThatThrownBy(() -> first.history().allIds()).isInstanceOf(TicketStorageException.class);
    assertThatThrownBy(() -> first.tickets().find(done.id()))
        .isInstanceOf(TicketStorageException.class);
    final TicketDbo other = store.tickets().createTicket(new TicketDraft("Collision", "",
        TicketPriority.LOW, false, ENGINE, ENGINE, "", Optional.of(done.id())));
    assertThat(other.id()).isNotEqualTo(done.id());
    assertThat(store.tickets().find(done.id())).contains(done);
    store.reconcileArchive();
    final TicketGitRepoStorage full = store.display();
    assertThat(full.history().listArchived(YearMonth.of(2026, 11))).containsExactly(done.metadata());
    final TicketDbo reopened = store.tickets().saveTicket(done.toBuilder()
        .status(TicketStatus.TODO).build());
    assertThat(store.display().history().archiveMonths()).isEmpty();
    assertThat(store.display().tickets().listActive()).contains(reopened.metadata());
    assertThat(full.tickets().find(done.id())).contains(done);
  }

  @Test
  void suspendedArchiveInitializationAllowsActiveEditsAndFurtherArchives() throws Exception {
    final TicketDbo first = store.tickets().saveTicket(create().toBuilder()
        .status(TicketStatus.DONE).build());
    final TicketDbo active = create();
    final ObjectNode legacy = TicketYaml.fields(first.metadata());
    legacy.remove("suggestedDesignEngine");
    at(archived(first.id()).resolve("ticket.yml")).write( TicketYaml.bytes(legacy));
    final CountDownLatch entered = new CountDownLatch(1);
    final CountDownLatch release = new CountDownLatch(1);
    final Clock clock = mock(Clock.class);
    when(clock.getZone()).thenReturn(CLOCK.getZone());
    when(clock.instant()).thenReturn(CLOCK.instant());
    store = new TicketGitRepoStorage(checkout, new IdGenerator(), clock, () -> {
      entered.countDown();
      await(release);
      return DEFAULTS;
    });
    try (final ExecutorService pool = Executors.newVirtualThreadPerTaskExecutor()) {
      final Future<?> archive = pool.submit(store::reconcileArchive);
      try {
        assertThat(entered.await(2, TimeUnit.SECONDS)).isTrue();
        assertThat(store.display().tickets().listActive()).containsExactly(active.metadata());
        assertThat(store.historyLoaded()).isFalse();
        when(clock.instant()).thenReturn(CLOCK.instant().plusSeconds(30));
        assertThat(store.displayStale()).isTrue();
        store.comments().add(active.id(), "staff", "While loading");
        store.tickets().saveTicket(active.toBuilder().status(TicketStatus.DONE).build());
        store.reconcileActive();
        assertThat(store.display().tickets().listActive()).isEmpty();
        assertThat(store.display().historyLoading(first.id())).isTrue();
        assertThat(store.display().historyLoading(active.id())).isFalse();
        assertThat(store.display().cachedIds()).containsExactly(active.id());
        assertThat(store.display().comments().list(active.id())).hasSize(1);
        final TicketSearch.Page page = new TicketSearch(store).search(
            new TicketFilter(Optional.empty(), Optional.empty(), Optional.of(TicketStatus.DONE)),
            Optional.empty(), 10);
        assertThat(page.partial()).isTrue();
        assertThat(page.tickets()).extracting(TicketSummary::id).containsExactly(active.id());
        assertThat(archive.isDone()).isFalse();
      } finally {
        release.countDown();
      }
      archive.get();
      assertThat(store.displayStale()).isFalse();
      assertThat(store.display().history().allIds()).containsExactlyInAnyOrder(
          first.id(), active.id());
      assertThat(store.display().comments().list(active.id())).hasSize(1);
    }
  }

  @Test
  void rejectsAnExternalVersionAndRefreshesChildTextAndMoves() throws IOException {
    final TicketDbo ticket = create();
    final TicketId id = ticket.id();
    store.comments().add(id, "staff", "Before");
    final TicketGitRepoStorage external = new TicketGitRepoStorage(checkout,
        new IdGenerator(), CLOCK, () -> DEFAULTS);
    final UUID comment = external.comments().list(id).getFirst().id();
    external.comments().edit(id, comment, "After edit");
    final TicketDbo edited = external.tickets().saveTicket(ticket.toBuilder().title("New").build());
    assertThatThrownBy(() -> store.tickets().saveTicket(ticket))
        .isInstanceOf(TicketOptimisticLockingException.class);
    store.reconcileActive();
    assertThat(store.display().tickets().find(id)).contains(edited);
    assertThat(store.display().comments().list(id)).isEqualTo(external.comments().list(id));
    final TicketDbo done = external.tickets().saveTicket(edited.toBuilder()
        .status(TicketStatus.DONE).build());
    store.reconcileActive();
    assertThat(store.display().tickets().listActive()).isEmpty();
    assertThat(store.display().tickets().find(id)).contains(done);
    at(archived(id).resolve("description.md")).write( "Externally edited");
    store.reconcileArchive();
    assertThat(store.display().description(id)).isEqualTo("Externally edited");
    Files.move(archived(id), checkout.resolve("deleted"));
    store.reconcileArchive();
    assertThat(store.display().history().allIds()).isEmpty();
  }

  @Test
  void suspendedWriteAndRollbackLeaveOldChildGenerationVisible() throws Exception {
    final TicketDbo ticket = create();
    final TicketId id = ticket.id();
    final UUID revision = store.display().activeRevisions().get(id);
    final CountDownLatch entered = new CountDownLatch(1);
    final CountDownLatch release = new CountDownLatch(1);
    final TicketAttachmentUpload upload = new TicketAttachmentUpload("file.txt", "text/plain",
        () -> {
          entered.countDown();
          await(release);
          throw new IOException("Simulated failed upload");
        });
    try (final ExecutorService pool = Executors.newVirtualThreadPerTaskExecutor()) {
      final Future<?> write = pool.submit(() -> store.addHumanComment(id, ticket.version(),
          "staff", "Not published", List.of(upload)));
      try {
        assertThat(entered.await(2, TimeUnit.SECONDS)).isTrue();
        assertThat(pool.submit(() -> store.display().comments().list(id))
            .get(1, TimeUnit.SECONDS)).isEmpty();
      } finally {
        release.countDown();
      }
      assertThatThrownBy(write::get).hasCauseInstanceOf(TicketStorageException.class);
      assertThat(store.display().comments().list(id)).isEmpty();
      assertThat(store.display().activeRevisions().get(id)).isEqualTo(revision);
    }
  }

  @Test
  void aBlockedCheckpointDoesNotDelayHistoryOrCardReads() throws Exception {
    final TicketDbo ticket = create();
    final CountDownLatch entered = new CountDownLatch(1);
    final CountDownLatch release = new CountDownLatch(1);
    try (final ExecutorService pool = Executors.newVirtualThreadPerTaskExecutor()) {
      final Future<Boolean> busy = pool.submit(() -> store.checkpoint(() -> {
        entered.countDown();
        await(release);
        return true;
      }));
      try {
        assertThat(entered.await(2, TimeUnit.SECONDS)).isTrue();
        assertThat(pool.submit(() -> store.display().tickets().find(ticket.id()))
            .get(1, TimeUnit.SECONDS)).contains(ticket);
        assertThat(pool.submit(() -> store.display().activeRevisions())
            .get(1, TimeUnit.SECONDS)).containsKey(ticket.id());
      } finally {
        release.countDown();
      }
      assertThat(busy.get()).isTrue();
    }
  }

  @Test
  void warningUsesReconciliationTimeEvenWithSuccessfulReads() throws IOException {
    final Clock clock = mock(Clock.class);
    when(clock.getZone()).thenReturn(CLOCK.getZone());
    when(clock.instant()).thenReturn(CLOCK.instant());
    store = new TicketGitRepoStorage(checkout, new IdGenerator(), clock, () -> DEFAULTS);
    final TicketDbo ticket = create();
    final Path file = active(ticket.id()).resolve("ticket.yml");
    at(file).write( "broken");
    store.reconcileActive();
    when(clock.instant()).thenReturn(CLOCK.instant().plusSeconds(29));
    assertThat(store.displayStale()).isFalse();
    assertThat(store.display().tickets().find(ticket.id())).contains(ticket);
    when(clock.instant()).thenReturn(CLOCK.instant().plusSeconds(30));
    assertThat(store.displayStale()).isTrue();
    at(file).write( TicketYaml.bytes(ticket.metadata()));
    store.reconcileActive();
    assertThat(store.displayStale()).isFalse();
    for (int i = 1; i <= 12; i++) {
      when(clock.instant()).thenReturn(CLOCK.instant().plusSeconds(30 + i * 5L));
      store.reconcileActive();
      assertThat(store.displayStale()).isFalse();
    }
  }

  @Test
  void readsOversizedArchivedMessagesLosslesslyWithTheBackingFilesOffline() throws IOException {
    final TicketDbo item = create();
    final String body = "A long prompt with Unicode \u2603\r\n".repeat(3500);
    final TicketPromptRequestDbo request = store.prompts().create(item.id(),
        PromptType.IMPLEMENTATION, ENGINE, body, Optional.empty());
    store.tickets().saveTicket(item.toBuilder().status(TicketStatus.DONE).build());
    Files.move(archived(item.id()), checkout.resolve("offline"));
    assertThat(store.display().prompts().history(item.id())).hasSize(1);
    assertThat(store.display().prompts().find(item.id(), request.id())).contains(request);
  }

  @Test
  void publishesPromotionReceiptsIndependently() {
    final UUID batch = UUID.randomUUID();
    final TicketGitRepoStorage prior = store.display();
    store.batches().publish(batch);
    assertThat(prior.batches().complete(batch)).isFalse();
    assertThat(store.display().batches().complete(batch)).isTrue();
  }

  private static void await(CountDownLatch release) {
    try {
      assertThat(release.await(10, TimeUnit.SECONDS)).isTrue();
    } catch (final InterruptedException e) {
      throw new AssertionError(e);
    }
  }
}
