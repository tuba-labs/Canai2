package org.tubalabs.canai.app.dream;

import java.io.IOException;
import java.nio.file.Path;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.TreeMap;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.stream.Collectors;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.tubalabs.canai.app.board.data.BoardMemoryManager;
import org.tubalabs.canai.app.board.data.BoardTicketManager;
import org.tubalabs.canai.app.board.registration.BoardBaseDbo;
import org.tubalabs.canai.app.board.registration.BoardBaseService;
import org.tubalabs.canai.app.dream.DreamReviewDbo.Dismissal;
import org.tubalabs.canai.app.dream.DreamReviewDbo.State;
import org.tubalabs.canai.app.report.BlogLocation;
import org.tubalabs.canai.app.report.DreamLog;
import org.tubalabs.canai.app.settings.BoardSettingsManager;
import org.tubalabs.canai.app.settings.DreamSettingsDbo;
import org.tubalabs.canai.board.knowledge.DreamFinding;
import org.tubalabs.canai.board.knowledge.DreamFinding.Action;
import org.tubalabs.canai.board.knowledge.usage.KnowledgeStatistics;
import org.tubalabs.canai.board.memories.CategoryConsolidation;
import org.tubalabs.canai.board.memories.DreamCatalog;
import org.tubalabs.canai.board.memories.MemoryReview;
import org.tubalabs.canai.integration.ai.prompts.contract.PromptReply.Dream;

@Service
@Slf4j
@RequiredArgsConstructor
public final class DreamReports {
  private final BoardBaseService boards;
  private final BoardMemoryManager memories;
  private final BoardSettingsManager settings;
  private final DreamProposals proposals;
  private final BoardTicketManager tickets;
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
    public List<DreamGroup> groups() {
      return reviews.stream().filter(DreamReviewDbo::open)
          .collect(Collectors.groupingBy(DreamReviewDbo::category, TreeMap::new,
              Collectors.toList()))
          .entrySet().stream().map(entry -> new DreamGroup(entry.getKey(), entry.getValue()))
          .toList();
    }

    public List<DreamReviewDbo> history() {
      return reviews.stream().filter(row -> !row.open()).toList();
    }

    public List<String> destinations(List<String> categories) {
      final List<String> names = new ArrayList<>(categories);
      reviews.stream().filter(DreamReviewDbo::open).filter(DreamReviewDbo::proposal)
          .map(DreamReviewDbo::category).forEach(names::add);
      return names.stream().distinct().sorted().toList();
    }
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

  public Report report(BoardBaseDbo board, UUID run) throws IOException {
    final DreamJournal journal = new DreamJournal(directory(board));
    return new Report(journal.run(run), journal.checks(run), journal.reviews(run),
        journal.complete(run));
  }

  public DreamInvestigation investigation(BoardBaseDbo board, UUID run, UUID review)
      throws IOException {
    memories.requireEnabled(board);
    synchronized (lock(board)) {
      final DreamJournal journal = new DreamJournal(directory(board));
      final DreamReviewDbo item = journal.review(run, review);
      if (item.state() != State.PENDING && item.state() != State.REGRESSION) {
        throw new IllegalStateException("This finding is no longer awaiting a decision.");
      }
      return new DreamInvestigation(journal.run(run), item);
    }
  }

  public boolean publishing(BoardBaseDbo board) throws IOException {
    return settings.boardOverrides(board).publishBlog();
  }

  public void edit(BoardBaseDbo board, UUID run, UUID review, DreamEdit edit) throws IOException {
    synchronized (lock(board)) {
      memories.requireEnabled(board);
      final DreamJournal journal = new DreamJournal(directory(board));
      final Report report = new Report(journal.run(run), List.of(), journal.reviews(run),
          journal.complete(run));
      new DreamEditor(journal, decisions(board, journal), memories.forBoard(board))
          .apply(report, review, edit);
    }
  }

