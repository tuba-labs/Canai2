package org.tubalabs.canai.board.ticket.persistence;

import static java.util.concurrent.TimeUnit.SECONDS;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.PipedInputStream;
import java.io.PipedOutputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.Test;
import org.tubalabs.canai.board.ticket.ReleaseCandidate;
import org.tubalabs.canai.board.ticket.TicketDbo;
import org.tubalabs.canai.board.ticket.TicketDraft;
import org.tubalabs.canai.board.ticket.TicketId;
import org.tubalabs.canai.board.ticket.TicketOptimisticLockingException;
import org.tubalabs.canai.board.ticket.attachments.TicketAttachmentDbo;
import org.tubalabs.canai.board.ticket.boardstate.TicketStatus;
import org.tubalabs.canai.board.ticket.persistence.files.TicketYaml;
import org.tubalabs.canai.board.ticket.work.TicketLeaseDbo;
import org.tubalabs.canai.integration.git.MergeRefs;
import org.tubalabs.canai.tools.CanaiDirectory;

class TicketConcurrencyTest extends TicketRepositoryFixture {
  @Test
  void concurrentCreatorsCannotPublishTheSameCandidateTwice() throws Exception {
    final AtomicInteger attempts = new AtomicInteger();
    final CountDownLatch bothGenerating = new CountDownLatch(2);
    final TicketId shared = new TicketId("CA-261128-ABC234");
    final TicketId extra = new TicketId("CA-261128-DEF567");
    store = new TicketGitRepoStorage(checkout, instant -> {
      if (attempts.incrementAndGet() <= 2) {
        bothGenerating.countDown();
        await(bothGenerating);
        return shared;
      }
      return extra;
    }, CLOCK, () -> DEFAULTS);
    try (final ExecutorService workers = Executors.newVirtualThreadPerTaskExecutor()) {
      final Future<TicketDbo> one = workers.submit(this::create);
      final Future<TicketDbo> two = workers.submit(this::create);
      assertThat(List.of(one.get(10, SECONDS).id(), two.get(10, SECONDS).id()))
          .containsExactlyInAnyOrder(shared, extra);
    }
    assertThat(store.tickets().listActive()).hasSize(2);
    assertThat(attempts).hasValue(3);
  }

  @Test
  void concurrentCoreEditsCanOnlyStartOneTestingCycle() throws Exception {
    final TicketDbo initial = create();
    final TicketDbo candidate = initial.toBuilder().status(TicketStatus.TEST).build();
    final CountDownLatch start = new CountDownLatch(2);
    final Callable<Boolean> save = () -> {
      start.countDown();
      await(start);
      try {
        store.tickets().saveTicket(candidate);
        return true;
      } catch (final TicketOptimisticLockingException e) {
        return false;
      }
    };
    try (final ExecutorService workers = Executors.newVirtualThreadPerTaskExecutor()) {
      final Future<Boolean> one = workers.submit(save);
      final Future<Boolean> two = workers.submit(save);
      assertThat(List.of(one.get(10, SECONDS), two.get(10, SECONDS)))
          .containsExactlyInAnyOrder(true, false);
    }
    final TicketDbo saved = store.tickets().find(initial.id()).orElseThrow();
    assertThat(saved.version()).isEqualTo(2);
    assertThat(saved.responseVersion()).isOne();
  }

  @Test
  void archiveWaitsForTheUploadWhileAnotherTicketCanStillBeEdited() throws Exception {
    final TicketDbo ticket = create();
    final TicketDbo other = create();
    final CountDownLatch uploading = new CountDownLatch(1);
    final CountDownLatch moving = new CountDownLatch(1);
    try (final ExecutorService workers = Executors.newVirtualThreadPerTaskExecutor();
         final PipedInputStream pipe = new PipedInputStream();
         final PipedOutputStream sender = new PipedOutputStream(pipe)) {
      final InputStream input = new java.io.FilterInputStream(pipe) {
        @Override
        public int read(byte[] buffer, int offset, int length) throws IOException {
          uploading.countDown();
          return super.read(buffer, offset, length);
        }
      };
      final Future<TicketAttachmentDbo> upload = workers.submit(() ->
          store.attachments().add(ticket.id(), "System", "file", "text/plain", input));
      await(uploading);
      final Future<TicketDbo> archive = workers.submit(() -> {
        moving.countDown();
        return store.tickets().saveTicket(ticket.toBuilder().status(TicketStatus.DONE).build());
      });
      await(moving);
      assertThat(workers.submit(() -> store.comments().add(other.id(), "Petter", "Independent"))
          .get(10, SECONDS).content()).isEqualTo("Independent");
      assertThat(archive.isDone()).isFalse();
      sender.write(new byte[]{1, 2});
      sender.close();
      final TicketAttachmentDbo saved = upload.get(10, SECONDS);
      assertThat(archive.get(10, SECONDS).version()).isEqualTo(ticket.version() + 1);
      final ByteArrayOutputStream bytes = new ByteArrayOutputStream();
      store.attachments().copyContent(ticket.id(), saved.id(), bytes);
      assertThat(bytes.toByteArray()).containsExactly(1, 2);
    }
  }

