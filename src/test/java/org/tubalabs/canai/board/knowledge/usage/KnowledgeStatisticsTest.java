package org.tubalabs.canai.board.knowledge.usage;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import java.nio.file.Path;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.tubalabs.canai.board.knowledge.KnowledgeVersion;
import org.tubalabs.canai.board.knowledge.LessonDbo;
import org.tubalabs.canai.board.memories.LessonService;
import org.tubalabs.canai.board.memories.MemoryDbo;
import org.tubalabs.canai.board.memories.MemoryService;
import org.tubalabs.canai.board.memories.SummaryReview;
import org.tubalabs.canai.board.memories.SummaryReview.Entry;
import org.tubalabs.canai.board.ticket.TicketId;
import org.tubalabs.canai.board.ticket.prompts.TicketPromptRequestDbo;
import org.tubalabs.canai.board.ticket.prompts.TicketPromptResponseDbo;
import org.tubalabs.canai.integration.ai.EngineChoice;
import org.tubalabs.canai.integration.ai.prompts.PromptType;

class KnowledgeStatisticsTest {
  @TempDir
  Path board;
  private KnowledgeStatistics statistics;
  private KnowledgeVersion pin;
  private MemoryDbo product;
  private LessonDbo lesson;
  private static final OffsetDateTime START = OffsetDateTime.parse("2026-12-20T08:00Z");

  @BeforeEach
  void open() throws IOException {
    final MemoryService catalog = MemoryService.products(board);
    product = catalog.createProduct("Filters", List.of("UI"), "Keep filters");
    lesson = new LessonService(board, catalog).create("Timing", "Use a clock", List.of("UI"),
        Optional.empty());
    pin = catalog.current();
    statistics = new KnowledgeStatistics(board);
  }

  @Test
  void countsValidReportsOnlyAndKeepsDiscoveriesSeparate() throws IOException {
    for (int i = 0; i < 10; i++) {
      final String body = i < 4 ? report(product.entryId())
          : i < 8 ? report(lesson.entryId()) : i == 8 ? "{}" : report(UUID.randomUUID());
      observe(i, PromptType.DESIGN, Set.of(product.entryId()), body);
    }
    for (final PromptType type : PromptType.values()) {
      if (!type.tracksKnowledge()) {
        observe(11, type, Set.of(product.entryId()), report(product.entryId()));
      }
    }
    final VersionStatistics result = new KnowledgeStatistics(board)
        .compare(EntryVersionDbo.product(product)).getFirst();
    assertThat(result.supplied()).isEqualTo(10);
    assertThat(result.reports()).isEqualTo(8);
    assertThat(result.used()).isEqualTo(4);
    assertThat(result.percentage()).contains(50L);
    assertThat(result.lastUse()).contains(START.plusMinutes(3).plusSeconds(5));
    assertThat(result.tickets()).isEqualTo(2);
    assertThat(result.history()).hasSize(10).allSatisfy(item -> {
      assertThat(item.engine().harness()).isEqualTo("actual");
      assertThat(item.version()).isEqualTo(result.text().version());
      assertThat(item.workflow()).isEqualTo(PromptType.DESIGN);
    });
    final VersionStatistics independent = statistics.compare(EntryVersionDbo.lesson(lesson))
        .getFirst();
    assertThat(independent.supplied()).isZero();
    assertThat(independent.discovered()).isEqualTo(4);
    assertThat(independent.percentage()).isEmpty();
  }

  @Test
  void explicitEmptyIsDifferentFromMissing() throws IOException {
    observe(0, PromptType.IMPLEMENTATION, Set.of(product.entryId()), "{}");
    final EntryVersionDbo current = EntryVersionDbo.product(product);
    assertThat(statistics.compare(current).getFirst().percentage()).isEmpty();
    observe(1, PromptType.IMPLEMENTATION_RESUME, Set.of(product.entryId()),
        "{\"usedKnowledge\":[]}");
    final VersionStatistics result = statistics.compare(current).getFirst();
    assertThat(result.percentage()).contains(0L);
    assertThat(result.history()).extracting(ObservationDbo::result)
        .containsExactly(ObservationDbo.Result.OMITTED, ObservationDbo.Result.UNKNOWN);
  }

