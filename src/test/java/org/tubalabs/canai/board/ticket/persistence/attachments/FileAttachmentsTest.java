package org.tubalabs.canai.board.ticket.persistence.attachments;

import static java.nio.charset.StandardCharsets.UTF_8;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.SequenceInputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Collections;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.OptionalLong;
import java.util.Set;
import java.util.UUID;
import java.util.stream.IntStream;
import org.junit.jupiter.api.Test;
import org.tubalabs.canai.board.ticket.TicketDbo;
import org.tubalabs.canai.board.ticket.TicketId;
import org.tubalabs.canai.board.ticket.attachments.AttachmentNames;
import org.tubalabs.canai.board.ticket.attachments.TicketAttachmentDbo;
import org.tubalabs.canai.board.ticket.attachments.TicketAttachmentUpload;
import org.tubalabs.canai.board.ticket.boardstate.TicketStatus;
import org.tubalabs.canai.board.ticket.persistence.TicketRepositoryFixture;
import org.tubalabs.canai.board.ticket.persistence.TicketStorageException;
import org.tubalabs.canai.tools.BoardFileSize;
import org.tubalabs.canai.tools.PortableFilename;

class FileAttachmentsTest extends TicketRepositoryFixture {
  private static final byte[] BYTES = {0, 1, -1, 3};

  @Test
  void handlesPortableNamesAndReservesMetadataAndCaseInsensitiveSiblings() throws IOException {
    final TicketDbo ticket = create();
    final TicketId id = ticket.id();
    final TicketAttachmentDbo first = upload(id, "../../text.txt");
    final TicketAttachmentDbo second = upload(id, "C:\\incoming\\TEXT.txt");
    final TicketAttachmentDbo third = upload(id, "text.txt");
    assertThat(first.originalFilename()).isEqualTo("text.txt");
    assertThat(first.storedFilename()).isEqualTo("text.txt");
    assertThat(second.storedFilename()).isEqualTo("TEXT(2).txt");
    assertThat(third.storedFilename()).isEqualTo("text(3).txt");
    final TicketAttachmentDbo reserved = upload(id, "METADATA.YML");
    assertThat(reserved.storedFilename().toLowerCase(Locale.ROOT)).isEqualTo("metadata(2).yml");
    assertThat(upload(id, "/tmp/NUL.txt")).extracting(TicketAttachmentDbo::storedFilename)
        .isEqualTo("_NUL.txt");
    final String longName = "🙃".repeat(90) + ".txt";
    final String shortened = AttachmentNames.available(longName, Set.of());
    assertThat(shortened.getBytes(UTF_8)).hasSizeLessThanOrEqualTo(180);
    assertThat(shortened).endsWith(".txt");
    assertThat(AttachmentNames.available(longName, Set.of(shortened))).endsWith("(2).txt");
    for (final String name : new String[]{"", "...", "x. ", "a:b<>|*.txt", "c\u007fx", ".git",
        "COM¹.note", "COM1 .txt", "a~1.txt", "../../", "x\u2028y"}) {
      final String stored = AttachmentNames.available(AttachmentNames.original(name), Set.of());
      assertThat(PortableFilename.valid(stored)).as(name).isTrue();
    }
    final String ref = first.fileRef();
    store.tickets().saveTicket(ticket.toBuilder().status(TicketStatus.DONE).build());
    open();
    assertThat(store.attachments().find(id, first.id())).contains(first);
    assertThat(store.attachments().find(id, first.id()).orElseThrow().fileRef()).isEqualTo(ref);
    final ByteArrayOutputStream content = new ByteArrayOutputStream();
    store.attachments().copyContent(id, first.id(), content);
    assertThat(content.toByteArray()).isEqualTo(BYTES);
    final TicketAttachmentDbo replaced = store.attachments().replace(id, first.id(), "System",
        "result.bin", "application/octet-stream", new ByteArrayInputStream(new byte[]{4, 2}));
    assertThat(replaced.size()).isEqualTo(2);
    final Path directory = archived(id).resolve("attachments").resolve(first.id().toString());
    assertThat(Files.readAllBytes(directory.resolve("text.txt"))).isEqualTo(BYTES);
    assertThat(Files.readAllBytes(directory.resolve("result.bin"))).isEqualTo(new byte[]{4, 2});
    assertThat(store.attachments().find(id, first.id())).contains(replaced);
    store.attachments().delete(id, second.id());
    assertThat(store.attachments().list(id)).doesNotContain(second).contains(third, replaced);
  }

  @Test
  void oversizedFeedbackIsRejectedBeforeOpeningAndRollsBackTheComment() {
    final TicketId ticket = create().id();
    final TicketAttachmentUpload large = new TicketAttachmentUpload(UUID.randomUUID(), "big.bin",
        "application/octet-stream", () -> {
          throw new AssertionError("Do not open an oversized upload");
        }, OptionalLong.of(BoardFileSize.MAX_BYTES + 1));
    final TicketAttachmentUpload small = new TicketAttachmentUpload("small.txt", "text/plain",
        () -> new ByteArrayInputStream(BYTES));
    assertThatThrownBy(() -> store.comments().add(ticket, "User", "Review", Optional.empty(),
        List.of(small, large))).isInstanceOf(IllegalArgumentException.class)
        .hasMessageContaining("50 MiB");
    assertThat(store.comments().list(ticket)).isEmpty();
    assertThat(store.attachments().list(ticket)).isEmpty();
    assertThat(store.problems()).isEmpty();
  }

  @Test
  void anUploadWithNoDeclaredSizeCannotExceedTheBoardLimit() throws IOException {
    final TicketId ticket = create().id();
    final byte[] block = new byte[1024 * 1024];
    final List<ByteArrayInputStream> blocks = IntStream.range(0, 50)
        .mapToObj(index -> new ByteArrayInputStream(block)).toList();
    try (final InputStream content = new SequenceInputStream(
        new SequenceInputStream(Collections.enumeration(blocks)),
        new ByteArrayInputStream(new byte[]{1}))) {
      assertThatThrownBy(() -> store.attachments().add(ticket, "User", "big.bin",
          "application/octet-stream", content)).isInstanceOf(IllegalArgumentException.class)
          .hasMessageContaining("50 MiB");
    }
    assertThat(store.attachments().list(ticket)).isEmpty();
    assertThat(store.problems()).isEmpty();
  }

  @Test
  void aFailedUploadLeavesNoAttachmentOrStaleFilenameReservation() {
    final TicketDbo ticket = create();
    final InputStream broken = new InputStream() {
      @Override
      public int read() throws IOException {
        throw new IOException("Upload interrupted");
      }
    };
    assertThatThrownBy(
        () -> store.attachments().add(ticket.id(), "System", "ok.txt", "text/plain", broken))
        .isInstanceOf(TicketStorageException.class);
    assertThat(store.attachments().list(ticket.id())).isEmpty();
    assertThat(upload(ticket.id(), "ok.txt").storedFilename()).isEqualTo("ok.txt");
    assertThat(store.tickets().find(ticket.id())).contains(ticket);
    assertThat(store.problems()).isEmpty();
  }

  private TicketAttachmentDbo upload(TicketId id, String name) {
    return store.attachments().add(id, "Petter", name, "application/octet-stream",
        new ByteArrayInputStream(BYTES));
  }
}
