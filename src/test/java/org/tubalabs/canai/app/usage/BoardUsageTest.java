package org.tubalabs.canai.app.usage;

import static org.assertj.core.api.Assertions.assertThat;
import static org.tubalabs.canai.app.usage.UsageSlices.HOUR;

import java.io.IOException;
import java.math.BigDecimal;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.nio.file.StandardOpenOption;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.OptionalLong;
import java.util.TreeMap;
import java.util.UUID;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.stream.IntStream;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.tubalabs.canai.app.usage.UsageDbo.Kind;
import org.tubalabs.canai.integration.ai.RunCounters;
import org.tubalabs.canai.integration.ai.RunUsage;
import org.tubalabs.canai.integration.ai.RunUsage.Sample;
import org.tubalabs.canai.integration.ai.TokenCost;
import org.tubalabs.canai.integration.ai.TokenUsage;

class BoardUsageTest {
  private static final long DAY = HOUR * 24;
  private static final Dimensions DESIGN = new Dimensions(List.of("UI", "Tests"), "fixture",
      "demo", "HIGH", "DESIGN");
  private static final LocalDate FIRST = LocalDate.ofEpochDay(0);
  @TempDir
  Path root;

  private static TokenUsage tokens(long count) {
    return new TokenUsage(count, OptionalLong.of(count / 2), count);
  }

  private static UsageDbo attempt(long at) {
    return UsageDbo.builder().id(UUID.randomUUID()).start(at).end(at).kind(Kind.ATTEMPT)
        .dimensions(DESIGN).elapsed(700L).resource(200L)
        .usage(new RunUsage(List.of(new Sample(at, tokens(10))), Map.of("Shell", 2L),
            Map.of(), Map.of("fixture", 1L), 1)).build();
  }

  @Test
  void lateCacheSplitPricesOnlyTheConfirmedRunTotal() throws IOException {
    final RunCounters counters = new RunCounters();
    counters.sample(10, new TokenUsage(100, OptionalLong.empty(), 10));
    final TokenUsage total = new TokenUsage(150, OptionalLong.of(80), 20);
    counters.sample(20, total);
    final AttemptUsage settled = AttemptUsage.finish(counters.snapshot(), 30, Optional.of(total));
    assertThat(settled.incremental()).isFalse();
    assertThat(settled.measured().samples()).containsExactly(new Sample(30, total));
    final BoardUsage usage = new BoardUsage(root);
    usage.record(attempt(30).toBuilder().usage(settled.measured())
        .rates(TokenCost.perMillion(BigDecimal.TWO, BigDecimal.ONE, BigDecimal.TEN)).build());
    final UsageTotals report = new BoardUsage(root).report(0, HOUR, Map.of()).totals;
    assertThat(report.input).isEqualTo(150);
    assertThat(report.cached).isEqualTo(80);
    assertThat(report.output).isEqualTo(20);
    assertThat(report.usd).isEqualByComparingTo("0.000420");
    assertThat(AttemptUsage.finish(counters.snapshot(), 30, Optional.of(tokens(9)))
        .measured().samples()).isEmpty();
  }

  @Test
  void contradictoryCompletionKeepsOnlyConfirmedInputAndOutput() {
    final RunCounters counters = new RunCounters();
    counters.sample(10, new TokenUsage(100, OptionalLong.of(80), 10));
    counters.sample(20, new TokenUsage(120, OptionalLong.empty(), 15));
    final Sample unknown = new Sample(30, new TokenUsage(150, OptionalLong.empty(), 20));
    for (final long cached : List.of(60L, 140L)) {
      final TokenUsage total = new TokenUsage(150, OptionalLong.of(cached), 20);
      assertThat(AttemptUsage.finish(counters.snapshot(), 30, Optional.of(total))
          .measured().samples()).containsExactly(unknown);
    }
  }

  @Test
  void incrementalUsageAndCompletionReconcileAcrossMidnightAndPartialHours() throws IOException {
    final BoardUsage usage = new BoardUsage(root);
    final RunCounters counters = new RunCounters();
    counters.sample(DAY - 100, tokens(4));
    counters.sample(DAY - 1, tokens(4));
    counters.sample(DAY + 100, tokens(8));
    final AttemptUsage live = AttemptUsage.finish(counters.snapshot(), DAY + 200,
        Optional.of(tokens(10)));
    assertThat(live.incremental()).isTrue();
    usage.record(attempt(DAY - 200).toBuilder().usage(live.measured())
        .incremental(live.incremental()).end(DAY + 200).build());
    usage.record(attempt(DAY + HOUR));
    final BoardUsage restart = new BoardUsage(root);
    final UsageReport report = restart.report(0, DAY * 2, Map.of());
    assertThat(report.trend).containsExactlyEntriesOf(new TreeMap<>(Map.of(
        DAY - HOUR, 8L, DAY, 12L, DAY + HOUR, 20L)));
    assertThat(report.totals.input + report.totals.output).isEqualTo(40);
    assertThat(report.totals.completionOnly).isOne();
    assertThat(restart.report(DAY, DAY + 200, Map.of()).totals.input).isEqualTo(4);
    assertThat(restart.report(DAY, DAY + HOUR, Map.of()).totals.attempts).isOne();
    assertThat(restart.details(DAY, DAY + HOUR, Map.of())).hasSize(1);
    assertThat(restart.report(DAY - 100, DAY, Map.of()).totals.attempts).isZero();
  }

