package org.tubalabs.canai.integration.git;

import static java.nio.charset.StandardCharsets.UTF_8;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.tubalabs.canai.integration.git.LocalGitCommand.run;

import java.io.BufferedWriter;
import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.tubalabs.canai.board.knowledge.KnowledgeRequest.Kind;
import org.tubalabs.canai.board.knowledge.KnowledgeVersion;
import org.tubalabs.canai.board.knowledge.attachments.KnowledgeAttachmentDbo;
import org.tubalabs.canai.board.knowledge.attachments.KnowledgeAttachments;
import org.tubalabs.canai.board.knowledge.usage.EntryVersionDbo;
import org.tubalabs.canai.board.knowledge.usage.KnowledgeStatistics;
import org.tubalabs.canai.board.knowledge.usage.ObservationDbo;
import org.tubalabs.canai.board.knowledge.usage.VersionStatistics;
import org.tubalabs.canai.board.memories.MemoryDbo;
import org.tubalabs.canai.board.memories.MemoryService;
import org.tubalabs.canai.board.ticket.TicketId;
import org.tubalabs.canai.board.ticket.attachments.TicketAttachmentUpload;
import org.tubalabs.canai.board.ticket.prompts.TicketPromptRequestDbo;
import org.tubalabs.canai.board.ticket.prompts.TicketPromptResponseDbo;
import org.tubalabs.canai.integration.ai.EngineChoice;
import org.tubalabs.canai.integration.ai.prompts.PromptType;
import org.tubalabs.canai.tools.BoardFileSize;
import org.tubalabs.canai.tools.CanaiDirectory;
import org.tubalabs.canai.tools.ProgressReporter;

@Tag("manual-integration")
class GitBoardHistoryIT {
  @Test
  void onlyTicketLogsCanExceedBoardLimit(@TempDir Path root) throws IOException {
    run(root, "init", "-b", "test").require("Initialize");
    final BoardTree tree = new BoardTree(root);
    final Path ticket = Files.createDirectories(root.resolve(".canai/tickets/CA-261218-ABC234"));
    final Path log = ticket.resolve("ticket.jsonl");
    try (final BufferedWriter output = Files.newBufferedWriter(log)) {
      final String chunk = "a".repeat(1024 * 1024);
      for (int i = 0; i < 51; i++) {
        output.write(chunk);
      }
    }
    tree.check(false);
    commit(root);
    tree.validate("HEAD");
    final Path upload = Files.createDirectories(ticket.resolve("attachments/example"));
    Files.move(log, upload.resolve("ticket.jsonl"));
    assertThatThrownBy(() -> tree.check(false)).isInstanceOf(IOException.class);
    commit(root);
    assertThatThrownBy(() -> tree.validate("HEAD")).isInstanceOf(GitCheckoutException.class);
  }

  @Test
  void preservesKnowledgeAttachmentBytesAcrossBoardCheckouts(@TempDir Path root)
      throws IOException {
    final Path source = Files.createDirectory(root.resolve("source"));
    run(source, "init", "-b", "test").require("Initialize");
    final GitRemote remote = new GitRemote(source.toString(), Optional.empty(), Optional.empty());
    final Path data = root.resolve("board");
    new GitBoardCheckout(data).create(source, remote, ProgressReporter.NONE);
    run(data, "config", "core.autocrlf", "true").require("Enable line ending conversion");
    final MemoryService catalog = MemoryService.products(data);
    final MemoryDbo entry = catalog.createProduct("Examples", List.of("UI"), "Before");
    final byte[] bytes = "first\r\nsecond\r\n".getBytes(UTF_8);
    final TicketAttachmentUpload upload = new TicketAttachmentUpload("example.txt", "text/plain",
        () -> new ByteArrayInputStream(bytes));
    new KnowledgeAttachments(data).save(Kind.PRODUCT, entry.entryId(),
        KnowledgeAttachments.reference(upload.id()), List.of(upload), body -> {
          catalog.saveReviewed(entry.toBuilder().memory(body).build(), entry.revision());
          return null;
        });
    final String revision = catalog.current().revision();
    catalog.deleteMemory(entry);
    final BoardHistory history = new GitBoardHistory();
    final String tip = history.checkpoint(data, remote.url());
    assertThat(history.synchronize(data, remote, tip)).isEmpty();
    final Path copy = root.resolve("copy");
    new GitBoardCheckout(copy).create(source, remote, ProgressReporter.NONE);
    final KnowledgeAttachments restored = new KnowledgeAttachments(copy);
    final String body = KnowledgeVersion.read(copy, revision).snapshot()
        .products().get(entry.entryId()).memory();
    final KnowledgeAttachmentDbo file = restored.list(Kind.PRODUCT, entry.entryId(), body)
        .getFirst();
    assertThat(restored.read(file, 0, 100)).containsExactly(bytes);
  }