  // Claim once under the ordinary decision lock. Never replay an unconfirmed external effect.
  DreamReviewDbo resolve(BoardBaseDbo board, DreamJournal journal, UUID run, UUID review,
      State outcome, Optional<Dismissal> dismissal) throws IOException {
    memories.requireEnabled(board);
    synchronized (lock(board)) {
      final DreamReviewDbo item = journal.review(run, review);
      if (item.state() != State.REGRESSION
          || item.finding().action() != DreamFinding.Action.REGRESSION) {
        throw new IllegalStateException("This finding is not awaiting a regression decision.");
      }
      if (outcome != State.UPDATE_KNOWLEDGE && outcome != State.FIX_REGRESSION
          && outcome != State.DISMISSED || (outcome == State.DISMISSED) != dismissal.isPresent()) {
        throw new IllegalArgumentException("Choose a reason only when dismissing a finding.");
      }
      final DreamReviewDbo decision = item.toBuilder().state(outcome).dismissal(dismissal)
          .decided(Optional.of(Instant.now())).build();
      journal.save(decision);
      return decision;
    }
  }

  Path directory(BoardBaseDbo board) throws IOException {
    return BlogLocation.directory(boards.sourceCheckoutDirectory(board), board);
  }

  void record(BoardBaseDbo board, DreamJournal journal, DreamScope scope,
      Dream reply, boolean automatic) throws IOException {
    memories.requireEnabled(board);
    synchronized (lock(board)) {
      final List<DreamReviewDbo> reviews = proposals.validate(scope, reply, journal);
      if (reviews.stream().anyMatch(row -> row.finding().action() == Action.CREATE)) {
        final List<MemoryReview> pending = memories.suggestionsForBoard(board).pending();
        reviews.removeIf(row -> row.finding().action() == Action.CREATE
            && (row.finding().kind() == DreamFinding.Kind.PRODUCT
                || row.finding().kind() == DreamFinding.Kind.LESSON)
            && pending.stream().anyMatch(item -> item.suggestion().lesson()
                == (row.finding().kind() == DreamFinding.Kind.LESSON)
                && item.suggestion().proposal().content().strip()
                    .equals(row.finding().content().strip())));
      }
      final DreamRunDbo run = new DreamRunDbo(scope.id(), scope.at(), scope.testing(),
          scope.base(), scope.history(), scope.after(), scope.catalog().revision(),
          scope.description(), reply.examined(), automatic, scope.discovery(), scope.task());
      if (scope.discovery().isEmpty() && !reply.generality().isEmpty()) {
        try {
          new KnowledgeStatistics(scope.board()).rate(scope.catalog().snapshot(), scope.id(),
              reply.generality());
        } catch (final IOException | RuntimeException e) {
          log.warn("Could not save generality ratings for review {}", scope.id(), e);
        }
      }
      journal.record(run, scope.checks(), reviews, scope.files());
      finish(board, journal, run);
    }
  }

  void recover(BoardBaseDbo board, DreamJournal journal) throws IOException {
    memories.requireEnabled(board);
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
    if (run.task().isPresent()) {
      final DreamTaskDbo task = run.task().get();
      for (final DreamReviewDbo row : journal.reviews(run.id())) {
        if (row.finding().action() == Action.MERGE && row.state() == State.PENDING) {
          final CategoryConsolidation queue = new CategoryConsolidation(tickets.forBoard(board),
              memories.forBoard(board));
          new DreamMerges(queue, journal).submit(row,
              task.approval().deletions() && current.approval().deletions());
        }
      }
      decisions(board, journal).finish(run, item -> task.approval().allows(item)
          && current.approval().allows(item) && item.action() != Action.MERGE);
    } else {
      decisions(board, journal).finish(run,
          run.autoApprove() && current.enabled() && current.autoApprove()
              ? item -> item.eligible() && current.approval().allows(item) : item -> false);
    }
  }

  private DreamDecisions decisions(BoardBaseDbo board, DreamJournal journal) throws IOException {
    return new DreamDecisions(journal, new DreamCatalog(memories.forBoard(board),
        memories.lessonsForBoard(board)), new DreamLog(directory(board), publishing(board),
            settings.blog(board).separateRepository()));
  }

  private Object lock(BoardBaseDbo board) {
    return locks.computeIfAbsent(board.id(), ignored -> new Object());
  }
}
