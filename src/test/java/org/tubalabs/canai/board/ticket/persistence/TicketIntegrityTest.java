package org.tubalabs.canai.board.ticket.persistence;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.file.FileSystemException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.FileTime;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.Test;
import org.tubalabs.canai.board.ticket.TicketDbo;
import org.tubalabs.canai.board.ticket.TicketId;
import org.tubalabs.canai.board.ticket.attachments.TicketAttachmentDbo;
import org.tubalabs.canai.board.ticket.comments.TicketCommentDbo;
import org.tubalabs.canai.board.ticket.persistence.files.TicketFiles;
import org.tubalabs.canai.board.ticket.persistence.files.TicketTransactions;

class TicketIntegrityTest extends TicketRepositoryFixture {
  @Test
  void isolatesCorruptTicketsAndNeverChoosesBetweenDuplicateIds() throws IOException {
    final TicketDbo good = create();
    final TicketDbo bad = create();
    final Path yaml = active(bad.id()).resolve("ticket.yml");
    final String original = Files.readString(yaml);
    for (final String invalid : List.of("[broken", original.replace("TODO", "INVALID"),
        original + "substate: DESIGNING\n", original + "substate: UNKNOWN\n",
        original.replace("version: 1", "version: -1"), original + "title: Duplicate key\n",
        original.replace("branchName: \"\"", "branchName: canai/" + good.id() + "_foreign"),
        original.replace("ready: false", ""),
        original.replace("title: \"Ticket title\"", "title: 42"),
        original.replace(bad.id().value(), "../escape"))) {
      Files.writeString(yaml, invalid);
      assertThat(store.tickets().listActive()).containsExactly(good.metadata());
      assertThatThrownBy(() -> store.tickets().find(bad.id())).isInstanceOf(
          TicketDataException.class);
      assertThat(store.problems()).anyMatch(
          problem -> problem.problemId().contains(bad.id().value()));
    }
    Files.writeString(yaml, original);
    final Path duplicate = Files.createDirectories(archived(bad.id()));
    final Path invalidId = Files.createDirectory(active(good.id()).resolveSibling("bad-id"));
    open();
    assertThat(store.tickets().listActive()).containsExactly(good.metadata());
    assertThatThrownBy(() -> store.tickets().find(bad.id())).hasMessageContaining(
        "Duplicate ticket ID");
    assertThat(store.problems()).anyMatch(problem -> problem.problemId().contains("bad-id"));
    assertThat(invalidId).isDirectory();
    assertThat(duplicate).isDirectory();
    Files.delete(duplicate);
    store.refresh();
    Files.delete(active(bad.id()).resolve("description.md"));
    assertThat(store.tickets().listActive()).containsExactly(good.metadata());
    assertThat(Files.readString(yaml)).isEqualTo(original);
  }

  @Test
  void validatesChildIdentityAndPathsBeforeReadingOrDeletingContent() throws IOException {
    final TicketDbo ticket = create();
    final TicketId id = ticket.id();
    final TicketAttachmentDbo attached = store.attachments().add(id, "Petter", "safe.txt",
        "text/plain", new ByteArrayInputStream(new byte[]{1}));
    final Path dir = active(id).resolve("attachments").resolve(attached.id().toString());
    final Path yaml = dir.resolve("metadata.yml");
    final String original = Files.readString(yaml);
    final Path outside = Files.writeString(checkout.resolve("outside.txt"), "untouched");
    for (final String name : List.of("../../outside.txt", "C:/outside.txt", "metadata.yml",
        "C:stream", "CON", "file. ")) {
      Files.writeString(yaml, original.replace("safe.txt", name));
      assertThatThrownBy(() -> store.attachments().copyContent(id, attached.id(),
          new ByteArrayOutputStream())).isInstanceOf(TicketDataException.class);
      assertThatThrownBy(() -> store.attachments().delete(id, attached.id()))
          .isInstanceOf(TicketDataException.class);
    }
    Files.writeString(yaml,
        original.replace(attached.id().toString(), UUID.randomUUID().toString()));
    assertThat(store.attachments().list(id)).isEmpty();
    assertThat(Files.readString(outside)).isEqualTo("untouched");
    final TicketCommentDbo comment = store.comments().add(id, "System", "intact");
    final Path comments = active(id).resolve("comments");
    Files.createDirectory(comments.resolve("invalid-uuid"));
    Files.createDirectory(comments.resolve(UUID.randomUUID().toString()));
    assertThat(store.comments().list(id)).containsExactly(comment);
    assertThat(store.tickets().find(id)).contains(ticket);
    assertThat(store.problems()).hasSizeGreaterThanOrEqualTo(3);
  }

