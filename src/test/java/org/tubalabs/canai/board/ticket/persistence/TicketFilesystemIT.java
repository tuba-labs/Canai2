package org.tubalabs.canai.board.ticket.persistence;

import static java.nio.charset.StandardCharsets.UTF_8;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.FileInputStream;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Clock;
import java.time.Duration;
import java.util.Optional;
import java.util.OptionalLong;
import java.util.UUID;
import javax.imageio.ImageIO;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledOnOs;
import org.junit.jupiter.api.condition.OS;
import org.junit.jupiter.api.io.TempDir;
import org.tubalabs.canai.app.board.registration.BoardBaseDbo;
import org.tubalabs.canai.app.report.video.VideoCapture;
import org.tubalabs.canai.board.ticket.TicketDbo;
import org.tubalabs.canai.board.ticket.TicketId;
import org.tubalabs.canai.board.ticket.advice.AdviceSubject;
import org.tubalabs.canai.board.ticket.advice.BlockerMessageDbo;
import org.tubalabs.canai.board.ticket.attachments.TicketAttachmentDbo;
import org.tubalabs.canai.board.ticket.boardstate.TicketStatus;
import org.tubalabs.canai.board.ticket.prompts.PromptPricing;
import org.tubalabs.canai.board.ticket.prompts.TicketPromptRequestDbo;
import org.tubalabs.canai.board.ticket.prompts.TicketPromptResponseDbo;
import org.tubalabs.canai.board.ticket.report.ImplementationReport;
import org.tubalabs.canai.board.ticket.report.ReportScreenshot;
import org.tubalabs.canai.integration.ai.RunTiming;
import org.tubalabs.canai.integration.ai.TokenUsage;
import org.tubalabs.canai.integration.ai.prompts.PromptType;
import org.tubalabs.canai.tools.IdGenerator;

@Tag("manual-integration")
class TicketFilesystemIT extends TicketRepositoryFixture {
  @Test
  void replaysAndExtendsLargeTickets() throws IOException {
    final TicketDbo ticket = create();
    final String design = "a".repeat(51 * 1024 * 1024);
    store.design().saveDesign(ticket.id(), design);
    open();
    assertThat(store.design().getDesignDocument(ticket.id())).contains(design);
    store.design().saveDesign(ticket.id(), "smaller");
    open();
    assertThat(store.design().getDesignDocument(ticket.id())).contains("smaller");
    final Path root = active(ticket.id());
    assertThat(Files.size(root.resolve("ticket.jsonl"))).isGreaterThan(50L * 1024 * 1024);
    assertThat(root).isDirectoryContaining("glob:**ticket.jsonl");
    try (final java.util.stream.Stream<Path> paths = Files.list(root)) {
      assertThat(paths).hasSize(2);
    }
  }

  @Test
  @EnabledOnOs(OS.WINDOWS)
  void rejectsDirectoryJunctionsWithoutTouchingTheirTarget() throws Exception {
    final TicketDbo ticket = create();
    final Path dir = active(ticket.id());
    final Path outside = Files.createDirectory(checkout.resolve("outside"));
    final Path junction = dir.resolve("comments");
    run(dir, "cmd.exe", "/d", "/c", "mklink", "/J", "comments", "..\\..\\..\\outside");
    try {
      assertThatThrownBy(() -> store.comments().add(ticket.id(), "Petter", "escape"))
          .isInstanceOf(TicketStorageException.class);
      assertThat(store.problems()).anyMatch(problem -> problem.problemId().endsWith("comments"));
      assertThat(outside).isEmptyDirectory();
    } finally {
      Files.delete(junction);
    }
  }

  @Test
  @EnabledOnOs(OS.WINDOWS)
  void rejectsReportDirectoryJunctions() throws Exception {
    final Path outside = Files.createDirectory(checkout.resolve("outside"));
    final Path junction = checkout.resolve("report");
    final ImplementationReport.Image image = new ImplementationReport.Image("one.png", "One");
    final Path file = outside.resolve(image.file());
    ImageIO.write(new BufferedImage(1, 1, BufferedImage.TYPE_INT_RGB), "png", file.toFile());
    assertThat(ReportScreenshot.read(outside, image).filename()).isEqualTo(image.file());
    run(checkout, "cmd.exe", "/d", "/c", "mklink", "/J", "report", "outside");
    try {
      final Path clip = Files.writeString(outside.resolve("demo.webm"), "private");
      new VideoCapture(new BoardBaseDbo("demo", "Demo", "repo", null), checkout)
          .stage(checkout, junction, new TicketId("CA-261220-W6968C"),
              UUID.randomUUID(), 1, Optional.empty());
      assertThat(clip).hasContent("private");
      assertThatThrownBy(() -> ReportScreenshot.read(junction, image))
          .isInstanceOf(IOException.class);
    } finally {
      Files.delete(junction);
    }
  }

