package org.tubalabs.canai.board.ticket.persistence;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.fasterxml.jackson.databind.node.ObjectNode;
import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.channels.FileChannel;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.stream.IntStream;
import javax.imageio.ImageIO;
import org.junit.jupiter.api.Test;
import org.tubalabs.canai.board.ticket.TicketDbo;
import org.tubalabs.canai.board.ticket.attachments.TicketAttachmentDbo;
import org.tubalabs.canai.board.ticket.boardstate.TicketStatus;
import org.tubalabs.canai.board.ticket.comments.TicketCommentDbo;
import org.tubalabs.canai.board.ticket.persistence.files.TicketMigration;
import org.tubalabs.canai.board.ticket.persistence.files.TicketYaml;
import org.tubalabs.canai.board.ticket.prompts.TicketPromptRequestDbo;
import org.tubalabs.canai.board.ticket.prompts.TicketPromptResponseDbo;
import org.tubalabs.canai.board.ticket.report.ReportImageDbo;
import org.tubalabs.canai.integration.ai.prompts.PromptType;
import org.tubalabs.canai.tools.CanaiDirectory;
import org.tubalabs.canai.tools.RepositoryFiles;

class TicketEventsTest extends TicketRepositoryFixture {
  @Test
  void replaysRetiredTypesAcrossActiveAndArchivedHistoryWithoutNewEvents() throws IOException {
    checkout = Files.createDirectory(checkout.resolve("board"));
    open();
    final TicketDbo running = store.tickets().saveTicket(create().toBuilder()
        .status(TicketStatus.RUNNING).skipDesign(true).aiTests(false)
        .ticketSubState(Optional.of(TicketStatus.RUNNING.substate().IMPLEMENTING)).build());
    final TicketPromptRequestDbo request = store.prompts().create(running.id(),
        PromptType.IMPLEMENTATION, ENGINE, "Exact request\r\n", Optional.empty());
    final TicketPromptResponseDbo reply = new TicketPromptResponseDbo(running.id(), request.id(),
        true, "Original reply\r\n", request.timestamp(), Optional.empty(), Optional.empty(),
        Optional.empty());
    store.promptResponses().record(reply);
    final TicketCommentDbo comment = store.comments().add(running.id(), "user", "Approved");
    final TicketDbo done = store.tickets().saveTicket(create().toBuilder()
        .status(TicketStatus.DONE).build());
    final Path current = active(running.id()).resolve("ticket.jsonl");
    final Path archive = archived(done.id()).resolve("ticket.jsonl");
    for (final Path file : List.of(current, archive)) {
      final String retired = Files.readString(file)
          .replace("IMPLEMENTATION", "MICRO_IMPLEMENTATION")
          .replace("IMPLEMENTING", "MICRO_IMPLEMENTATION");
      assertThat(retired).contains("MICRO_IMPLEMENTATION");
      Files.writeString(file, retired);
    }
    final String before = Files.readString(current);
    final String archived = Files.readString(archive);
    final TicketMigration migration = new TicketMigration(checkout);
    for (int index = 0; index < 2; index++) {
      migration.run("verify");
      open();
      assertThat(store.tickets().find(running.id())).contains(running);
      assertThat(store.tickets().find(done.id())).contains(done);
      assertThat(store.comments().list(running.id())).containsExactly(comment);
      assertThat(store.history().transitions(running.id()).getLast().step())
          .isEqualTo(running.ticketSubState());
      assertThat(store.prompts().find(running.id(), request.id())).contains(request);
      assertThat(store.promptResponses().find(running.id(), request.id())).contains(reply);
      assertThat(Files.readString(current)).isEqualTo(before);
      assertThat(Files.readString(archive)).isEqualTo(archived);
    }
    store.tickets().saveTicket(running.toBuilder().title("New title").build());
    assertThat(Files.readString(current)).startsWith(before);
    assertThat(Files.readString(current).substring(before.length())).contains("IMPLEMENTATION")
        .doesNotContain("MICRO_IMPLEMENTATION");
  }

