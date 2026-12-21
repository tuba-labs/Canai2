package org.tubalabs.canai.app.usage;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import java.io.BufferedWriter;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.tubalabs.canai.app.board.registration.BoardBaseDbo;
import org.tubalabs.canai.app.board.registration.BoardBaseService;
import org.tubalabs.canai.app.restart.RestartAdmission;
import org.tubalabs.canai.app.runtime.CanaiRuntimeDirectory;
import org.tubalabs.canai.integration.ai.RunUsage;
import org.tubalabs.canai.integration.ai.TokenUsage;

@Tag("automated-integration")
class UsageYearTest {
  @Test
  void nightlyCatchUpAndFullYearWithoutReadingPromptLines(@TempDir Path directory)
      throws Exception {
    final CanaiRuntimeDirectory runtime = new CanaiRuntimeDirectory("", directory.toString());
    final UsageHistory history = new UsageHistory(runtime);
    history.start();
    final BoardBaseService boards = mock(BoardBaseService.class);
    when(boards.list()).thenReturn(List.of(new BoardBaseDbo("demo", "Demo", "", null)));
    final UsageMaintenance nightly = new UsageMaintenance(mock(RestartAdmission.class), boards,
        history);
    final BoardUsage board = history.board("demo");
    final long day = 24 * UsageSlices.HOUR;
    final UUID session = UUID.randomUUID();
    for (int d = 0; d < 365; d++) {
      final UsageLog file = board.day(LocalDate.ofEpochDay(d));
      try (final BufferedWriter out = Files.newBufferedWriter(file.log)) {
        for (int i = 0; i < 1000; i++) {
          final long at = d * day + i * 86_400L;
          final UsageDbo item = UsageDbo.builder().id(new UUID(d, i)).session(session)
              .kind(UsageDbo.Kind.ATTEMPT).start(at).end(at)
              .dimensions(Dimensions.independent("AI"))
              .usage(new RunUsage(List.of(new RunUsage.Sample(at, TokenUsage.ZERO)), Map.of(),
                  Map.of(), Map.of(), 0)).build();
          out.write(UsageFiles.JSON.writeValueAsString(item));
          out.write('\n');
        }
      }
    }
    nightly.catchUp(LocalDate.ofEpochDay(365));
    final UsageLog first = board.day(LocalDate.EPOCH);
    assertThat(first.parsed()).isEqualTo(1000);
    final long modified = Files.getLastModifiedTime(first.summary).toMillis();
    history.start();
    final BoardUsage restarted = history.board("demo");
    nightly.catchUp(LocalDate.ofEpochDay(369));
    assertThat(Files.getLastModifiedTime(first.summary).toMillis()).isEqualTo(modified);
    final UsageReport year = restarted.report(0, 365 * day, Map.of());
    assertThat(year.totals.attempts).isEqualTo(365000);
    assertThat(year.totals.sessions).containsExactly(session);
    assertThat(year.trend).hasSize(365 * 24);
    for (int d = 0; d < 365; d++) {
      assertThat(restarted.day(LocalDate.ofEpochDay(d)).parsed()).isZero();
    }
    final UsageReport quarter = restarted.report(0, 900_000, Map.of());
    assertThat(quarter.totals.attempts).isEqualTo(11);
    assertThat(restarted.day(LocalDate.EPOCH).parsed()).isEqualTo(42);
  }
}