  @Test
  void applyingSummariesOnlyResetsCurrentUsageForChangedEntries() throws IOException {
    final MemoryService catalog = MemoryService.products(board);
    final LessonService lessons = new LessonService(board, catalog);
    final SummaryReview review = new SummaryReview(catalog, lessons, 10);
    final Set<UUID> both = Set.of(product.entryId(), lesson.entryId());
    statistics.rate(pin.snapshot(), UUID.randomUUID(),
        Map.of(product.entryId(), 4, lesson.entryId(), 3));
    observe(1, PromptType.DESIGN, both, report(lesson.entryId()));
    for (final Entry entry : review.entries()) {
      assertThat(review.apply(entry, entry.summary())).isEqualTo(entry);
    }
    assertThat(lessons.find(lesson.entryId())).contains(lesson);
    assertThat(catalog.current().revision()).isEqualTo(pin.revision());
    for (final Entry entry : review.entries()) {
      review.apply(entry, entry.id().equals(lesson.entryId()) ? "Clock" : "Filter");
    }
    for (final EntryVersionDbo text : List.of(
        EntryVersionDbo.product(catalog.find(product.entryId()).orElseThrow()),
        EntryVersionDbo.lesson(lessons.find(lesson.entryId()).orElseThrow()))) {
      final List<VersionStatistics> versions = statistics.compare(text);
      assertThat(versions).hasSize(2);
      assertThat(versions.getFirst().history()).isEmpty();
      assertThat(versions.getFirst().generality()).isEmpty();
      assertThat(versions.getLast().generality()).isPresent();
      assertThat(versions.getLast().supplied()).isOne();
    }
  }

  @Test
  void comparesBothKindsByContentAndSummaryAlone() throws IOException {
    final Set<UUID> both = Set.of(product.entryId(), lesson.entryId());
    statistics.rate(pin.snapshot(), UUID.randomUUID(),
        Map.of(product.entryId(), 4, lesson.entryId(), 3));
    final MemoryDbo renamed = product.toBuilder().memoryId("renamed.md")
        .category(List.of("Views")).build();
    final LessonDbo moved = lesson.toBuilder().categories(List.of("Views"))
        .revision(UUID.randomUUID()).build();
    observe(1, PromptType.IMPLEMENTATION, both, report(product.entryId()));
    for (final EntryVersionDbo text : List.of(EntryVersionDbo.product(renamed),
        EntryVersionDbo.lesson(moved))) {
      assertThat(statistics.compare(text)).singleElement().satisfies(v -> {
        assertThat(v.generality()).isPresent();
        assertThat(v.supplied()).isOne();
      });
    }
    for (final EntryVersionDbo text : List.of(
        EntryVersionDbo.product(renamed.toBuilder().memorySummary("New summary").build()),
        EntryVersionDbo.product(renamed.toBuilder().memory("New text").build()),
        EntryVersionDbo.lesson(moved.toBuilder().summary("New summary").build()),
        EntryVersionDbo.lesson(moved.toBuilder().content("New text").build()))) {
      final List<VersionStatistics> versions = statistics.compare(text);
      assertThat(versions).hasSize(2);
      assertThat(versions.getFirst().generality()).isEmpty();
      assertThat(versions.getFirst().supplied()).isZero();
      assertThat(versions.getLast().generality()).isPresent();
      assertThat(versions.getLast().supplied()).isOne();
    }
  }

  private static String report(UUID entry) {
    return "{\"usedKnowledge\":[\"" + entry + "\"]}";
  }

  private void observe(int minute, PromptType type, Set<UUID> supplied, String message)
      throws IOException {
    final TicketId ticket = new TicketId(minute == 0 ? "CA-261220-ABC234" : "CA-261220-ABC235");
    final UUID exchange = UUID.randomUUID();
    final TicketPromptRequestDbo request = new TicketPromptRequestDbo(ticket, exchange, type,
        "Prompt", new EngineChoice("fixture", null, null), START.plusMinutes(minute),
        Optional.of(pin.revision()));
    final TicketPromptResponseDbo response = new TicketPromptResponseDbo(ticket, exchange, true,
        message, request.timestamp().plusSeconds(5),
        Optional.of(new EngineChoice("actual", null, null)), Optional.empty(), Optional.empty());
    statistics.observe(pin, supplied, request, Optional.empty());
    if (minute == 0 && type == PromptType.DESIGN) {
      final VersionStatistics pending = statistics.compare(EntryVersionDbo.product(product))
          .getFirst();
      assertThat(pending.supplied()).isOne();
      assertThat(pending.reports()).isZero();
    }
    statistics.observe(pin, supplied, request, Optional.of(response));
    statistics.observe(pin, supplied, request, Optional.empty());
    statistics.observe(pin, supplied, request, Optional.of(response));
  }
}
