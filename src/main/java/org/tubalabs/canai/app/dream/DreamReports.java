package org.tubalabs.canai.app.dream;

import java.io.IOException;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.tubalabs.canai.app.board.data.BoardMemoryManager;
import org.tubalabs.canai.app.board.registration.BoardBaseDbo;
import org.tubalabs.canai.app.board.registration.BoardBaseService;
import org.tubalabs.canai.app.dream.DreamReviewDbo.State;
import org.tubalabs.canai.app.report.BlogLocation;
import org.tubalabs.canai.app.report.DreamLog;
import org.tubalabs.canai.app.settings.BoardSettingsManager;
import org.tubalabs.canai.app.settings.DreamSettingsDbo;
import org.tubalabs.canai.board.memories.DreamCatalog;
import org.tubalabs.canai.integration.ai.prompts.contract.PromptReply.Dream;

@Service
@RequiredArgsConstructor
public final class DreamReports {
  private final BoardBaseService boards;
  private final BoardMemoryManager memories;
  private final BoardSettingsManager settings;
  private final DreamProposals proposals;
  private final Map<String, Object> locks = new ConcurrentHashMap<>();
  private final Map<BoardBaseDbo, String> notices = new ConcurrentHashMap<>();

  public String notice(BoardBaseDbo board) {
    return notices.getOrDefault(board, "");
  }

  void failed(BoardBaseDbo board) {
    notices.put(board, "Dreaming could not finish. Canai will retry when idle. Check the testing "
        + "branch, investigation engine, board tools and Dreaming prompt if this persists.");
  }

  void succeeded(BoardBaseDbo board) {
    notices.remove(board);
  }

  public record Report(DreamRunDbo run, List<DreamCheckDbo> checks, List<DreamReviewDbo> reviews,
                       boolean complete) {
  }

  public List<Report> history(BoardBaseDbo board) throws IOException {
    final DreamJournal journal = new DreamJournal(directory(board));
    final List<Report> reports = new ArrayList<>();
    for (final DreamRunDbo run : journal.runs()) {
      reports.add(new Report(run, journal.checks(run.id()), journal.reviews(run.id()),
          journal.complete(run.id())));
    }
    return reports;
  }

  public String investigation(BoardBaseDbo board, UUID run, UUID review) throws IOException {
    synchronized (lock(board)) {
      final DreamJournal journal = new DreamJournal(directory(board));
      final DreamReviewDbo item = journal.review(run, review);
      if (item.state() != State.PENDING && item.state() != State.REGRESSION) {
        throw new IllegalStateException("This finding is no longer awaiting a decision.");
      }
      return DreamInvestigation.message(journal.run(run), item);
    }
  }

  public boolean publishing(BoardBaseDbo board) throws IOException {
    return settings.boardOverrides(board).publishBlog();
  }

  public void decide(BoardBaseDbo board, UUID run, UUID review, boolean accept,
      Optional<String> summary) throws IOException {
    synchronized (lock(board)) {
      final DreamJournal journal = new DreamJournal(directory(board));
      final DreamReviewDbo item = journal.review(run, review);
      decisions(board, journal).decide(item, accept, summary);
    }
  }

  Path directory(BoardBaseDbo board) throws IOException {
    return BlogLocation.directory(boards.sourceCheckoutDirectory(board), board);
  }

  void record(BoardBaseDbo board, DreamJournal journal, DreamScope scope,
      Dream reply, boolean automatic) throws IOException {
    final List<DreamReviewDbo> reviews = proposals.validate(scope, reply, journal);
    synchronized (lock(board)) {
      final DreamRunDbo run = new DreamRunDbo(scope.id(), scope.at(), scope.testing(),
          scope.base(), scope.history(), scope.after(), scope.catalog().revision(),
          scope.description(), reply.examined(), automatic, scope.discovery());
      journal.record(run, scope.checks(), reviews);
      finish(board, journal, run);
    }
  }

  void recover(BoardBaseDbo board, DreamJournal journal) throws IOException {
    synchronized (lock(board)) {
      for (final DreamRunDbo run : journal.runs()) {
        if (!journal.complete(run.id()) || journal.reviews(run.id()).stream()
            .anyMatch(DreamReviewDbo::unfinished)) {
          finish(board, journal, run);
        }
      }
    }
  }

  private void finish(BoardBaseDbo board, DreamJournal journal, DreamRunDbo run)
      throws IOException {
    final DreamSettingsDbo current = settings.dreaming(board);
    decisions(board, journal).finish(run,
        run.autoApprove() && current.enabled() && current.autoApprove());
  }

  private DreamDecisions decisions(BoardBaseDbo board, DreamJournal journal) throws IOException {
    return new DreamDecisions(journal, new DreamCatalog(memories.forBoard(board),
        memories.lessonsForBoard(board)), new DreamLog(directory(board), publishing(board)));
  }

  private Object lock(BoardBaseDbo board) {
    return locks.computeIfAbsent(board.id(), ignored -> new Object());
  }
}
