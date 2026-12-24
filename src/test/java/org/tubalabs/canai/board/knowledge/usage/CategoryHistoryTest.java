package org.tubalabs.canai.board.knowledge.usage;

import static java.nio.charset.StandardCharsets.UTF_8;
import static org.assertj.core.api.Assertions.assertThat;
import static org.tubalabs.canai.board.knowledge.usage.UsageFiles.JSON;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.tubalabs.canai.board.knowledge.KnowledgeSnapshot;
import org.tubalabs.canai.board.knowledge.KnowledgeVersion;
import org.tubalabs.canai.board.knowledge.LessonDbo;
import org.tubalabs.canai.board.memories.LessonService;
import org.tubalabs.canai.board.memories.MemoryDbo;
import org.tubalabs.canai.board.memories.MemoryService;
import org.tubalabs.canai.board.ticket.TicketId;
import org.tubalabs.canai.board.ticket.prompts.TicketPromptRequestDbo;
import org.tubalabs.canai.board.ticket.prompts.TicketPromptResponseDbo;
import org.tubalabs.canai.integration.ai.EngineChoice;
import org.tubalabs.canai.integration.ai.prompts.PromptType;
import org.tubalabs.canai.tools.CanaiDirectory;
import org.tubalabs.canai.tools.RepositoryFiles;

class CategoryHistoryTest {
  private static final TicketId TICKET = new TicketId("CA-261224-ABC234");
  private static final OffsetDateTime AT = OffsetDateTime.parse("2026-12-24T08:00+02:00");
  private static final EngineChoice ENGINE = new EngineChoice("測試", null, null);
  @TempDir
  Path board;
  private Path root;
  private MemoryDbo product;
  private LessonDbo lesson;
  private KnowledgeVersion pin;
  private UUID owner;
  private KnowledgeStatistics statistics;

  @BeforeEach
  void open() throws IOException {
    root = board.resolve(CanaiDirectory.NAME).resolve("knowledge/.usage");
    final MemoryService catalog = MemoryService.products(board);
    product = catalog.createProduct("Filters", List.of("UI"), "Keep filters");
    lesson = new LessonService(board, catalog).create("Clock", "Use a clock", List.of("UI"),
        Optional.empty());
    catalog.createCategory("Other");
    pin = catalog.current();
    owner = pin.aliases().primary("UI").orElseThrow();
    statistics = new KnowledgeStatistics(board);
  }

  @Test
  void sharesOneFileAcrossKindsAndHandlesAmbiguousAndUnassignedEntriesOnce() throws IOException {
    final Set<UUID> both = Set.of(product.entryId(), lesson.entryId());
    statistics.observe(pin, both, request(pin), Optional.empty());
    final UUID other = pin.aliases().primary("Other").orElseThrow();
    final UUID selected = owner.compareTo(other) < 0 ? owner : other;
    for (final List<String> names : List.of(List.of("UI", "Other"), List.of("Other", "UI"))) {
      final MemoryDbo multiple = product.toBuilder().category(names).build();
      final LessonDbo none = lesson.toBuilder().categories(List.of()).build();
      final KnowledgeSnapshot snapshot = new KnowledgeSnapshot(Map.of(product.entryId(), multiple),
          Map.of(lesson.entryId(), none));
      final KnowledgeVersion old = KnowledgeVersion.capture(board, snapshot, pin.categories(),
          Map.of(), pin.aliases());
      final TicketPromptRequestDbo request = request(old);
      statistics.observe(old, both, request, Optional.empty());
      statistics.observe(old, both, request, Optional.empty());
    }
    final UUID unassigned = UUID.nameUUIDFromBytes("usage:unassigned".getBytes(UTF_8));
    assertThat(Files.readAllLines(part(unassigned, 1))).hasSize(2);
    assertThat(Files.readAllLines(part(selected, 1))).hasSize(selected.equals(owner) ? 4 : 2);
    assertThat(Files.readString(part(owner, 1))).contains(product.entryId().toString(),
        lesson.entryId().toString());
    assertThat(statistics.compare(EntryVersionDbo.product(product)).getFirst().supplied())
        .isEqualTo(3);
    assertThat(statistics.compare(EntryVersionDbo.lesson(lesson)).getFirst().supplied())
        .isEqualTo(3);
    assertThat(new LegacyObservations(new RepositoryFiles(board), root).all()).isEmpty();
  }