  @Test
  void aScannedWorkerCannotClaimATicketDuringDeletion() throws Exception {
    final TicketDbo ticket = create();
    final CountDownLatch checkingBranches = new CountDownLatch(1);
    final CountDownLatch publishDeletion = new CountDownLatch(1);
    final CountDownLatch claiming = new CountDownLatch(1);
    try (final ExecutorService workers = Executors.newVirtualThreadPerTaskExecutor()) {
      final Future<?> deleting = workers.submit(() -> store.deletion().delete(ticket.id(),
          ticket.version(), saved -> {
            checkingBranches.countDown();
            await(publishDeletion);
          }));
      final Future<Optional<TicketLeaseDbo>> claim;
      try {
        await(checkingBranches);
        claim = workers.submit(() -> {
          claiming.countDown();
          return store.releases().claim(ticket.metadata(), UUID.randomUUID(), Instant.EPOCH);
        });
        await(claiming);
        assertThat(claim.isDone()).isFalse();
      } finally {
        publishDeletion.countDown();
      }
      deleting.get(10, SECONDS);
      assertThat(claim.get(10, SECONDS)).isEmpty();
    }
    assertThat(store.categories().listForTickets(List.of(ticket.id()))).isEmpty();
    assertThat(store.problems()).isEmpty();
  }

  @Test
  void aReleaseDraftCannotBeDeletedOnceItsStartHasTheReleaseLock() throws Exception {
    final String commit = "a".repeat(40);
    final ReleaseCandidate release = new ReleaseCandidate(commit, "test", "deploy", "rc");
    final TicketId id = store.tickets().newDraftId();
    final TicketDbo draft = store.tickets().createTicket(
        TicketDraft.release(release, id, CLOCK.instant(), ENGINE, ENGINE));
    final CountDownLatch attempting = new CountDownLatch(1);
    try (final ExecutorService workers = Executors.newVirtualThreadPerTaskExecutor()) {
      final Future<?> deletion;
      synchronized (store.releases()) {
        deletion = workers.submit(() -> {
          attempting.countDown();
          store.deletion().delete(id, draft.version(), ignored -> {
            throw new AssertionError("The release has already started.");
          });
        });
        await(attempting);
        store.releases().start(id, draft.version(),
            new MergeRefs("test", commit, "deploy", commit, Optional.of("rc")), ignored -> true);
      }
      assertThatThrownBy(() -> deletion.get(10, SECONDS))
          .hasCauseInstanceOf(TicketOptimisticLockingException.class);
    }
    assertThat(store.releases().active()).contains(store.metadata(id));
    assertThat(store.metadata(id).status()).isEqualTo(TicketStatus.RUNNING);
  }

  @Test
  void deletingADraftClearsThePointerLeftByAnInterruptedReleaseStart() throws IOException {
    final ReleaseCandidate release = new ReleaseCandidate("a".repeat(40), "test", "deploy", "rc");
    final TicketId id = store.tickets().newDraftId();
    final TicketDbo draft = store.tickets().createTicket(
        TicketDraft.release(release, id, CLOCK.instant(), ENGINE, ENGINE));
    final Path pointer = checkout.resolve(CanaiDirectory.NAME).resolve("active-release.yml");
    Files.write(pointer, TicketYaml.bytes(new ActiveReleaseDbo(id, 0)));

    store.deletion().delete(id, draft.version(), ignored -> {});

    assertThat(pointer).doesNotExist();
    assertThat(store.releases().active()).isEmpty();
  }

  private static void await(CountDownLatch latch) {
    try {
      assertThat(latch.await(10, SECONDS)).isTrue();
    } catch (final InterruptedException e) {
      Thread.currentThread().interrupt();
      throw new AssertionError(e);
    }
  }
}
