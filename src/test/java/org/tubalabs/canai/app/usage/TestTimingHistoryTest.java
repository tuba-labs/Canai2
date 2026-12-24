package org.tubalabs.canai.app.usage;

import static org.assertj.core.api.Assertions.assertThat;

import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.tubalabs.canai.app.runtime.CanaiRuntimeDirectory;
import org.tubalabs.canai.app.usage.tests.TestRanking.Row;
import org.tubalabs.canai.app.usage.tests.TestTimingSession;
import org.tubalabs.canai.app.usage.tests.TestTimingSession.Batch;
import org.tubalabs.canai.integration.ai.RunUsage;

class TestTimingHistoryTest {
  @TempDir
  Path root;

  private UsageHistory restart() {
    final UsageHistory history = new UsageHistory(new CanaiRuntimeDirectory("", root.toString()));
    history.start();
    return history;
  }

  private UsageDbo attempt(String category, long start) {
    return UsageDbo.builder().id(UUID.randomUUID()).start(start)
        .kind(UsageDbo.Kind.ATTEMPT).ticket("ticket").elapsed(12000L).resource(250L)
        .dimensions(new Dimensions(List.of(category, "All cases"), "fixture", "demo", "HIGH",
            "IMPLEMENTATION")).usage(RunUsage.EMPTY).build();
  }

  private static Map<String, Object> measured(String suite, int seconds) {
    return Map.of("suite", suite, "test", "loads", "seconds", seconds, "outcome", "passed");
  }

  private void save(String board, String category, long at, int... seconds) throws Exception {
    saveTest(board, category, "store.Cache", at, seconds);
  }

  private void saveTest(String board, String category, String suite, long at, int... seconds)
      throws Exception {
    final UsageDbo attempt = attempt(category, at - 100);
    final Path folder = Files.createDirectories(root.resolve("board-usage").resolve(board));
    final TestTimingSession session = new TestTimingSession(attempt.id(), root,
        Clock.fixed(Instant.ofEpochMilli(at), ZoneOffset.UTC));
    for (int run = 1; run <= seconds.length; run++) {
      session.report(folder, run, "begin", null);
      final Batch batch = new Batch(1, false, List.of(measured(suite, seconds[run - 1])));
      session.report(folder, run, "cases", batch);
      session.report(folder, run, "cases", batch);
    }
    final UsageDbo completed = attempt.toBuilder().end(at + 100).build();
    final UsageHistory history = restart();
    history.record(board, completed);
    history.record(board, completed);
  }

  @Test
  void countsRerunsAcrossRestartAndAppliesAttemptFiltersAcrossPeriodBoundaries() throws Exception {
    final long boundary = 86_400_000;
    save("one", "Web", boundary - 1, 2, 6);
    save("two", "Web", boundary - 1, 90);
    final UsageHistory history = restart();
    final long from = boundary - 60000;
    final long to = boundary + 60000;
    final Row first = new Row("store.Cache#loads", 2, 4000, 6000, 8000);
    assertThat(history.report("one", from, to, Map.of()).tests.rows()).containsExactly(first);
    save("one", "Api", boundary, 6);
    final UsageHistory after = restart();
    final Row combined = new Row("store.Cache#loads", 3, 14000.0 / 3, 6000, 14000);
    assertThat(after.report("one", from, boundary, Map.of()).tests.rows())
        .containsExactly(combined);
    assertThat(after.report("one", from, boundary, Map.of()).choices.get("Category"))
        .contains("Web");
    assertThat(after.report("one", from, to, Map.of("Category", "Web", "Effort", "HIGH",
        "Model", "demo", "Work type", "IMPLEMENTATION", "Harness", "fixture")).tests.rows())
        .containsExactly(first);
    assertThat(after.report("one", boundary, to, Map.of()).tests.rows())
        .containsExactly(combined);
    assertThat(after.report("one", from, to, Map.of("Category", "All cases")).tests.rows())
        .containsExactly(combined);
    assertThat(after.report("two", from, to, Map.of()).tests.rows().getFirst().runs()).isOne();
    assertThat(after.report("one", from, to, Map.of("Harness", "other")).tests.rows()).isEmpty();
  }

