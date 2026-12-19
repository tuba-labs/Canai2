package org.tubalabs.canai.app.mcp;

import static org.assertj.core.api.Assertions.assertThat;
import static org.tubalabs.canai.app.board.data.BoardMcpAccess.Origin.INDEPENDENT;
import static org.tubalabs.canai.app.board.data.BoardMcpAccess.Origin.MANAGED;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.stream.IntStream;
import java.util.stream.Stream;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.tubalabs.canai.app.runtime.CanaiRuntimeDirectory;
import org.tubalabs.canai.app.settings.YamlSettingsStore;
import org.tubalabs.canai.tools.RepositoryYaml;

class McpUsageTest {
  private static final Instant START = Instant.parse("2026-01-01T23:59:59Z");
  private static final String TOOL = "get_ticket";

  @TempDir
  Path runtime;

  @Test
  void reloadsCountsFromTheInterveningOwnerBeforeRecordingAgain() {
    final McpUsage first = open(START);
    first.record("one", TOOL, MANAGED, START, true);
    final McpUsage second = open(START.plusSeconds(1));
    second.record("one", TOOL, INDEPENDENT, START, false);

    first.start();
    assertThat(first.read("one", TOOL).orElseThrow().calls()).isEqualTo(2);
    first.record("one", TOOL, MANAGED, START, true);
    assertThat(open(START).read("one", TOOL)).contains(new McpToolUsage(3, 2, 1, 2, 1,
        3, 3, Optional.of(START), Optional.of(START), Optional.of(START)));
  }

  @Test
  void retriesUnavailableTrackingOnlyAfterOwnership() throws IOException {
    final McpUsage usage = create(START);
    usage.record("one", TOOL, MANAGED, START, true);
    final Path directory = runtime.resolve("mcp-usage");
    assertThat(directory).doesNotExist();
    Files.createDirectory(directory);
    final Path tracking = Files.writeString(directory.resolve("tracking.yml"), "broken: [");
    usage.start();
    assertThat(usage.trackingStarted()).isEmpty();
    Files.delete(tracking);
    usage.record("one", TOOL, INDEPENDENT, START, true);
    assertThat(usage.trackingStarted()).contains(START);
    assertThat(usage.read("one", TOOL).orElseThrow().calls()).isOne();
  }

  @Test
  void keepsLifetimeCountsAndUtcWindowsAcrossRotationRestartAndLateCompletion() throws IOException {
    final McpUsage usage = open(START);
    assertThat(usage.read("one", TOOL)).contains(McpToolUsage.unused());
    for (int day = 0; day <= 30; day++) {
      usage.record("one", TOOL, MANAGED, START.plus(day, ChronoUnit.DAYS), day < 29);
    }
    final Instant last = START.plus(30, ChronoUnit.DAYS);
    final Instant success = last.minus(1, ChronoUnit.DAYS);
    usage.record("one", TOOL, INDEPENDENT, success, true);
    usage.record("one", TOOL, INDEPENDENT, START, true);
    final McpUsage reopened = open(last);
    assertThat(reopened.trackingStarted()).contains(START);
    assertThat(reopened.read("one", TOOL)).contains(new McpToolUsage(33, 31, 2, 31, 2, 8, 31,
        Optional.of(START), Optional.of(last), Optional.of(success)));
    final McpUsage nextDay = open(last.plusSeconds(1));
    assertThat(nextDay.read("one", TOOL).orElseThrow().lastSevenDays()).isEqualTo(7);
    assertThat(nextDay.read("one", TOOL).orElseThrow().lastThirtyDays()).isEqualTo(30);
    assertThat(open(last.plus(30, ChronoUnit.DAYS)).read("one", TOOL))
        .contains(new McpToolUsage(33, 31, 2, 31, 2, 0, 0, Optional.of(START),
            Optional.of(last), Optional.of(success)));
    try (final Stream<Path> files = Files.walk(runtime)) {
      assertThat(files.filter(Files::isRegularFile)).hasSize(31);
    }
  }

  @Test
  void countsSimultaneousCallsOnceAcrossBoardsAndTools() throws Exception {
    final McpUsage usage = open(START);
    try (final ExecutorService pool = Executors.newVirtualThreadPerTaskExecutor()) {
      final List<Future<?>> results = IntStream.range(0, 48).<Future<?>>mapToObj(index ->
          pool.submit(() -> usage.record("one", TOOL, index % 2 == 0 ? MANAGED : INDEPENDENT,
              START, index % 3 != 0))).toList();
      for (final Future<?> result : results) {
        result.get();
      }
    }
    usage.record("two", TOOL, INDEPENDENT, START, false);
    usage.record("one", "get_lesson", MANAGED, START, true);
    final McpUsage restarted = open(START);
    assertThat(restarted.read("one", TOOL)).contains(new McpToolUsage(48, 32, 16, 24, 24,
        48, 48, Optional.of(START), Optional.of(START), Optional.of(START)));
    assertThat(restarted.read("two", TOOL)).contains(new McpToolUsage(1, 0, 1, 0, 1,
        1, 1, Optional.of(START), Optional.of(START), Optional.empty()));
    assertThat(restarted.read("two", "get_lesson")).contains(McpToolUsage.unused());
  }

  @Test
  void damagedStorageIsUnavailableAndNeverOverwrittenAsUnused() throws IOException {
    open(START).record("one", TOOL, MANAGED, START, true);
    final Path sample;
    try (final Stream<Path> files = Files.walk(runtime.resolve("mcp-usage"))) {
      sample = files.filter(Files::isRegularFile)
          .filter(path -> !path.endsWith("tracking.yml")).findFirst().orElseThrow();
    }
    Files.writeString(sample, "broken: [");
    final McpUsage restarted = open(START);
    restarted.record("one", TOOL, MANAGED, START, true);
    assertThat(restarted.read("one", TOOL)).isEmpty();
    assertThat(Files.readString(sample)).isEqualTo("broken: [");
    assertThat(restarted.read("other", TOOL)).contains(McpToolUsage.unused());
  }

  private McpUsage open(Instant time) {
    final McpUsage usage = create(time);
    usage.start();
    return usage;
  }

  private McpUsage create(Instant time) {
    final McpUsageStore store = new McpUsageStore(new CanaiRuntimeDirectory("", runtime.toString()),
        new YamlSettingsStore(RepositoryYaml.builder().build()));
    return new McpUsage(store, Clock.fixed(time, ZoneOffset.UTC));
  }
}