  @Test
  void synchronizesRolledKnowledgeHistory(@TempDir Path root) throws IOException {
    final Path source = Files.createDirectory(root.resolve("source"));
    run(source, "init", "-b", "test").require("Initialize");
    final GitRemote remote = new GitRemote(source.toString(), Optional.empty(), Optional.empty());
    final Path data = root.resolve("board");
    new GitBoardCheckout(data).create(source, remote, ProgressReporter.NONE);
    final MemoryService catalog = MemoryService.products(data);
    final MemoryDbo product = catalog.createProduct("Filters", List.of("UI"), "Keep filters");
    final KnowledgeVersion pin = catalog.current();
    final KnowledgeStatistics usage = new KnowledgeStatistics(data);
    final UUID initial = observe(usage, pin, product);
    final String category = pin.aliases().reference("UI");
    final Path directory = data.resolve(CanaiDirectory.NAME)
        .resolve("knowledge/.usage/categories");
    final Path first = directory.resolve(category + ".00000001.jsonl");
    final Path next = directory.resolve(category + ".00000002.jsonl");
    final int count = fillPart(first, initial);
    final UUID extra = observe(usage, pin, product);
    assertThat(Files.size(first)).isLessThanOrEqualTo(BoardFileSize.MAX_BYTES);
    assertThat(Files.size(first) + Files.size(next)).isGreaterThan(BoardFileSize.MAX_BYTES);
    assertThat(Files.readString(next)).contains(extra.toString());
    final BoardHistory history = new GitBoardHistory();
    final String head = KnowledgeStatistics.checkpoint(data,
        () -> history.checkpoint(data, remote.url()));
    assertThat(history.synchronize(data, remote, head)).isEmpty();
    final Path copy = root.resolve("copy");
    new GitBoardCheckout(copy).create(source, remote, ProgressReporter.NONE);
    for (final Path part : List.of(first, next)) {
      assertThat(Files.mismatch(part, copy.resolve(data.relativize(part)))).isEqualTo(-1);
    }
    final VersionStatistics received = new KnowledgeStatistics(copy)
        .compare(EntryVersionDbo.product(product)).getFirst();
    assertThat(received.supplied()).isEqualTo(count + 1);
    assertThat(received.history()).extracting(ObservationDbo::exchange)
        .contains(initial, extra).doesNotHaveDuplicates();
  }

  private static UUID observe(KnowledgeStatistics usage, KnowledgeVersion pin, MemoryDbo product)
      throws IOException {
    final TicketId ticket = new TicketId("CA-261224-ABC234");
    final OffsetDateTime at = OffsetDateTime.parse("2026-12-24T12:00Z");
    final UUID id = UUID.randomUUID();
    final EngineChoice engine = new EngineChoice("測試", null, null);
    final TicketPromptRequestDbo request = new TicketPromptRequestDbo(ticket, id,
        PromptType.DESIGN, "Prompt", engine, at, Optional.of(pin.revision()));
    final TicketPromptResponseDbo reply = new TicketPromptResponseDbo(ticket, id, true,
        "{\"usedKnowledge\":[]}", at.plusSeconds(1), Optional.empty(), Optional.empty(),
        Optional.empty());
    usage.observe(pin, Set.of(product.entryId()), request, Optional.of(reply));
    return id;
  }

  private static int fillPart(Path part, UUID initial) throws IOException {
    final String line = Files.readString(part);
    final int count = (int) (BoardFileSize.MAX_BYTES / line.getBytes(UTF_8).length);
    try (final BufferedWriter writer = Files.newBufferedWriter(part)) {
      writer.write(line);
      for (int index = 1; index < count; index++) {
        writer.write(line.replace(initial.toString(), new UUID(0, index).toString()));
      }
    }
    return count;
  }

