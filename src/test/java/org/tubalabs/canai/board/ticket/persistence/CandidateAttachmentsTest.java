package org.tubalabs.canai.board.ticket.persistence;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mockStatic;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Optional;
import java.util.Random;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.mockito.MockedStatic;
import org.tubalabs.canai.board.ticket.ReleaseCandidate;
import org.tubalabs.canai.board.ticket.TicketDbo;
import org.tubalabs.canai.board.ticket.TicketDraft;
import org.tubalabs.canai.board.ticket.TicketId;
import org.tubalabs.canai.board.ticket.attachments.TicketAttachmentDbo;
import org.tubalabs.canai.board.ticket.boardstate.TicketStatus;
import org.tubalabs.canai.board.ticket.persistence.files.TicketYaml;
import org.tubalabs.canai.board.ticket.persistence.records.ChildRecords;
import org.tubalabs.canai.board.ticket.persistence.records.TicketDocuments;
import org.tubalabs.canai.board.ticket.release.CandidateEventDbo.Kind;
import org.tubalabs.canai.board.ticket.work.ReleaseMemberDbo;
import org.tubalabs.canai.board.ticket.work.TicketMergeDbo;
import org.tubalabs.canai.integration.git.MergeRefs;
import org.tubalabs.canai.tools.CanaiDirectory;

class CandidateAttachmentsTest extends TicketRepositoryFixture {
  private static final String COMMIT = "a".repeat(40);
  private TicketId source;
  private TicketDbo draft;

  @BeforeEach
  void prepareRelease() {
    final TicketDbo member = store.tickets().saveTicket(create().toBuilder()
        .status(TicketStatus.TEST).build());
    source = member.id();
    final MergeRefs refs = new MergeRefs("feature", COMMIT, "test", COMMIT, Optional.empty());
    store.merges().create(source, () -> new TicketMergeDbo(source,
        TicketMergeDbo.testedKey(source, member.responseVersion()), COMMIT, Optional.of(refs),
        Optional.of(COMMIT)));
    final ReleaseCandidate release = new ReleaseCandidate(COMMIT, "test", "main", "v1");
    draft = store.tickets().createTicket(TicketDraft.release(release, store.tickets().newDraftId(),
        CLOCK.instant(), ENGINE, ENGINE));
  }

  // Run with -DargLine=-Xmx32m to keep the 40 MiB payload larger than the test JVM's heap.
  @Test
  void streamsLargeAttachmentIntoCandidate() throws IOException {
    final Path fixture = checkout.resolve("fixture.bin");
    final byte[] block = new byte[64 * 1024];
    final Random random = new Random(42);
    try (final OutputStream output = Files.newOutputStream(fixture)) {
      for (int index = 0; index < 640; index++) {
        random.nextBytes(block);
        output.write(block);
      }
      output.write(42);
    }
    final TicketAttachmentDbo original;
    try (final InputStream input = Files.newInputStream(fixture)) {
      original = store.attachments().add(source, "Tester", "large.bin", "application/octet-stream",
          input);
    }
    start();
    open();
    final TicketAttachmentDbo copy = store.attachments().list(draft.id()).getFirst();
    assertThat(copy.id()).isNotEqualTo(original.id());
    assertThat(copy.ticketId()).isEqualTo(draft.id());
    assertThat(copy.originalFilename()).isEqualTo(source + "-large.bin");
    assertThat(copy.mimeType()).isEqualTo(original.mimeType());
    assertThat(copy.size()).isEqualTo(Files.size(fixture));
    assertThat(Files.mismatch(fixture, payload(copy))).isEqualTo(-1);
    assertThat(Files.mismatch(fixture, payload(original))).isEqualTo(-1);
  }