  @Test
  void ranksEachTestByItsLatestFiveEvenMonthsAfterActivity() throws Exception {
    final long day = 86_400_000L;
    final Path source = Files.writeString(root.resolve("Search.java"), "class Search {}");
    saveTest("one", "Web", "Search", day, 3);
    Files.writeString(source, "class Search { int revision; }");
    saveTest("one", "Web", "Search", day + 1000, 5);
    save("one", "Web", day * 3, 3, 4, 5);
    save("one", "Web", day * 2, 60, 1, 2);
    save("two", "Web", day * 4, 90, 90, 90, 90, 90);

    final UsageHistory history = restart();
    final UsageReport active = history.report("one", 0, day * 5, Map.of());
    final UsageReport quiet = history.report("one", day * 120, day * 120 + 900_000, Map.of());
    assertThat(active.totals.attempts).isEqualTo(4);
    assertThat(active.tests.rows()).containsExactly(
        new Row("Search#loads", 2, 4000, 5000, 8000),
        new Row("store.Cache#loads", 5, 3000, 5000, 15000));
    assertThat(quiet.totals.attempts).isZero();
    assertThat(quiet.groups).isEmpty();
    assertThat(quiet.tests.rows()).isEqualTo(active.tests.rows());
    assertThat(quiet.choices.get("Category")).contains("Web");
  }

  @Test
  void limitsMeasurementsAfterFilteringAndPreservesOlderMatches() throws Exception {
    save("one", "Web", 1000, 60, 1, 2, 3, 4, 5);
    save("one", "Api", 2000, 9, 9, 9, 9, 9);
    final UsageHistory history = restart();
    assertThat(history.report("one", 0, 3000, Map.of()).tests.rows())
        .containsExactly(new Row("store.Cache#loads", 5, 9000, 9000, 45000));
    assertThat(history.report("one", 0, 3000, Map.of("Category", "Web")).tests.rows())
        .containsExactly(new Row("store.Cache#loads", 5, 3000, 5000, 15000));
  }

  @Test
  void missingOrCorruptCaseDataCannotChangeRuntimeOrCreateAPrivateRanking() throws Exception {
    final UsageHistory history = restart();
    final UsageDbo attempt = attempt("Web", System.currentTimeMillis());
    final Path folder = Files.createDirectories(root.resolve("board-usage/one"));
    final TestTimingSession session = new TestTimingSession(attempt.id(), root);
    session.report(folder, 1, "begin", null);
    final Batch first = new Batch(1, true, List.of(measured("Web", 0)));
    session.report(folder, 1, "cases", first);
    session.report(folder, 1, "cases", first);
    session.report(folder, 1, "cases", new Batch(2, false, List.of(measured("Api", 5))));
    final UsageDbo completed = attempt.toBuilder().end(System.currentTimeMillis()).build();
    history.record("one", completed);
    final long from = completed.start();
    final long to = completed.end() + 1;
    history.record("private", completed.toBuilder().ticket(null)
        .dimensions(Dimensions.independent("Private work")).build());
    assertThat(history.report("private", from, to, Map.of()).tests.rows()).isEmpty();
    assertThat(history.report("private", from, to, Map.of()).tests.partial).isFalse();
    assertThat(history.report("one", from, to, Map.of()).tests.rows()).containsExactly(
        new Row("Api#loads", 1, 5000, 5000, 5000), new Row("Web#loads", 1, 0, 0, 0));
    final Path data = folder.resolve("tests").resolve(attempt.id().toString());
    Files.writeString(data.resolve("1-cases.json"), "damaged");
    history.record("one", completed.toBuilder().id(UUID.randomUUID()).build());
    final UsageReport report = restart().report("one", from, to, Map.of());
    assertThat(report.tests.rows()).isEmpty();
    assertThat(report.tests.partial).isTrue();
    assertThat(report.incomplete).isFalse();
    assertThat(report.totals.elapsed).isEqualTo(24000);
    assertThat(report.totals.resource).isEqualTo(500);
    assertThat(report.totals.failed).isZero();
  }
}