  @Test
  void checkpointsTicketLogsWithoutPublishingThem(@TempDir Path root) throws IOException {
    final Path source = Files.createDirectory(root.resolve("source"));
    run(source, "init", "-b", "test").require("Initialize");
    final GitRemote remote = new GitRemote(source.toString(), Optional.empty(), Optional.empty());
    final Path data = root.resolve("board");
    new GitBoardCheckout(data).create(source, remote, ProgressReporter.NONE);
    final BoardHistory history = new GitBoardHistory();
    final String board = history.checkpoint(data, remote.url());
    final Path logs = CanaiDirectory.ticketLogs(data);
    assertThat(logs).doesNotExist();
    final String task = ".canai/yolo_done/CA-261218-H2YSXB/description.md";
    final String check = ".canai/tickets_done/2026-12/CA-261218-H2YSXC/ticket.yml";
    Files.createDirectories(logs.resolve(task).getParent());
    Files.writeString(logs.resolve(task), "Private task");
    final Path pending = Files.createDirectories(CanaiDirectory.privateTicketsRoot(data)
        .resolve(".ticket-work/CA-261218-H2YSXB"));
    assertThatThrownBy(() -> history.checkpoint(data, remote.url()))
        .isInstanceOf(IOException.class).hasMessageContaining("unfinished private");
    Files.delete(pending);
    assertThat(history.checkpoint(data, remote.url())).isEqualTo(board);
    final String first = run(logs, "rev-parse", "HEAD").require("Read initial logs");
    Files.createDirectories(logs.resolve(check).getParent());
    Files.writeString(logs.resolve(check), "Local verification");
    assertThat(history.checkpoint(data, remote.url())).isEqualTo(board);
    final String tip = run(logs, "rev-parse", "canai-logs").require("Read log tip");
    assertThat(tip).isNotEqualTo(first);
    assertThat(run(logs, "show", tip + ":" + task).output()).isEqualTo("Private task");
    assertThat(run(logs, "show", tip + ":" + check).output()).isEqualTo("Local verification");
    assertThat(run(logs, "remote").require("List remotes")).isEmpty();
    assertThat(history.synchronize(data, remote, board)).isEmpty();
    assertThat(run(source, "branch", "--format=%(refname:short)").output())
        .isEqualTo("canai-board");
    assertThat(run(source, "cat-file", "-e", tip).ok()).isFalse();
    assertThat(run(source, "ls-tree", "-r", "canai-board").output()).isEmpty();
    run(logs, "remote", "add", "origin", remote.url()).require("Simulate unsafe setup");
    assertThatThrownBy(() -> history.checkpoint(data, remote.url()))
        .isInstanceOf(GitCheckoutException.class).hasMessageContaining("no remotes");
  }

  @Test
  void dreamsUsePinnedArchiveChangesAndSourceBlobs(@TempDir Path root) throws IOException {
    run(root, "init", "-b", "test").require("Initialize");
    final GitDreamEvidence evidence = new GitDreamEvidence();
    final String first = ".canai/tickets_done/2026-12/CA-261218-ABC234";
    final String next = ".canai/tickets_done/2026-12/CA-261219-ABC235";
    Files.createDirectories(root.resolve(first));
    Files.writeString(root.resolve(first).resolve("ticket.yml"), "first");
    final Path response = Files.createDirectories(root.resolve(first)
        .resolve("testableGoals/example/responses/1"));
    Files.writeString(response.resolve("testedGoalText.md"), "The original goal");
    Files.writeString(response.resolve("comment.md"), "The correction");
    Files.writeString(root.resolve("example.md"), "Source");
    Files.createDirectory(root.resolve("nested"));
    for (final String path : List.of("AGENTS.md", "AGENTS.override.md",
        "nested/AGENTS.md", "nested/AGENTS.override.md")) {
      Files.writeString(root.resolve(path), "SENTINEL " + path);
    }
    commit(root);
    final String initial = evidence.head(root);
    assertThat(evidence.before(root, initial, Instant.EPOCH)).isEmpty();
    final Instant committed = Instant.ofEpochSecond(Long.parseLong(
        run(root, "show", "-s", "--format=%ct", initial).require("Read commit time")));
    assertThat(evidence.before(root, initial, committed)).isEmpty();
    assertThat(evidence.before(root, initial, committed.plusSeconds(1))).isEqualTo(initial);
    Files.createDirectories(root.resolve(next));
    Files.writeString(root.resolve(next).resolve("ticket.yml"), "next");
    Files.writeString(root.resolve(next).resolve("feedback.md"), "feedback");
    final Path dream = root.resolve(".canai/tickets_done/2026-12/CA-261219-ABC236");
    final Path health = root.resolve(".canai/tickets_done/2026-12/CA-261219-ABC237");
    Files.createDirectories(health);
    Files.writeString(health.resolve("ticket.yml"), "type: CODE_HEALTH\n");
    Files.createDirectories(dream);
    Files.writeString(dream.resolve("ticket.yml"), "type: \"DREAMING\"\n");
    commit(root);
    assertThat(evidence.changedPaths(root, initial, evidence.head(root)))
        .contains(next + "/ticket.yml").doesNotContain(first + "/ticket.yml");
    assertThat(evidence.archives(root, "", initial)).containsExactly(first);
    assertThat(evidence.archives(root, "", evidence.head(root))).containsExactly(first, next);
    assertThat(evidence.archives(root, initial, evidence.head(root))).containsExactly(next);
    final Path feedback = Files.createDirectory(root.resolve("feedback"));
    evidence.feedback(root, initial, List.of(first), feedback);
    assertThat(feedback.resolve("1.txt")).content().isEqualTo("The correction");
    assertThat(feedback.resolve("2.txt")).content().isEqualTo("The original goal");
    assertThat(feedback.resolve("3.txt")).content().isEqualTo("first");
    assertThat(evidence.file(root, initial, "example.md")).isTrue();
    assertThat(evidence.file(root, initial, "missing")).isFalse();
    assertThat(evidence.file(root, initial, "nested/AGENTS.override.md")).isFalse();
    assertThat(evidence.tree(root, initial)).extracting(DreamFile::path)
        .containsExactly("example.md");
    Files.writeString(root.resolve("example.md"), "Drift");
    final Path snapshot = Files.createDirectory(root.resolve("snapshot"));
    evidence.reference(root, initial, snapshot);
    assertThat(snapshot.resolve("index.tsv")).content().isEqualTo("1.txt = example.md\n");
    assertThat(snapshot.resolve("1.txt")).content().isEqualTo("Source");
    assertThat(snapshot).isDirectoryContaining("glob:**1.txt")
        .isDirectoryNotContaining("glob:**AGENTS*");
  }