  @Test
  void appendsAtomicChangesAndReplaysOnlyCurrentRecords() throws Exception {
    final TicketDbo ticket = create();
    final Path directory = active(ticket.id());
    final Path log = directory.resolve("ticket.jsonl");
    assertThat(directory).isDirectoryContaining("glob:**ticket.jsonl");
    assertThat(directory).isDirectoryNotContaining("glob:**.yml");
    final String first = Files.readString(log);
    final Path core = directory.resolve("ticket.yml");
    final Object revision = store.merges().board().files().fileAttributes(core).fileKey();
    final TicketCommentDbo comment = store.comments().add(ticket.id(), "user", "early");
    final TicketGitRepoStorage pinned = store.display();
    store.comments().edit(ticket.id(), comment.id(), "later");
    assertThat(store.display().comments().list(ticket.id()).getFirst().content()).isEqualTo("later");
    assertThat(store.merges().board().files().fileAttributes(core).fileKey()).isSameAs(revision);
    assertThat(pinned.comments().list(ticket.id())).containsExactly(comment);
    store.comments().delete(ticket.id(), comment.id());
    try (final ExecutorService pool = Executors.newVirtualThreadPerTaskExecutor()) {
      final List<Future<TicketCommentDbo>> writes = IntStream.range(0, 8).mapToObj(i -> pool.submit(
              () -> store.comments().add(ticket.id(), "user", "comment " + i))).toList();
      for (final Future<TicketCommentDbo> write : writes) {
        write.get();
      }
    }
    final String committed = Files.readString(log);
    assertThat(committed).startsWith(first).contains("early", "later", "\"version\":1",
        "\"sequence\":12");
    assertThat(committed.lines()).hasSize(12);
    Files.writeString(log, "{", StandardOpenOption.APPEND);
    open();
    assertThatThrownBy(() -> store.tickets().find(ticket.id()))
        .isInstanceOf(TicketDataException.class);
    try (final FileChannel file = FileChannel.open(log,
        StandardOpenOption.WRITE)) {
      file.truncate(committed.getBytes(java.nio.charset.StandardCharsets.UTF_8).length);
    }
    open();
    assertThat(store.comments().list(ticket.id())).hasSize(8).doesNotContain(comment);
  }

  @Test
  void migrationAcceptsReleasedLeaseStagingButRejectsOutstandingWork() throws IOException {
    final Path board = Files.createDirectory(checkout.resolve("board"));
    final RepositoryFiles disk = new RepositoryFiles(board);
    final Path leases = board.resolve(CanaiDirectory.NAME).resolve(".ticket-leases");
    disk.prepareIgnoredDirectory(leases);
    final Path lease = leases.resolve("CA-261224-ABCDEF.yml");
    disk.writeText(lease, "reserved");
    final TicketMigration migration = new TicketMigration(board);
    assertThatThrownBy(() -> migration.run("migrate")).isInstanceOf(IOException.class)
        .hasMessageContaining(lease.toString());
    Files.delete(lease);
    final Path staged = Files.writeString(leases.resolve(".tmp/write-1.tmp"), "unfinished");
    assertThatThrownBy(() -> migration.run("migrate")).isInstanceOf(IOException.class)
        .hasMessageContaining(staged.toString());
    assertThat(checkout.resolve(".board-ticket-backup")).doesNotExist();
    Files.delete(staged);
    migration.run("migrate");
    migration.run("verify");
    assertThat(checkout.resolve(".board-ticket-backup/complete")).exists();
    assertThat(leases.resolve(".tmp/.gitignore")).exists();
  }

