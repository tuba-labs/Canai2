package org.tubalabs.canai.app.usage.tests;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.FileTime;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.tubalabs.canai.app.usage.tests.TestRanking.Row;
import org.tubalabs.canai.app.usage.tests.TestTimingSession.Batch;

class TestTimingSessionTest {
  @TempDir
  Path board;
  @TempDir
  Path workspace;
  private final UUID attempt = UUID.randomUUID();

  @Test
  void rejectsStaleMalformedAndExternalDataWithoutLosingValidCases() throws IOException {
    final Path reports = Files.createDirectories(workspace.resolve("target/surefire-reports"));
    final Clock clock = mock(Clock.class);
    when(clock.millis()).thenReturn(100L);
    when(clock.instant()).thenReturn(Instant.ofEpochMilli(100), Instant.ofEpochMilli(200));
    final TestTimingSession session = new TestTimingSession(attempt, workspace, clock);
    final String good = """
        <testsuite name="demo.Search" time="200">
          <testcase name="fast[private]" time="0.000005"/>
          <testcase name="noTime"/>
          <testcase name="invalid" time="NaN"/>
          <testcase name="negative" time="-1"/>
          <testcase name="disabled" time="0"><skipped/></testcase>
          <testcase name="error" time="0"><error>ignore</error></testcase>
        </testsuite>
        """;
    Files.setLastModifiedTime(Files.writeString(reports.resolve("TEST-old.xml"), good),
        FileTime.fromMillis(1));
    assertThat(session.report(board, 1, "surefire", null)).isEqualTo("UNKNOWN_RUN");
    session.report(board, 1, "begin", null);
    final Instant at = Instant.ofEpochMilli(150);
    Files.setLastModifiedTime(Files.writeString(reports.resolve("TEST-good.xml"), good),
        FileTime.from(at));
    Files.setLastModifiedTime(Files.writeString(reports.resolve("TEST-broken.xml"), good + "<"),
        FileTime.from(at));
    Files.setLastModifiedTime(Files.writeString(reports.resolve("TEST-entity.xml"),
        "<!DOCTYPE testsuite [<!ENTITY data SYSTEM 'file:///absent'>]>" + good), FileTime.from(at));
    Files.writeString(reports.resolve("TEST-future.xml"), good);
    assertThat(session.report(board, 1, "surefire", null)).isEqualTo("MEASURED 2 PARTIAL");
    final TestRanking ranking = new TestRanking();
    ranking.read(board, attempt);
    assertThat(ranking.partial).isTrue();
    assertThat(ranking.rows()).containsExactly(new Row("demo.Search#fast", 1, .005, .005, .005),
        new Row("demo.Search#error", 1, 0, 0, 0));
  }

  @Test
  void includesTimedFailuresAndDiscardsInvalidCasesBeforeLimiting() throws IOException {
    final TestTimingSession session = new TestTimingSession(attempt, workspace);
    session.report(board, 1, "begin", null);
    final Map<String, Object> pass = Map.of("suite", "demo.Api", "test", "loads",
        "seconds", 1, "outcome", "passed");
    final Batch batch = new Batch(1, false, List.of(pass, pass, pass, pass,
        Map.of("suite", "foo/secret", "test", "test", "seconds", 4, "outcome", "passed"),
        Map.of("suite", "demo.Api", "test", "loads", "seconds", 6, "outcome", "failed"),
        Map.of("suite", "demo.Api", "test", "loads", "seconds", -1, "outcome", "passed")));
    assertThat(session.report(board, 1, "cases", batch)).isEqualTo("MEASURED 5 PARTIAL");
    final TestRanking ranking = new TestRanking();
    ranking.read(board, attempt);
    assertThat(ranking.rows()).containsExactly(new Row("demo.Api#loads", 5, 2000, 6000, 10000));
  }

  @Test
  void keepsTheBatchIdentityAcrossRedeliveryAndFlagsUnfinishedRuns() throws IOException {
    final Clock clock = Clock.fixed(Instant.ofEpochMilli(100), ZoneOffset.UTC);
    final TestTimingSession session = new TestTimingSession(attempt, workspace, clock);
    final Batch batch = new Batch(1, false, List.of(
        Map.of("suite", "tests.Api", "test", "quick", "seconds", 0.5, "outcome", "failed")));
    session.report(board, 1, "begin", null);
    assertThat(session.report(board, 1, "cases", batch)).isEqualTo("MEASURED 1");
    final TestRanking completed = new TestRanking();
    completed.read(board, attempt);
    assertThat(completed.partial).isFalse();
    final TestTimingSession replay = new TestTimingSession(attempt, workspace, clock);
    assertThat(replay.report(board, 1, "begin", null)).isEqualTo("ALREADY_REPORTED");
    assertThat(replay.report(board, 1, "cases", batch)).isEqualTo("UNKNOWN_RUN");
    replay.report(board, 2, "begin", null);
    final TestRanking result = new TestRanking();
    result.read(board, attempt);
    assertThat(result.rows()).containsExactly(new Row("tests.Api#quick", 1, 500, 500, 500));
    assertThat(result.partial).isTrue();
  }
}