  @Test
  @EnabledOnOs(OS.WINDOWS)
  void retainsBothGenerationsWhenAFileLockInterruptsAnArchiveCommit() throws IOException {
    final TicketDbo ticket = create();
    store = new TicketGitRepoStorage(checkout, new IdGenerator(),
        Clock.offset(CLOCK, Duration.ofHours(1)), () -> DEFAULTS);
    assertThat(store.tickets().listActive()).containsExactly(ticket.metadata());
    final Path dir = active(ticket.id());
    final Path metadata = dir.resolve("ticket.jsonl");
    final long offset = Files.size(metadata);
    try (final java.nio.channels.FileChannel handle = java.nio.channels.FileChannel.open(
        metadata, java.nio.file.StandardOpenOption.READ, com.sun.nio.file.ExtendedOpenOption.NOSHARE_WRITE)) {
      assertThat(handle.size()).isPositive();
      assertThatThrownBy(() -> store.tickets().saveTicket(ticket.toBuilder()
          .status(TicketStatus.DONE).text("Proposed edit").build()))
          .isInstanceOf(TicketStorageException.class);
    }
    store.reconcileActive();
    assertThat(store.display().tickets().find(ticket.id())).contains(ticket);
    open();
    assertThat(store.tickets().listActive()).isEmpty();
    assertThat(store.problems()).anyMatch(problem -> problem.name().contains("Unfinished"));
    final Path pending = checkout.resolve(".canai/.ticket-work").resolve(ticket.id().value());
    assertThat(Files.readString(pending.resolve("plan.yml")))
        .contains("update", "tickets_done/2026-11/" + ticket.id(), "offset: " + offset);
    assertThat(Files.readString(pending.resolve("event.jsonl")))
        .contains("Proposed edit", "activity.yml", "DONE");
    assertThat(Files.size(metadata)).isEqualTo(offset);
    Files.move(pending, checkout.resolve("reviewed-write"));
    store.refresh();
    assertThat(store.tickets().find(ticket.id())).contains(ticket);
    assertThat(store.lastActivity(ticket.id())).isEqualTo(ticket.created());
    assertThat(store.problems()).isEmpty();
  }

  @Test
  @EnabledOnOs(OS.WINDOWS)
  void lockedMoveLeavesOnlyTheSourceAndCanBeRetried(@TempDir Path destination) throws IOException {
    final TicketGitRepoStorage target = new TicketGitRepoStorage(destination, new IdGenerator(),
        CLOCK, () -> DEFAULTS);
    final TicketDbo ticket = create();
    final TicketId id = ticket.id();
    final long sequence = store.moves().inspect(id).sequence();
    final Path log = active(id).resolve("ticket.jsonl");
    try (final FileInputStream handle = new FileInputStream(log.toFile())) {
      assertThat(handle.read()).isNotNegative();
      assertThatThrownBy(() -> store.moves().move(id, ticket.version(), sequence, target.moves()))
          .isInstanceOf(TicketStorageException.class);
    }
    open();
    target.refresh();
    assertThat(store.tickets().find(id)).contains(ticket);
    assertThat(target.tickets().find(id)).isEmpty();
    store.moves().move(id, ticket.version(), sequence, target.moves());
    assertThat(store.display().tickets().find(id)).isEmpty();
    assertThat(target.display().tickets().find(id)).contains(ticket);
  }

