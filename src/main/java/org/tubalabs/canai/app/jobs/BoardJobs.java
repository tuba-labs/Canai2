package org.tubalabs.canai.app.jobs;

import java.io.IOException;
import java.time.Instant;
import java.util.Optional;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.tubalabs.canai.app.board.data.BoardMemoryManager;
import org.tubalabs.canai.app.board.data.BoardReadiness;
import org.tubalabs.canai.app.board.data.BoardTicketManager;
import org.tubalabs.canai.app.board.data.ManualTestHookCoverage;
import org.tubalabs.canai.app.board.registration.BoardBaseDbo;
import org.tubalabs.canai.app.compatibility.InstructionReview;
import org.tubalabs.canai.app.compatibility.InstructionReview.Result;
import org.tubalabs.canai.app.compatibility.ReviewDeferred;
import org.tubalabs.canai.app.compatibility.ReviewFailure;
import org.tubalabs.canai.app.dream.DreamMaintenance;
import org.tubalabs.canai.app.jobs.JobHistory.History;
import org.tubalabs.canai.app.notification.problems.BoardProblemCache.Report;
import org.tubalabs.canai.app.notification.problems.ProblemChecks;
import org.tubalabs.canai.app.restart.RestartAdmission;
import org.tubalabs.canai.app.restart.RestartAdmission.Permit;
import org.tubalabs.canai.app.restart.RestartPendingException;
import org.tubalabs.canai.app.settings.BoardMcpStatus;
import org.tubalabs.canai.app.settings.BoardSettingsManager;
import org.tubalabs.canai.integration.git.GitMcpInstallation;
import org.tubalabs.canai.integration.git.GitMcpInstallation.State;

@Service
@RequiredArgsConstructor
@Slf4j
public class BoardJobs {
  private final JobHistory history;
  private final RestartAdmission admission;
  private final InstructionReview review;
  private final BoardSettingsManager settings;
  private final BoardReadiness branches;
  private final BoardMcpStatus mcp;
  private final BoardTicketManager tickets;
  private final BoardMemoryManager memories;
  private final ProblemChecks problems;
  private final ManualTestHookCoverage hooks;
  private final DreamMaintenance dreams;

  public void start(BoardBaseDbo board, BoardJob job, boolean manual) throws IOException {
    final History runs = history.forJob(board, job);
    final int interval = manual ? 0 : settings.cacheLifetimes(board).backgroundStatus();
    if (!runs.due(Instant.now(), interval)) {
      return;
    }
    if (job.ai() && settings.knowledgeDisabled(board)) {
      if (manual) {
        throw new IllegalArgumentException("Enable Knowledge in Board settings first.");
      }
      return;
    }
    final Optional<Permit> permit = admission.background();
    if (permit.isEmpty()) {
      return;
    }
    final Permit reservation = permit.orElseThrow();
    if (!runs.start(Instant.now(), interval)) {
      reservation.close();
      return;
    }
    try {
      Thread.startVirtualThread(() -> {
        try (reservation) {
          try {
            execute(board, job, manual, runs);
          } catch (final ReviewDeferred deferred) {
            runs.interrupted(deferred.interruptedAt());
          } catch (final RestartPendingException restart) {
            if (job == BoardJob.COMPATIBILITY) {
              runs.interrupted(Instant.now());
            } else {
              runs.defer();
            }
          } catch (final IOException | RuntimeException e) {
            runs.finish(Instant.now(), "Failed", job == BoardJob.COMPATIBILITY
                ? ReviewFailure.explain(e) : "Check configuration and retry.");
            log.warn("Job {} failed on {} ({})", job, board.id(), e.getClass().getSimpleName());
          }
        }
      });
    } catch (final RuntimeException | Error e) {
      reservation.close();
      runs.finish(Instant.now(), "Failed", "Could not start.");
      throw e;
    }
  }

  private void execute(BoardBaseDbo board, BoardJob job, boolean manual, History runs)
      throws IOException {
    switch (job) {
      case COMPATIBILITY -> {
        final Result result = review.inspect(board, manual);
        runs.finish(Instant.now(), result.assessment().warning() ? "Warning" : "Successful",
            (result.reused() ? "Reused assessment. " : "") + result.assessment().explanation());
      }
      case BRANCHES -> branches.refresh(board).ifPresentOrElse(
          source -> runs.finish(Instant.now(), "Successful", "Testing " + source.commit()),
          () -> runs.finish(Instant.now(), "Warning", String.join(" ", branches.problems(board))));
      case MCP -> {
        final GitMcpInstallation.Result result = mcp.inspect(board).result();
        runs.finish(Instant.now(), result.state() == State.CURRENT ? "Successful"
            : result.state() == State.MISSING ? "Warning" : "Failed", result.message());
      }
      case INTEGRITY -> integrity(board, runs);
      case COVERAGE -> hooks.verifyNow(board, tickets.forBoard(board), runs);
      case DREAMING -> runs.finish(Instant.now(), "Queued",
          "Review ticket " + dreams.runNow(board).value());
    }
  }

  private void integrity(BoardBaseDbo board, History runs) throws IOException {
    final Optional<Report> check = problems.checkAfterReload(board, () -> {
      tickets.forBoard(board).refresh();
      if (!memories.disabled(board)) {
        memories.forBoard(board).refresh();
      }
    });
    if (check.isEmpty()) {
      runs.defer();
      return;
    }
    final Report result = check.orElseThrow();
    if (result.failed() || result.unavailable() || result.finished().isEmpty()) {
      runs.finish(Instant.now(), "Failed", "Check the latest results on the Problems page.");
      return;
    }
    final int count = result.items().size();
    runs.finish(Instant.now(), count == 0 ? "Successful" : "Warning", count + " board data issues");
  }
}
