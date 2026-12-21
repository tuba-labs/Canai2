package org.tubalabs.canai.http;

import java.io.IOException;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;
import org.tubalabs.canai.app.board.data.BoardTicketManager;
import org.tubalabs.canai.app.board.registration.BoardBaseDbo;
import org.tubalabs.canai.app.dream.DreamReports;
import org.tubalabs.canai.app.dream.DreamReports.Report;
import org.tubalabs.canai.app.jobs.BoardJob;
import org.tubalabs.canai.app.jobs.JobHistory;
import org.tubalabs.canai.app.jobs.JobHistory.History;
import org.tubalabs.canai.app.jobs.JobHistory.Run;
import org.tubalabs.canai.app.settings.BoardSettingsManager;
import org.tubalabs.canai.app.settings.DreamSettingsDbo;
import org.tubalabs.canai.board.ticket.TicketType;

@Component
@RequiredArgsConstructor
class JobRows {
  private final JobHistory history;
  private final BoardSettingsManager settings;
  private final BoardTicketManager tickets;
  private final DreamReports dreams;

  record Row(BoardJob job, String schedule, String status, List<Run> runs, boolean blocked) {
  }

  List<Row> list(BoardBaseDbo board, boolean disabled) throws IOException {
    final List<Row> rows = new ArrayList<>();
    final String interval = "Background status checks · every "
        + settings.cacheLifetimes(board).backgroundStatus() + " s";
    for (final BoardJob job : BoardJob.values()) {
      final History historyForJob = history.forJob(board, job);
      final List<Run> runs = new ArrayList<>(historyForJob.list());
      boolean running = historyForJob.running();
      if (job == BoardJob.DREAMING) {
        try {
          for (final Report report : dreams.history(board).stream().limit(20).toList()) {
            runs.add(new Run(report.run().at(), report.complete() ? "Successful" : "Warning",
                report.run().examined()));
          }
          running |= tickets.display(board).tickets().listActive().stream()
              .anyMatch(ticket -> ticket.type() == TicketType.DREAMING);
          runs.sort(Comparator.comparing(Run::at).reversed());
        } catch (final IOException | RuntimeException e) {
          rows.add(new Row(job, schedule(board, job, interval),
              disabled ? "Disabled" : "History unavailable", runs, disabled));
          continue;
        }
      }
      final boolean off = job.ai() && disabled;
      final String status = off ? "Disabled" : running ? "Running"
          : runs.isEmpty() ? "Never run" : runs.getFirst().status();
      rows.add(new Row(job, schedule(board, job, interval), status, runs, off || running));
    }
    return rows;
  }

  private String schedule(BoardBaseDbo board, BoardJob job, String interval) throws IOException {
    return switch (job) {
      case COMPATIBILITY, COVERAGE -> interval;
      case MCP -> interval + " on access";
      case BRANCHES -> "Before ticket work · retry after 60 s";
      case INTEGRITY -> "When checking Problems or on demand";
      case DREAMING -> {
        final DreamSettingsDbo policy = settings.dreaming(board);
        yield policy.enabled() ? "When idle · " + policy.start() + "–" + policy.end()
            : "On demand · schedule off";
      }
    };
  }
}