  @Test
  void completesAndReplaysConcurrentExchangesAcrossSeparateStores() throws Exception {
    final List<Callable<Void>> jobs = new ArrayList<>();
    final int count = 6;
    final CyclicBarrier start = new CyclicBarrier(2 * count);
    for (int i = 0; i < count; i++) {
      final TicketPromptRequestDbo request = request(pin);
      final TicketPromptResponseDbo done = new TicketPromptResponseDbo(TICKET, request.id(), true,
          "{\"usedKnowledge\":[\"" + product.entryId() + "\"]}", AT.plusSeconds(5),
          Optional.empty(), Optional.empty(), Optional.empty());
      for (final boolean complete : List.of(true, false)) {
        jobs.add(() -> {
          final KnowledgeStatistics writer = new KnowledgeStatistics(board);
          start.await();
          writer.observe(pin, Set.of(product.entryId()), request,
              complete ? Optional.of(done) : Optional.empty());
          return null;
        });
      }
    }
    try (final ExecutorService pool = Executors.newVirtualThreadPerTaskExecutor()) {
      for (final Future<Void> task : pool.invokeAll(jobs)) {
        task.get();
      }
    }
    final VersionStatistics result = statistics.compare(EntryVersionDbo.product(product))
        .getFirst();
    assertThat(result.used()).isEqualTo(count);
    assertThat(result.history()).extracting(ObservationDbo::exchange)
        .hasSize(count).doesNotHaveDuplicates();
    assertThat(Files.readAllLines(part(owner, 1))).hasSize(count);
  }

  @Test
  void finishesInterruptedMultiCategoryWriteBeforeCheckpoint() throws IOException {
    final UUID other = pin.aliases().primary("Other").orElseThrow();
    final ObservationDbo row = row(UUID.randomUUID(), true);
    final ObservationDbo second = new ObservationDbo(lesson.entryId(),
        EntryVersionDbo.lesson(lesson).version(), TICKET, row.exchange(), row.workflow(), ENGINE,
        AT, row.completed(), row.result());
    final ObservationBatchDbo batch = new ObservationBatchDbo(
        Map.of(owner, List.of(row), other, List.of(second)));
    final RepositoryFiles files = new RepositoryFiles(board);
    new CategoryHistory(files, root).apply(new ObservationBatchDbo(Map.of(owner, List.of(row))));
    final Path pending = root.resolve(".tmp/pending.json");
    files.prepareIgnoredDirectory(pending.getParent());
    files.writeText(pending, JSON.writeValueAsString(batch));
    KnowledgeStatistics.checkpoint(board, () -> {
      assertThat(pending).doesNotExist();
      assertThat(Files.readAllLines(part(owner, 1))).hasSize(1);
      assertThat(Files.readAllLines(part(other, 1))).hasSize(1);
      return null;
    });
    assertThat(statistics.compare(EntryVersionDbo.lesson(lesson)).getFirst().history())
        .containsExactly(second);
  }

  @Test
  void rollsByUtf8BytesAndCompletesAPendingRowInAnOlderPart() throws IOException {
    final ObservationDbo first = row(UUID.randomUUID(), false);
    final ObservationDbo second = row(UUID.randomUUID(), true);
    final ObservationDbo third = row(UUID.randomUUID(), true);
    final long limit = 4096 + JSON.writeValueAsBytes(second).length + 1;
    final CategoryHistory parts = new CategoryHistory(new RepositoryFiles(board),
        root.resolve("categories"), limit);
    parts.apply(new ObservationBatchDbo(Map.of(owner, List.of(first, second, third))));
    assertThat(Files.readAllLines(part(owner, 1))).hasSize(2);
    assertThat(Files.readAllLines(part(owner, 2))).hasSize(1);
    final ObservationDbo done = row(first.exchange(), true);
    final ObservationBatchDbo update = new ObservationBatchDbo(Map.of(owner, List.of(done, third)));
    parts.apply(update);
    parts.apply(update);
    final List<ObservationDbo> stored = new ArrayList<>();
    parts.read(stored::add);
    assertThat(stored).containsExactly(done, second, third);
    assertThat(Files.size(part(owner, 1))).isLessThanOrEqualTo(limit);
    assertThat(Files.size(part(owner, 2))).isLessThanOrEqualTo(limit);
    final CategoryHistory smaller = new CategoryHistory(new RepositoryFiles(board),
        root.resolve("smaller"), limit - 1);
    smaller.apply(new ObservationBatchDbo(Map.of(owner, List.of(first, second))));
    assertThat(Files.readAllLines(root.resolve("smaller/" + owner + ".00000002.jsonl")))
        .containsExactly(JSON.writeValueAsString(second));
  }

  private Path part(UUID id, int number) {
    return root.resolve("categories").resolve(id + ".0000000" + number + ".jsonl");
  }

  private ObservationDbo row(UUID exchange, boolean complete) {
    return new ObservationDbo(product.entryId(), EntryVersionDbo.product(product).version(),
        TICKET, exchange, PromptType.DESIGN, ENGINE, AT,
        complete ? Optional.of(AT.plusSeconds(1)) : Optional.empty(),
        complete ? ObservationDbo.Result.USED : ObservationDbo.Result.UNKNOWN);
  }

  private static TicketPromptRequestDbo request(KnowledgeVersion version) {
    return new TicketPromptRequestDbo(TICKET, UUID.randomUUID(), PromptType.DESIGN, "Prompt",
        ENGINE, AT, Optional.of(version.revision()));
  }
}
