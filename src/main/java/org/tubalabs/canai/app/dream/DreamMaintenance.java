package org.tubalabs.canai.app.dream;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Clock;
import java.time.LocalDate;
import java.time.LocalTime;
import java.time.ZonedDateTime;
import java.util.List;
import java.util.Optional;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;
import org.tubalabs.canai.app.board.data.BoardMemoryManager;
import org.tubalabs.canai.app.board.data.BoardTicketManager;
import org.tubalabs.canai.app.board.registration.BoardBaseDbo;
import org.tubalabs.canai.app.board.registration.BoardBaseService;
import org.tubalabs.canai.app.settings.BoardSettingsManager;
import org.tubalabs.canai.app.settings.DreamSettingsDbo;
import org.tubalabs.canai.board.ticket.boardstate.TicketStatus;
import org.tubalabs.canai.integration.ai.prompts.contract.PromptReply.Dream;
import org.tubalabs.canai.integration.git.GitInvestigation;

@Component
@RequiredArgsConstructor
final class DreamMaintenance {
  private final BoardBaseService boards;
  private final BoardMemoryManager memories;
  private final BoardTicketManager tickets;
  private final BoardSettingsManager settings;
  private final GitInvestigation git;
  private final DreamPlanner planner;
  private final DreamReports reports;
  private final DreamAgent agent;

  void maintain(BoardBaseDbo board, Clock clock) throws IOException {
    final ZonedDateTime now = ZonedDateTime.now(clock);
    final DreamSettingsDbo policy = settings.dreaming(board);
    final Path directory = reports.directory(board);
    if (!policy.open(now) && Files.notExists(directory.resolve("dreaming"))) {
      return;
    }
    final DreamJournal journal = new DreamJournal(directory);
    reports.recover(board, journal);
    final List<DreamRunDbo> runs = journal.runs();
    if (!policy.open(now) || !runs.isEmpty()
        && !runs.getFirst().at().isBefore(windowStart(policy, now).toInstant()) || busy(board)) {
      return;
    }
    final String branch = settings.loadBranches(board).testingBranch().orElseThrow();
    final Path source = boards.sourceCheckoutDirectory(board);
    final String testing = git.refresh(source, boards.remote(board), branch);
    final Optional<DreamScope> planned = planner.plan(journal, source,
        boards.boardCheckoutDirectory(board), testing, memories.current(board), now.toInstant());
    if (planned.isEmpty()) {
      reports.succeeded(board);
      return;
    }
    if (busy(board)
        || !settings.dreaming(board).open(ZonedDateTime.now(clock))) {
      return;
    }
    final DreamScope scope = planned.orElseThrow();
    final Dream reply = scope.fromTesting().isEmpty() && scope.archives().isEmpty()
        && scope.checks().isEmpty()
        ? new Dream("Initial baseline. No completed tickets or entries.", List.of(), List.of(),
            List.of())
        : agent.examine(board, scope);
    if (!busy(board)) {
      reports.record(board, journal, scope, reply, policy.autoApprove());
      reports.succeeded(board);
    }
  }

  void failed(BoardBaseDbo board) {
    reports.failed(board);
  }

  private boolean busy(BoardBaseDbo board) throws IOException {
    return Thread.currentThread().isInterrupted() || tickets.forBoard(board).tickets().listActive()
        .stream().anyMatch(ticket -> ticket.status() == TicketStatus.RUNNING);
  }

  static ZonedDateTime windowStart(DreamSettingsDbo policy, ZonedDateTime now) {
    final LocalTime start = LocalTime.parse(policy.start());
    final LocalDate date = now.toLocalTime().isBefore(start)
        ? now.toLocalDate().minusDays(1) : now.toLocalDate();
    return date.atTime(start).atZone(now.getZone());
  }
}