  @Test
  @EnabledOnOs(OS.WINDOWS)
  void journalsAnInterruptedWholeTicketDeletion() throws IOException {
    final TicketDbo ticket = create();
    final TicketDbo unrelated = create();
    final Path dir = active(ticket.id());
    final Path pending = checkout.resolve(".canai/.ticket-work").resolve(ticket.id().value());
    final String text = "Keep this attachment during recovery";
    final TicketAttachmentDbo attachment = store.attachments().add(ticket.id(), "Tester",
        "notes.txt", "text/plain", new ByteArrayInputStream(text.getBytes(UTF_8)));
    assertThat(store.tickets().listActive()).contains(ticket.metadata(), unrelated.metadata());

    try (final FileInputStream handle = new FileInputStream(dir.resolve("ticket.jsonl").toFile())) {
      assertThat(handle.read()).isNotNegative();
      assertThatThrownBy(() -> store.deletion().delete(ticket.id(), ticket.version(), ignored -> {}))
          .isInstanceOf(TicketStorageException.class);
    }
    assertThat(Files.readString(pending.resolve("plan.yml")))
        .contains("delete", "tickets/" + ticket.id());
    assertThat(pending.resolve("committed")).doesNotExist();
    assertThat(dir.resolve("ticket.jsonl")).exists();
    open();
    assertThat(store.tickets().listActive()).containsExactly(unrelated.metadata());
    assertThat(store.problems()).anyMatch(problem -> problem.name().contains("Unfinished"));

    Files.move(pending, checkout.resolve("reviewed-deletion"));
    store.refresh();
    assertThat(store.tickets().find(ticket.id())).contains(ticket);
    final ByteArrayOutputStream bytes = new ByteArrayOutputStream();
    store.attachments().copyContent(ticket.id(), attachment.id(), bytes);
    assertThat(bytes.toString(UTF_8)).isEqualTo(text);
    store.deletion().delete(ticket.id(), ticket.version(), ignored -> {});
    assertThat(dir).doesNotExist();
    assertThat(archived(ticket.id())).doesNotExist();
    assertThat(store.problems()).isEmpty();
  }

  @Test
  void gitCheckoutPreservesUploadBytesAndExactPromptLineEndings() throws Exception {
    final TicketDbo ticket = create();
    final byte[] content = "text upload\nwith\r\nmixed endings\n".getBytes(UTF_8);
    final TicketAttachmentDbo upload = store.attachments().add(ticket.id(), "Petter", "notes.txt",
        "text/plain", new ByteArrayInputStream(content));
    final TicketPromptRequestDbo request = store.prompts().create(ticket.id(), PromptType.DESIGN,
        ENGINE, "a\nb\r\n", Optional.empty());
    final RunTiming timing = new RunTiming(150, 50, 20, OptionalLong.of(70), OptionalLong.empty());
    final TicketPromptResponseDbo response = new TicketPromptResponseDbo(ticket.id(), request.id(),
        true, "Reply\r\n  exact\n", request.timestamp(), Optional.empty(),
        Optional.of(new TokenUsage(1, OptionalLong.empty(), 0)), Optional.empty(),
        Optional.of(timing), Optional.of(new PromptPricing("1", "0", "0", "0.000001")));
    store.promptResponses().record(response);
    final AdviceSubject subject = new AdviceSubject(ticket.id(), UUID.randomUUID(),
        Optional.empty());
    final BlockerMessageDbo advice = store.blockerMessages().begin(subject, 1,
        "Explain this", ENGINE, "First line\r\nSecond line\n");
    run(checkout, "git", "init", "--quiet");
    run(checkout, "git", "-c", "core.autocrlf=true", "add", ".canai");
    run(checkout, "git", "check-ignore", "--quiet", ".canai/.ticket-work/example");
    final Path dir = active(ticket.id());
    Files.delete(dir.resolve("attachments").resolve(upload.id().toString()).resolve("notes.txt"));
    Files.delete(dir.resolve("ticket.jsonl"));
    run(checkout, "git", "-c", "core.autocrlf=true", "checkout-index", "--all", "--force");
    store.refresh();
    final ByteArrayOutputStream bytes = new ByteArrayOutputStream();
    store.attachments().copyContent(ticket.id(), upload.id(), bytes);
    assertThat(bytes.toByteArray()).isEqualTo(content);
    assertThat(store.prompts().find(ticket.id(), request.id())).contains(request);
    assertThat(store.promptResponses().find(ticket.id(), request.id())).contains(response);
    assertThat(store.blockerMessages().history(subject)).containsExactly(advice);
  }

  private static void run(Path dir, String... args) throws Exception {
    final Process process = new ProcessBuilder(args).directory(dir.toFile())
        .redirectErrorStream(true).start();
    final String output = new String(process.getInputStream().readAllBytes(), UTF_8);
    assertThat(process.waitFor()).as(output).isZero();
  }
}
