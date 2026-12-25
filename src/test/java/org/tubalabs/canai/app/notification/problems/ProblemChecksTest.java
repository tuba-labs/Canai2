package org.tubalabs.canai.app.notification.problems;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.util.List;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.tubalabs.canai.app.board.data.BoardTicketProblems;
import org.tubalabs.canai.app.board.registration.BoardBaseDbo;
import org.tubalabs.canai.board.CacheLifetimesDbo;
import org.tubalabs.canai.problems.Problem;
import org.tubalabs.canai.problems.ProblemLevel;

@Tag("automated-integration")
class ProblemChecksTest {
  private static final BoardBaseDbo BOARD = new BoardBaseDbo("one", "One", "local", null);
  private static final Problem ISSUE = new Problem("key", "Read this", ProblemLevel.WARN);
  private final BoardTicketProblems tickets = mock(BoardTicketProblems.class);
  @TempDir
  Path root;

  private ProblemScheduleFixture start() throws IOException {
    return new ProblemScheduleFixture(BOARD, tickets, 600, root);
  }

  @Test
  void waitsForTheIntervalAndRetainsBothWarningsAndCleanChecksAcrossRestarts() throws IOException {
    start().tick(0);
    final ProblemScheduleFixture first = start();
    first.tick(599);
    verifyNoInteractions(tickets);
    when(tickets.historyChecked(BOARD)).thenReturn(true);
    when(tickets.forBoard(BOARD)).thenReturn(List.of(ISSUE)).thenReturn(List.of());
    first.tick(600);
    final ProblemScheduleFixture next = start();
    next.tick(1199);
    assertThat(next.cache().report(BOARD).items()).containsExactly(ISSUE);
    verify(tickets).forBoard(BOARD);
    next.tick(1200);
    final ProblemScheduleFixture last = start();
    last.tick(1201);
    assertThat(last.cache().latest(BOARD)).hasValue(List.of());
    assertThat(last.cache().report(BOARD).finished()).contains(Instant.EPOCH.plusSeconds(1200));
    verify(tickets, times(2)).forBoard(BOARD);
    last.cache().invalidate(BOARD);
    assertThat(start().cache().latest(BOARD)).isEmpty();
  }

  @Test
  void manualModeSuppressesAutomaticScansAndJoinsDoubleClicks() throws IOException {
    final ProblemScheduleFixture app = start();
    when(app.settings.cacheLifetimes()).thenReturn(CacheLifetimesDbo.builder()
        .problems(1).build());
    when(app.settings.manualProblems(BOARD)).thenReturn(true);
    app.tick(0);
    app.tick(600);
    verifyNoInteractions(tickets);
    assertThat(app.checks().request(BOARD)).isTrue();
    assertThat(app.checks().request(BOARD)).isTrue();
    assertThat(app.checks().running(BOARD)).isTrue();
    app.tick(601);
    app.tick(900);
    assertThat(app.checks().running(BOARD)).isFalse();
    verify(tickets).forBoard(BOARD);
    app.admission.beginPreparation();
    assertThat(app.checks().request(BOARD)).isFalse();
    when(app.settings.manualProblems(BOARD)).thenReturn(false);
    when(app.settings.cacheLifetimes()).thenReturn(CacheLifetimesDbo.DEFAULTS);
    app.tick(1200);
    verify(tickets).forBoard(BOARD);
  }

  @Test
  void manualChecksOnlyDoesNotPauseAnotherBoardWhenTheAppIntervalChanges() throws IOException {
    final ProblemScheduleFixture app = start();
    final BoardBaseDbo other = BOARD.toBuilder().id("two").build();
    when(app.boards.list()).thenReturn(List.of(BOARD, other));
    app.tick(0);
    app.tick(15);
    verifyNoInteractions(tickets);
    when(app.settings.manualProblems(BOARD)).thenReturn(true);
    when(app.settings.cacheLifetimes()).thenReturn(
        CacheLifetimesDbo.builder().problems(15).build());
    app.tick(16);
    verify(tickets, never()).forBoard(BOARD);
    verify(tickets).forBoard(other);
    when(app.settings.manualProblems(BOARD)).thenReturn(false);
    app.tick(17);
    verify(tickets).forBoard(BOARD);
    verify(tickets).forBoard(other);
  }

  @Test
  void failedWriteRetainsThePreviousCheckAndWaitsToRetry() throws IOException {
    final ProblemScheduleFixture app = start();
    when(tickets.forBoard(BOARD)).thenReturn(List.of(ISSUE)).thenReturn(List.of());
    app.check();
    final Path folder = root.resolve("boards/one");
    final Path backup = root.resolve("backup");
    Files.move(folder, backup);
    Files.createFile(folder);
    app.tick(600);
    assertThat(app.cache().report(BOARD).failed()).isTrue();
    assertThat(app.cache().report(BOARD).items()).containsExactly(ISSUE);
    Files.delete(folder);
    Files.move(backup, folder);
    app.tick(601);
    verify(tickets, times(2)).forBoard(BOARD);
    assertThat(start().cache().report(BOARD).items()).containsExactly(ISSUE);
    app.tick(1200);
    assertThat(app.cache().report(BOARD).failed()).isFalse();
    assertThat(app.cache().report(BOARD).items()).isEmpty();
  }

  @Test
  void rejectsDamagedOrUnrelatedDataAndRecoversOnDemand() throws IOException {
    final ProblemScheduleFixture app = start();
    when(tickets.forBoard(BOARD)).thenReturn(List.of(ISSUE));
    app.check();
    final BoardBaseDbo changed = BOARD.toBuilder().gitPath("other").build();
    assertThat(start().cache().latest(changed)).isEmpty();
    final Path path = root.resolve("boards/one/.problems.jsonl");
    Files.writeString(path, Files.readAllLines(path).getFirst());
    final ProblemScheduleFixture next = start();
    assertThat(next.cache().latest(BOARD)).isEmpty();
    assertThat(next.cache().report(BOARD).failed()).isTrue();
    next.check();
    assertThat(start().cache().report(BOARD).items()).containsExactly(ISSUE);
  }
}