  @Test
  void dreamingCombinesHourlyCostsByAttemptAndRespectsTheSelection() throws IOException {
    final BoardUsage usage = new BoardUsage(root);
    final Dimensions dream = new Dimensions(List.of("UI", "Tests"), "fixture", "demo",
        "HIGH", "DREAMING");
    final UsageDbo run = attempt(DAY - 200).toBuilder().dimensions(dream).end(DAY + 200)
        .rates(TokenCost.perMillion(BigDecimal.TWO, BigDecimal.ONE, BigDecimal.TWO))
        .usage(new RunUsage(List.of(new Sample(DAY - 100, tokens(4)),
            new Sample(DAY + 100, tokens(10))), Map.of(), Map.of(), Map.of(), 0)).build();
    usage.record(run);
    usage.record(run);
    usage.record(attempt(DAY + 300).toBuilder().dimensions(dream).failed(true).build());
    usage.record(attempt(DAY + 400));
    usage.record(UsageDbo.builder().id(UUID.randomUUID()).dimensions(dream)
        .ticket("A").start(DAY + 500).end(DAY + 600).kind(Kind.WORKER).build());
    final UsageReport report = usage.report(0, DAY * 2, Map.of("Category", "UI"));
    assertThat(report.dreaming()).extracting(DreamUsage::start)
        .containsExactly(DAY + 300, DAY - 200);
    assertThat(report.dreaming().getFirst().failed()).isTrue();
    assertThat(report.dreaming().getFirst().priced()).isZero();
    final DreamUsage priced = report.dreaming().getLast();
    assertThat(priced.end()).isEqualTo(DAY + 200);
    assertThat(priced.usd()).isEqualByComparingTo("0.000049");
    assertThat(priced.usd()).isEqualByComparingTo(report.groups.get("Work type")
        .get("DREAMING").usd);

    final BoardUsage restart = new BoardUsage(root);
    assertThat(restart.report(0, DAY * 2, Map.of()).dreaming()).isEqualTo(report.dreaming());
    assertThat(restart.day(FIRST).parsed()).isZero();
    assertThat(restart.report(0, DAY * 2, Map.of("Work type", "DESIGN")).dreaming()).isEmpty();
    final UsageReport clipped = restart.report(DAY, DAY + 300, Map.of());
    assertThat(clipped.dreaming()).hasSize(1);
    assertThat(clipped.dreaming().getFirst().usd()).isEqualByComparingTo("0.000035");
    assertThat(clipped.dreaming().getFirst().start()).isEqualTo(DAY - 200);
  }

  @Test
  void filtersHistoricalRatesAndClippedQueuesWithoutDuplicatingSessions() throws IOException {
    final BoardUsage usage = new BoardUsage(root);
    final UUID session = UUID.randomUUID();
    final BigDecimal one = BigDecimal.ONE;
    final BigDecimal two = BigDecimal.TWO;
    final UsageDbo first = attempt(5).toBuilder().session(session)
        .rates(TokenCost.perMillion(one, one, one)).build();
    usage.record(first);
    usage.record(first);
    usage.record(attempt(DAY + 5).toBuilder().session(session).failed(true)
        .rates(TokenCost.perMillion(two, two, two)).build());
    usage.record(attempt(6).toBuilder().dimensions(Dimensions.independent("Other")).build());
    queue(usage, "A", 0, 104, Kind.WORKER);
    queue(usage, "A", DAY - 100, DAY + 100, Kind.WORKER);
    queue(usage, "B", DAY + 100, DAY + 500, Kind.WORKER);
    queue(usage, "A", DAY + 110, DAY + 160, Kind.MERGE);
    final Map<String, String> filters = Map.of("Category", "Tests", "Harness", "fixture",
        "Model", "demo", "Effort", "HIGH", "Work type", "DESIGN");
    final UsageReport report = usage.report(4, DAY + 400, filters);
    final UsageTotals total = report.totals;
    assertThat(total.attempts).isEqualTo(2);
    assertThat(total.failed).isOne();
    assertThat(total.sessions).containsExactly(session);
    assertThat(total.usd).isEqualByComparingTo("0.000060");
    assertThat(total.worker).containsExactlyInAnyOrderEntriesOf(Map.of("A", 300L, "B", 300L));
    assertThat(total.merge).isEqualTo(50);
    assertThat(total.elapsed).isEqualTo(1400);
    assertThat(total.resource).isEqualTo(400);
    assertThat(total.tools).containsEntry("Shell", 4L);
    assertThat(total.skills).containsEntry("fixture", 2L);
    assertThat(report.groups.get("Category")).containsOnlyKeys("UI", "Tests");
    assertThat(report.groups.get("Category").get("UI").attempts).isEqualTo(2);
    assertThat(usage.report(0, DAY * 2, Map.of()).totals.attempts).isEqualTo(3);
  }

