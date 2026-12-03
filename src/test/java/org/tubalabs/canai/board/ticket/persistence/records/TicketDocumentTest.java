package org.tubalabs.canai.board.ticket.persistence.records;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.FileTime;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.tubalabs.canai.board.ticket.TicketDbo;
import org.tubalabs.canai.board.ticket.comments.TicketCommentDbo;
import org.tubalabs.canai.board.ticket.persistence.TicketGitRepoStorage;
import org.tubalabs.canai.board.ticket.persistence.TicketRepositoryFixture;
import org.tubalabs.canai.board.ticket.persistence.files.TicketFiles;
import org.tubalabs.canai.board.ticket.persistence.files.TicketTransactions;
import org.tubalabs.canai.board.ticket.persistence.files.TicketWrite;
import org.tubalabs.canai.tools.IdGenerator;

class TicketDocumentTest extends TicketRepositoryFixture {
  @Test
  void theDeclaredMappingControlsCreationReadingEditingAndDeletion() throws IOException {
    final TicketDocuments documents = new TicketDocuments() {
      @Override
      public TicketDocument<TicketCommentDbo> ticketComments() {
        return new TicketDocument<>(TicketCommentDbo.class, "discussion", "comment.yml",
            Map.of("content", "message.md"));
      }
    };
    store = new TicketGitRepoStorage(checkout, new IdGenerator(), CLOCK, () -> DEFAULTS, documents);
    final TicketDbo ticket = create();
    final TicketCommentDbo comment = store.comments().add(ticket.id(), "Sam", "One\r\nTwo");
    final Path dir = active(ticket.id()).resolve("discussion").resolve(comment.id().toString());
    assertThat(dir.resolve("comment.yml")).isRegularFile();
    assertThat(Files.readString(dir.resolve("message.md"))).isEqualTo(comment.content());
    store = new TicketGitRepoStorage(checkout, new IdGenerator(), CLOCK, () -> DEFAULTS, documents);
    assertThat(store.comments().find(ticket.id(), comment.id())).contains(comment);
    store.comments().edit(ticket.id(), comment.id(), "Updated");
    assertThat(Files.readString(dir.resolve("message.md"))).isEqualTo("Updated");
    store.comments().delete(ticket.id(), comment.id());
    assertThat(dir).doesNotExist();
  }

  @Test
  void optionalTextCanAppearAndDisappearInANestedJournaledWrite() throws IOException {
    final TicketDbo ticket = create();
    final TicketDocument<Note> document = new TicketDocument<>(Note.class, "notes", "metadata.yml",
        Map.of("text", "note.md", "translation", "translation.md"), Set.of("translation"));
    final TicketFiles files = new TicketFiles(checkout);
    final TicketTransactions transactions = new TicketTransactions(files);
    final Path ticketDir = active(ticket.id());
    final UUID id = UUID.randomUUID();
    final Path dir = ticketDir.resolve(document.folder()).resolve(id.toString());
    final Note original = new Note("original", Optional.empty());
    final Note translated = new Note("original", Optional.of("oversatt\r\n"));
    try (final TicketWrite write = transactions.begin(ticket.id(), ticketDir)) {
      document.stage(write.child(document.folder(), id), original, Optional.empty());
      write.update();
    }
    assertThat(dir.resolve("metadata.yml")).isRegularFile();
    final FileTime modified = Files.getLastModifiedTime(dir.resolve("note.md"));
    try (final TicketWrite write = transactions.begin(ticket.id(), ticketDir)) {
      document.stage(write.child(document.folder(), id), translated, Optional.of(original));
      write.update();
    }
    assertThat(document.read(files, dir)).isEqualTo(translated);
    try (final TicketWrite write = transactions.begin(ticket.id(), ticketDir)) {
      document.stage(write.child(document.folder(), id), original, Optional.of(translated));
      write.update();
    }
    assertThat(dir.resolve("translation.md")).doesNotExist();
    assertThat(document.read(files, dir)).isEqualTo(original);
    assertThat(Files.getLastModifiedTime(dir.resolve("note.md"))).isEqualTo(modified);
  }

  @Test
  void rejectsPathsAndCaseInsensitiveFilenameCollisionsAtDeclaration() {
    assertThatThrownBy(() -> new TicketDocument<>(Note.class, "../notes"))
        .isInstanceOf(IllegalArgumentException.class);
    assertThatThrownBy(() -> new TicketDocument<>(Note.class, "notes", "metadata.yml",
        Map.of("text", "../outside.md"))).isInstanceOf(IllegalArgumentException.class);
    assertThatThrownBy(() -> new TicketDocument<>(Note.class, "notes", "metadata.yml",
        Map.of("text", "METADATA.YML"))).isInstanceOf(IllegalArgumentException.class);
  }

  private record Note(String text, Optional<String> translation) {
  }
}
