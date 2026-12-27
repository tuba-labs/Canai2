package org.tubalabs.canai.board.knowledge.attachments;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.tubalabs.canai.board.knowledge.attachments.KnowledgeAttachments.reference;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.OptionalLong;
import java.util.UUID;
import java.util.stream.Stream;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.tubalabs.canai.board.knowledge.KnowledgeRequest.Kind;
import org.tubalabs.canai.board.ticket.attachments.TicketAttachmentUpload;
import org.tubalabs.canai.tools.BoardFileSize;
import org.tubalabs.canai.tools.CanaiDirectory;

class KnowledgeAttachmentsTest {
  private final UUID entry = UUID.randomUUID();
  private final TicketAttachmentUpload upload = new TicketAttachmentUpload("../file.txt",
      "text/plain", () -> new ByteArrayInputStream(new byte[] {1}));

  @Test
  void rejectsOversizedFilesAndDuplicateOrBrokenReferencesBeforeWriting(@TempDir Path board)
      throws IOException {
    final KnowledgeAttachments files = new KnowledgeAttachments(board);
    final TicketAttachmentUpload large = new TicketAttachmentUpload(upload.id(), upload.filename(),
        upload.mimeType(), upload.content(), OptionalLong.of(BoardFileSize.MAX_BYTES + 1));
    for (final List<TicketAttachmentUpload> invalid : List.of(List.of(large),
        List.of(upload, upload), List.<TicketAttachmentUpload>of())) {
      assertThatThrownBy(() -> files.save(Kind.PRODUCT, entry, reference(upload.id()), invalid,
          body -> body)).isInstanceOf(IllegalArgumentException.class);
    }
    assertThatThrownBy(() -> files.save(Kind.PRODUCT, entry, "${attachment:bad}", List.of(),
        body -> body)).isInstanceOf(IllegalArgumentException.class);
    assertThat(board).isEmptyDirectory();
  }

  @Test
  void rollsBackNewUploadsOnFailureWithoutTouchingEarlierFiles(@TempDir Path board)
      throws IOException {
    final KnowledgeAttachments files = new KnowledgeAttachments(board);
    final String original = files.save(Kind.LESSON, entry, reference(upload.id()), List.of(upload),
        body -> body);
    final String draft = original + reference(upload.id());
    final TicketAttachmentUpload broken = new TicketAttachmentUpload("file.txt", "text/plain",
        () -> {
          throw new IOException("Interrupted");
        });
    assertThatThrownBy(() -> files.save(Kind.LESSON, entry, draft + reference(broken.id()),
        List.of(upload, broken), body -> body)).isInstanceOf(IOException.class);
    assertThatThrownBy(() -> files.save(Kind.LESSON, entry, draft, List.of(upload),
        body -> {
          throw new IllegalStateException("Stale");
        }))
        .isInstanceOf(IllegalStateException.class);
    final KnowledgeAttachments reopened = new KnowledgeAttachments(board);
    final KnowledgeAttachmentDbo saved = reopened.list(Kind.LESSON, entry, original).getFirst();
    assertThat(saved.name()).isEqualTo("file.txt");
    assertThat(reopened.read(saved, 0, 100)).containsExactly(1);
    assertThat(reopened.list(Kind.PRODUCT, entry, original)).isEmpty();
    final Path dir = board.resolve(CanaiDirectory.NAME).resolve("knowledge/.attachments");
    try (final Stream<Path> paths = Files.list(dir)) {
      assertThat(paths.map(path -> path.getFileName().toString()).filter(s -> !s.startsWith(".")))
          .containsExactlyInAnyOrder(saved.id() + ".bin", saved.id() + ".json");
    }
  }
}