  private static void commit(Path root) {
    run(root, "add", ".").require("Stage");
    run(root, "-c", "user.name=Fixture", "-c", "user.email=test@localhost", "commit", "-m",
        "evidence").require("Commit");
  }

  @Test
  void syncsBoardOnlyAndRejectsDivergentWriters(@TempDir Path root) throws IOException {
    final Path source = Files.createDirectory(root.resolve("source"));
    run(source, "init", "-b", "test").require("Initialize");
    final GitRemote remote = new GitRemote(source.toString(), Optional.empty(), Optional.empty());
    final Path first = root.resolve("first");
    final Path second = root.resolve("second");
    new GitBoardCheckout(first).create(source, remote, ProgressReporter.NONE);
    final BoardHistory history = new GitBoardHistory();
    final String file = ".canai/tickets/CA-261218-H2YSXB/description.md";
    final Path record = first.resolve(file);
    Files.createDirectories(record.getParent());
    Files.writeString(record, "first");
    final String batch = ".canai/promotion-batches/completed.txt";
    Files.createDirectories(first.resolve(batch).getParent());
    Files.writeString(first.resolve(batch), "receipt");
    final String release = ".canai/active-release.yml";
    Files.writeString(first.resolve(release), "candidate");
    Files.createDirectories(first.resolve(".canai/.ticket-leases"));
    Files.writeString(first.resolve(".canai/.ticket-leases/secret.yml"), "private");
    Files.createDirectories(first.resolve(".canai/investigations"));
    Files.writeString(first.resolve(".canai/investigations/message.md"), "private");
    final String initial = history.checkpoint(first, remote.url());
    assertThat(history.checkpoint(first, remote.url())).isEqualTo(initial);
    assertThat(history.synchronize(first, remote, initial)).isEmpty();
    new GitBoardCheckout(second).create(source, remote, ProgressReporter.NONE);
    assertThat(second.resolve(file)).hasContent("first");
    assertThat(second.resolve(batch)).hasContent("receipt");
    assertThat(second.resolve(release)).hasContent("candidate");
    assertThat(second.resolve(".canai/investigations")).doesNotExist();
    assertThat(second.resolve(".canai/.ticket-leases")).doesNotExist();
    Files.writeString(record, "changed");
    Files.delete(first.resolve(batch));
    Files.delete(first.resolve(batch).getParent());
    Files.delete(first.resolve(release));
    final String next = history.checkpoint(first, remote.url());
    assertThat(history.synchronize(first, remote, next)).isEmpty();
    assertThat(history.synchronize(second, remote, initial)).contains(next);
    history.advance(second, initial, next);
    assertThat(second.resolve(file)).hasContent("changed");
    assertThat(second.resolve(batch)).doesNotExist();
    assertThat(second.resolve(release)).doesNotExist();
    Files.writeString(record, "left");
    Files.writeString(second.resolve(file), "right");
    final String left = history.checkpoint(first, remote.url());
    final String right = history.checkpoint(second, remote.url());
    history.synchronize(first, remote, left);
    assertThatThrownBy(() -> history.synchronize(second, remote, right))
        .isInstanceOf(GitCheckoutException.class).hasMessageContaining("diverged");
    assertThat(second.resolve(file)).hasContent("right");
    assertThat(run(source, "symbolic-ref", "HEAD").output()).isEqualTo("refs/heads/test");
    Files.createDirectories(second.resolve(".canai/.ticket-work/pending"));
    assertThatThrownBy(() -> history.checkpoint(second, remote.url()))
        .isInstanceOf(IOException.class).hasMessageContaining("Waiting");
  }
}