  @Test
  void migrationVerifiesBeforeSwappingAndResumesFromBackup() throws Exception {
    checkout = Files.createDirectory(checkout.resolve("board"));
    open();
    final TicketDbo active = create();
    final TicketDbo done = store.tickets().saveTicket(create().toBuilder()
        .status(TicketStatus.DONE).build());
    final TicketPromptRequestDbo request = store.prompts().create(active.id(), PromptType.DESIGN,
        ENGINE, "First\r\nSecond", Optional.empty());
    final TicketPromptResponseDbo response = new TicketPromptResponseDbo(active.id(), request.id(),
        true, "Reply\r\n", request.timestamp(), Optional.empty(), Optional.empty(), Optional.empty());
    store.promptResponses().record(response);
    final byte[] bytes = {0, -1, 2};
    final TicketAttachmentDbo file = store.attachments().add(done.id(), "user", "test.bin",
        "application/octet-stream", new ByteArrayInputStream(bytes));
    final Path current = active(active.id());
    final Path archive = archived(done.id());
    final Path attachment = archive.resolve("attachments").resolve(file.id().toString());
    final Path prompt = Files.createDirectories(current.resolve("prompts")
        .resolve(request.id().toString()));
    legacy(current, active);
    legacy(archive, done);
    Files.write(attachment.resolve("metadata.yml"), TicketYaml.bytes(file));
    for (final String name : List.of("request", "response")) {
      final ObjectNode fields =
          TicketYaml.fields(name.equals("request") ? request : response);
      Files.writeString(prompt.resolve(name + ".txt"), fields.remove("message").asText());
      Files.write(prompt.resolve(name + ".yml"), TicketYaml.bytes(fields));
    }
    final UUID imageId = ReportImageDbo.key(request.id(), "example.png");
    final Path image = Files.createDirectories(current.resolve("reportImages")
        .resolve(imageId.toString()));
    final ReportImageDbo metadata = new ReportImageDbo(active.id(), imageId, request.id(),
        "example.png");
    final ByteArrayOutputStream png = new ByteArrayOutputStream();
    ImageIO.write(new BufferedImage(3, 2, BufferedImage.TYPE_INT_RGB), "png", png);
    Files.write(image.resolve("image.png"), png.toByteArray());
    Files.write(image.resolve("metadata.yml"), TicketYaml.bytes(new ReportImageDbo(
        active.id(), imageId, request.id(), "mismatch.png")));
    final TicketMigration migration = new TicketMigration(checkout);
    assertThatThrownBy(() -> migration.run("migrate")).isInstanceOf(IOException.class)
        .hasMessageContaining("image reference mismatch");
    assertThat(current.resolve("ticket.yml")).exists();
    Files.write(image.resolve("metadata.yml"), TicketYaml.bytes(metadata));
    Files.write(attachment.resolve("test.bin"), new byte[1]);
    assertThatThrownBy(() -> migration.run("migrate")).isInstanceOf(IOException.class);
    assertThat(current.resolve("ticket.yml")).exists();
    Files.write(attachment.resolve("test.bin"), bytes);
    final Path backup = checkout.resolveSibling("." + checkout.getFileName() + "-ticket-backup");
    final Path saved = backup.resolve("original").resolve(checkout.getFileName()).resolve(".canai");
    Files.createDirectories(saved);
    Files.move(current.getParent(), saved.resolve("tickets"));
    migration.run("migrate");
    migration.run("migrate");
    migration.run("verify");
    assertThat(Files.readAllLines(current.resolve("ticket.jsonl"))).hasSize(1);
    assertThat(current.resolve("ticket.yml")).doesNotExist();
    open();
    assertThat(store.tickets().find(active.id())).contains(active);
    assertThat(store.tickets().find(done.id())).contains(done);
    assertThat(store.reportImages().png(active.id(), request.id(), "example.png"))
        .isEqualTo(png.toByteArray());
    assertThat(store.prompts().find(active.id(), request.id())).contains(request);
    assertThat(store.promptResponses().find(active.id(), request.id())).contains(response);
    final TicketDbo reopened = store.tickets().saveTicket(done.toBuilder()
        .status(TicketStatus.TODO).build());
    final ByteArrayOutputStream output = new ByteArrayOutputStream();
    store.attachments().copyContent(reopened.id(), file.id(), output);
    assertThat(output.toByteArray()).isEqualTo(bytes);
    migration.run("rollback");
    assertThat(Files.readAllBytes(attachment.resolve("test.bin"))).isEqualTo(bytes);
    assertThat(current.resolve("ticket.jsonl")).doesNotExist();
    assertThat(Files.readString(current.resolve("description.md"))).isEqualTo(active.text());
  }

  private void legacy(Path directory, TicketDbo ticket) throws IOException {
    Files.delete(directory.resolve("ticket.jsonl"));
    Files.write(directory.resolve("ticket.yml"), TicketYaml.bytes(ticket.metadata()));
    Files.writeString(directory.resolve("description.md"), ticket.text());
  }
}