  @ParameterizedTest
  @ValueSource(booleans = {true, false})
  void discardsTheWholeSnapshotOnTransferErrorOrShortRead(boolean interrupted) throws IOException {
    final byte[] bytes = {1, 2, 3};
    for (int index = 0; index < 2; index++) {
      store.attachments().add(source, "Tester", "data.bin", "application/octet-stream",
          new ByteArrayInputStream(bytes));
    }
    final List<TicketAttachmentDbo> originals = store.attachments().list(source);
    final AtomicInteger transfers = new AtomicInteger();
    try (final MockedStatic<Files> ignored = mockStatic(Files.class, call -> {
      if (call.getMethod().getName().equals("copy") && call.getArgument(0) instanceof InputStream in
          && call.getArgument(1) instanceof Path path && transfers.incrementAndGet() == 2) {
        Files.write(path, in.readNBytes(1));
        if (interrupted) {
          throw new IOException("Transfer interrupted");
        }
        return 1L;
      }
      return call.callRealMethod();
    })) {
      assertThatThrownBy(this::start).isInstanceOf(TicketStorageException.class)
          .hasRootCauseMessage(interrupted ? "Transfer interrupted"
              : "Attachment size changed during capture.");
    }
    assertThat(store.tickets().find(draft.id())).contains(draft);
    assertThat(store.releases().active()).isEmpty();
    assertThat(store.releases().historicalMembers(draft.id())).isEmpty();
    assertThat(store.attachments().list(draft.id())).isEmpty();
    assertThat(active(draft.id()).resolve("attachments")).doesNotExist();
    assertThat(active(draft.id()).resolve("candidateTickets")).doesNotExist();
    assertThat(store.attachments().list(source)).isEqualTo(originals);
    for (final TicketAttachmentDbo original : originals) {
      assertThat(Files.readAllBytes(payload(original))).isEqualTo(bytes);
    }
    start();
    assertThat(store.attachments().list(draft.id())).extracting(TicketAttachmentDbo::storedFilename)
        .containsExactlyInAnyOrder(source + "-data.bin", source + "-data(2).bin");
  }

  @Test
  void refusesToSkipAnUnreadableAttachment() throws IOException {
    final TicketAttachmentDbo original = store.attachments().add(source, "Tester", "broken.txt",
        "text/plain", new ByteArrayInputStream(new byte[]{1, 2, 3}));
    Files.write(payload(original), new byte[]{1});
    assertThatThrownBy(this::start).isInstanceOf(TicketDataException.class)
        .hasRootCauseMessage("Attachment size differs from its metadata.");
    assertThat(store.tickets().find(draft.id())).contains(draft);
    assertThat(store.releases().active()).isEmpty();
  }

  @Test
  void legacyRecoveryCapturesOnceAndKeepsThePriorApproval() throws IOException {
    final TicketAttachmentDbo original = store.attachments().add(source, "Tester", "old.txt",
        "text/plain", new ByteArrayInputStream(new byte[]{1, 2, 3}));
    final TicketId id = draft.id();
    store.tickets().saveTicket(draft.toBuilder().status(TicketStatus.RUNNING)
        .ticketSubState(Optional.of(TicketStatus.RUNNING.substate().RELEASING)).build());
    new ChildRecords<>(store.merges().board(), new TicketDocuments().releaseMembers())
        .create(id, () -> new ReleaseMemberDbo(id, ReleaseMemberDbo.key(id, source), source, 1,
            COMMIT));
    Files.write(checkout.resolve(CanaiDirectory.NAME).resolve("active-release.yml"),
        TicketYaml.bytes(new ActiveReleaseDbo(id, 1)));
    open();
    store.candidateTests().resumeLegacy(id);
    store.candidateTests().resumeLegacy(id);
    assertThat(store.candidateTests().view(id).events()).singleElement()
        .satisfies(event -> assertThat(event.kind()).isEqualTo(Kind.APPROVE));
    assertThat(store.attachments().list(id)).singleElement().satisfies(copy -> {
      assertThat(copy.originalFilename()).isEqualTo(source + "-old.txt");
      assertThat(Files.mismatch(payload(original), payload(copy))).isEqualTo(-1);
    });
  }

  private Path payload(TicketAttachmentDbo file) {
    return active(file.ticketId()).resolve("attachments").resolve(file.id().toString())
        .resolve(file.storedFilename());
  }

  private void start() {
    final MergeRefs refs = new MergeRefs("test", COMMIT, "canai-rc/" + draft.id(), COMMIT,
        Optional.of("v1"));
    store.releases().start(draft.id(), draft.version(), refs, COMMIT::equals);
  }
}
