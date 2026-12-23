package org.tubalabs.canai.app.usage;

import static org.assertj.core.api.Assertions.assertThat;
import static org.tubalabs.canai.app.usage.UsageSlices.HOUR;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.OptionalLong;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.tubalabs.canai.app.runtime.CanaiRuntimeDirectory;
import org.tubalabs.canai.app.usage.TokenReport.Counts;
import org.tubalabs.canai.integration.ai.RunUsage;
import org.tubalabs.canai.integration.ai.TokenUsage;

class TokenReportTest {
  @TempDir
  Path root;
  private UsageHistory history;

  @BeforeEach
  void restart() {
    history = new UsageHistory(new CanaiRuntimeDirectory("", root.toString()));
    history.start();
  }

  @Test
  void discoversStoredBoardsAndCombinesOnlyInRangeSamplesAcrossMidnight() {
    final long day = 24 * HOUR;
    final Long started = history.started();
    final UsageDbo first = attempt(day + 1, new TokenUsage(10, OptionalLong.of(3), 2))
        .toBuilder().start(day - 10).build();
    history.record("a", first);
    history.record("a", first);
    history.record("b", attempt(day, TokenUsage.ZERO));
    history.record("b", attempt(day + 2, new TokenUsage(30, OptionalLong.empty(), 8)));
    history.record("b", attempt(day + 2 * HOUR, TokenUsage.ZERO));
    history.record("a", attempt(day + 3 * HOUR, TokenUsage.ZERO));
    restart();
    final TokenReport result = history.tokens(day + 1, day + 3 * HOUR);
    assertThat(result.started()).isEqualTo(started).isNotNull();
    assertThat(result.incomplete()).isFalse();
    assertThat(result.intervalMs()).isEqualTo(HOUR);
    assertThat(result.trend()).containsOnlyKeys(day, day + 2 * HOUR)
        .containsEntry(day, new Counts(40, 3, 10, 2, 1, 0, 2));
    assertThat(result.totals()).isEqualTo(new Counts(40, 3, 10, 3, 2, 0, 3));
    assertThat(history.report("a", day + 1, day + 3 * HOUR, Map.of()).trend)
        .containsOnlyKeys(day).containsEntry(day, 12L);
    final TokenReport week = history.tokens(0, 7 * day);
    assertThat(week.intervalMs()).isEqualTo(day);
    assertThat(week.trend()).containsOnlyKeys(day).containsEntry(day, week.totals());
    assertThat(week.totals().samples()).isEqualTo(5);
  }

  @Test
  void retainsGoodMeasurementsAlongsideMissingReportsAndUnreadableHistory() throws IOException {
    assertThat(history.tokens(0, HOUR).trend()).isEmpty();
    history.record("a", attempt(1, TokenUsage.ZERO));
    history.record("b", attempt(HOUR, TokenUsage.ZERO).toBuilder().usage(RunUsage.EMPTY).build());
    Files.writeString(root.resolve("board-usage/b/spans.json"), "invalid");
    final TokenReport damaged = history.tokens(0, 2 * HOUR);
    assertThat(damaged.incomplete()).isTrue();
    assertThat(damaged.totals().samples()).isOne();
    Files.delete(root.resolve("board-usage/b/spans.json"));
    final TokenReport recovered = history.tokens(0, 2 * HOUR);
    assertThat(recovered.incomplete()).isFalse();
    assertThat(recovered.trend().get(HOUR).missingTokens()).isOne();
    assertThat(recovered.trend().get(HOUR).samples()).isZero();
    assertThat(recovered.trend().get(0L).samples()).isOne();
  }

  private static UsageDbo attempt(long at, TokenUsage tokens) {
    return UsageDbo.builder().id(UUID.randomUUID()).start(at).end(at).kind(UsageDbo.Kind.ATTEMPT)
        .dimensions(new Dimensions(List.of("A", "B"), "test", "demo", "HIGH", "DESIGN"))
        .usage(new RunUsage(List.of(new RunUsage.Sample(at, tokens)), Map.of(), Map.of(),
            Map.of(), 0)).build();
  }
}