  private static void queue(BoardUsage usage, String id, long start, long end, Kind kind)
      throws IOException {
    final UsageDbo event = UsageDbo.builder().id(UUID.randomUUID()).dimensions(DESIGN)
        .ticket(id).start(start).kind(kind).build();
    usage.transition(event);
    usage.transition(event.toBuilder().start(end).kind(null).build());
  }

  @Test
  void checkpointReusesOffsetsAndRecoversCorruptReplacedAndTruncatedHistory() throws IOException {
    final BoardUsage usage = new BoardUsage(root);
    final UsageLog file = usage.day(FIRST);
    usage.record(attempt(0));
    usage.record(attempt(HOUR));
    assertThat(usage.report(0, DAY, Map.of()).totals.attempts).isEqualTo(2);
    assertThat(file.parsed()).isEqualTo(2);
    usage.record(attempt(2 * HOUR));
    assertThat(usage.report(0, DAY, Map.of()).totals.attempts).isEqualTo(3);
    assertThat(file.parsed()).isEqualTo(3);
    assertThat(usage.report(1, HOUR * 2, Map.of()).totals.attempts).isOne();
    assertThat(file.parsed()).isEqualTo(4);
    Files.writeString(file.summary, "{");
    assertThat(file.load().totals().attempts).isEqualTo(3);
    Files.writeString(file.summary, Files.readString(file.summary).replace(
        "\"version\":" + UsageSummaryDbo.VERSION, "\"version\":1"));
    assertThat(file.load().totals().attempts).isEqualTo(3);
    assertThat(file.parsed()).isEqualTo(10);
    Files.writeString(file.log, Files.readAllLines(file.log).getFirst() + "\n");
    assertThat(file.load().totals().attempts).isOne();
    final Path replacement = root.resolve("replacement");
    Files.writeString(replacement, UsageFiles.JSON.writeValueAsString(attempt(2)) + "\n");
    Files.move(replacement, file.log, StandardCopyOption.REPLACE_EXISTING);
    assertThat(file.load().totals().attempts).isOne();
    assertThat(file.parsed()).isEqualTo(12);
    Files.writeString(file.log, UsageFiles.JSON.writeValueAsString(attempt(6)) + "\n",
        StandardOpenOption.APPEND);
    final UsageLog reopened = new BoardUsage(root).day(FIRST);
    assertThat(reopened.load().totals().attempts).isEqualTo(2);
    assertThat(reopened.parsed()).isOne();
    Files.writeString(file.log, "{", StandardOpenOption.APPEND);
    usage.record(attempt(3));
    final UsageReport partial = usage.report(0, DAY, Map.of());
    assertThat(partial.totals.attempts).isEqualTo(3);
    assertThat(partial.incomplete).isTrue();
  }

  @Test
  void unfinishedQueueReceiptIsIdempotentAndHumanTimeIsExcluded() throws IOException {
    final BoardUsage board = new BoardUsage(root);
    final UsageDbo queued = UsageDbo.builder().id(UUID.randomUUID()).start(10).end(10)
        .kind(Kind.WORKER).dimensions(DESIGN).ticket("A").build();
    board.transition(queued);
    assertThat(board.report(20, 50, Map.of()).totals.worker).containsEntry("A", 30L);
    final UsageDbo closed = queued.toBuilder().end(60).build();
    UsageFiles.save(root.resolve("queues.json"), Map.of("tickets", Map.of(), "closing", closed));
    board.record(closed);
    final BoardUsage restarted = new BoardUsage(root);
    assertThat(restarted.report(0, DAY, Map.of()).totals.worker).containsEntry("A", 50L);
    assertThat(Files.readAllLines(restarted.day(FIRST).log)).hasSize(1);
    queue(restarted, "A", 900, 950, Kind.WORKER);
    assertThat(restarted.report(0, DAY, Map.of()).totals.worker).containsEntry("A", 100L);
  }

  @Test
  void concurrentAppendAndRestartNeverRepeatAnAttempt() throws Exception {
    final BoardUsage usage = new BoardUsage(root);
    final UsageDbo item = attempt(0);
    try (final ExecutorService pool = Executors.newFixedThreadPool(5)) {
      final List<Future<Long>> writes = IntStream.range(0, 30).mapToObj(i -> pool.submit(() -> {
        usage.record(i % 2 == 0 ? item : attempt(i));
        return usage.report(0, DAY, Map.of()).totals.attempts;
      })).toList();
      for (final Future<Long> write : writes) {
        assertThat(write.get()).isPositive();
      }
    }
    final UsageLog file = usage.day(FIRST);
    Files.writeString(root.resolve("usage-interrupted.tmp"), "{");
    Files.delete(file.summary);
    final BoardUsage restarted = new BoardUsage(root);
    restarted.record(item);
    assertThat(restarted.report(0, DAY, Map.of()).totals.attempts).isEqualTo(16);
    assertThat(Files.readAllLines(file.log)).hasSize(16);
  }
}