  @Test
  void aWriteCannotTargetAnotherTicketOrEscapeItsOwnDirectory() throws IOException {
    final TicketDbo ticket = create();
    final TicketDbo neighbor = create();
    final TicketTransactions writes = new TicketTransactions(new TicketFiles(checkout));
    assertThatThrownBy(() -> writes.begin(ticket.id(), active(neighbor.id())))
        .isInstanceOf(IOException.class);
    assertThatThrownBy(() -> writes.begin(ticket.id(), active(ticket.id()).resolve("../outside")))
        .isInstanceOf(IOException.class);
    assertThat(store.tickets().find(neighbor.id())).contains(neighbor);
  }

  @Test
  void aLinkedChildDirectoryCannotReadOrPublishOutsideTheTicket() throws IOException {
    final TicketDbo ticket = create();
    final Path outside = Files.createDirectory(checkout.resolve("outside"));
    final Path link = active(ticket.id()).resolve("comments");
    try {
      Files.createSymbolicLink(link, outside);
    } catch (final FileSystemException | UnsupportedOperationException e) {
      Assumptions.abort(
          "This filesystem does not permit creating symbolic links: " + e.getMessage());
    }
    assertThatThrownBy(() -> store.comments().add(ticket.id(), "System", "escaped"))
        .isInstanceOf(TicketStorageException.class);
    assertThat(store.comments().list(ticket.id())).isEmpty();
    assertThat(store.problems()).anyMatch(problem -> problem.problemId().endsWith("comments"));
    assertThat(outside).isEmptyDirectory();
  }

  @Test
  void refreshesLocationAndHeaderCachesAfterExternalUpdates() throws IOException {
    final TicketDbo ticket = create();
    final Path yaml = active(ticket.id()).resolve("ticket.yml");
    assertThat(store.tickets().listActive()).containsExactly(ticket.metadata());
    final String changed = Files.readString(yaml).replace("Ticket title", "Edited title");
    Files.writeString(yaml, changed);
    Files.setLastModifiedTime(yaml, FileTime.fromMillis(10000));
    assertThat(store.tickets().listActive()).singleElement()
        .satisfies(header -> assertThat(header.title()).isEqualTo("Edited title"));
    final TicketId imported = new TicketId("CA-250501-ABC234");
    final Path importedDir = Files.createDirectories(active(imported));
    Files.writeString(importedDir.resolve("ticket.yml"),
        changed.replace(ticket.id().value(), imported.value()));
    Files.writeString(importedDir.resolve("description.md"), "Imported through Git");
    store.refresh();
    assertThat(store.tickets().find(imported).orElseThrow().text()).isEqualTo(
        "Imported through Git");
    assertThat(store.tickets().listActive()).hasSize(2);
  }

  @Test
  void anInterruptedWriteIsReportedWithoutDiscardingEitherFileGeneration() throws IOException {
    final TicketDbo ticket = create();
    final TicketDbo other = create();
    final Path work = checkout.resolve(".canai/.ticket-work").resolve(ticket.id().value());
    final Path old = Files.createDirectories(work.resolve("old"));
    final Path staged = Files.createDirectories(work.resolve("new"));
    Files.copy(active(ticket.id()).resolve("description.md"), old.resolve("description.md"));
    Files.writeString(staged.resolve("description.md"), "proposed edit");
    Files.writeString(work.resolve("plan.yml"), "operation: update\n");
    open();
    assertThat(store.tickets().listActive()).containsExactly(other.metadata());
    assertThatThrownBy(() -> store.comments().add(ticket.id(), "Petter", "update"))
        .isInstanceOf(TicketDataException.class);
    assertThat(store.problems()).anyMatch(problem -> problem.name().contains("Unfinished"));
    assertThat(Files.readString(staged.resolve("description.md"))).isEqualTo("proposed edit");
    assertThat(Files.readString(old.resolve("description.md"))).isEqualTo(ticket.text());
    assertThat(Files.readString(work.getParent().resolve(".gitignore"))).isEqualTo("*\n");
  }
}
