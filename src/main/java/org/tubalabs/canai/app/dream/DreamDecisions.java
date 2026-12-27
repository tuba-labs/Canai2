package org.tubalabs.canai.app.dream;

import java.io.IOException;
import java.time.Instant;
import java.util.HashSet;
import java.util.Optional;
import java.util.Set;
import java.util.function.Predicate;
import org.tubalabs.canai.app.dream.DreamReviewDbo.State;
import org.tubalabs.canai.app.report.DreamLog;
import org.tubalabs.canai.app.report.DreamPostDbo;
import org.tubalabs.canai.board.InvalidSetting;
import org.tubalabs.canai.board.knowledge.DreamFinding;
import org.tubalabs.canai.board.memories.DreamCatalog;

/** Persist intent before a catalog mutation and the result before emitting its receipt. */
record DreamDecisions(DreamJournal journal, DreamCatalog catalog, DreamLog log) {
  void decide(DreamReviewDbo review, boolean accept) throws IOException {
    decide(review, accept, Optional.empty());
  }

  void decide(DreamReviewDbo review, boolean accept, Optional<String> summary) throws IOException {
    if (review.state() != State.PENDING) {
      throw new IllegalStateException("This finding is no longer awaiting a decision.");
    } else if (accept) {
      final Optional<String> wording = summary.map(String::strip);
      if (wording.isPresent() && (!log.enabled() || wording.get().isBlank()
          || wording.get().length() > 240 || wording.get().lines().count() != 1)) {
        throw new InvalidSetting("publicSummary",
            "Enable blog publishing and enter a public summary of 1–240 characters on one line.");
      }
      apply(decide(review, State.APPROVING).toBuilder().publicSummary(wording).build(), false);
    } else {
      journal.save(decide(review, State.REJECTED));
    }
  }

  void finish(DreamRunDbo run, boolean automatic) throws IOException {
    finish(run, item -> automatic && item.eligible());
  }

  void finish(DreamRunDbo run, Predicate<DreamFinding> allowed) throws IOException {
    final boolean complete = journal.complete(run.id());
    final Set<String> blocked = new HashSet<>();
    for (final DreamReviewDbo review : journal.reviews(run.id())) {
      if (review.proposal() && review.open()) {
        blocked.add(review.category());
      }
      if (review.state() == State.LOGGING) {
        log(review);
      } else if (review.state() == State.AUTOMATING && !allowed.test(review.finding())) {
        journal.save(review.transition(State.STALE));
      } else if (review.unfinished()) {
        apply(review, true);
      } else if (!complete && run.discovery().isEmpty()
          && review.state() == State.PENDING
          && allowed.test(review.finding())
          && !blocked.contains(review.category())) {
        apply(decide(review, State.AUTOMATING), false);
      }
    }
    if (!complete) {
      journal.finish(run.id());
    }
  }

  private void apply(DreamReviewDbo intent, boolean recovery) throws IOException {
    final boolean automatic = intent.state() == State.AUTOMATING;
    final DreamFinding item = intent.finding();
    final DreamRunDbo run = journal.run(intent.run());
    if (item.action() == DreamFinding.Action.REGRESSION
        || item.action() == DreamFinding.Action.MERGE
        || automatic && !run.task().map(task -> task.approval().allows(item))
            .orElseGet(item::eligible)) {
      throw new IllegalStateException("Protected finding.");
    }
    final String expected = intent.asLesson() ? "" : intent.expected();
    final boolean applied = catalog.apply(item, intent.id(), expected, intent.retained(),
        recovery, run.discovery().isPresent() || run.task().isPresent()
            && item.action() == DreamFinding.Action.CREATE, () -> journal.save(intent));
    if (!applied) {
      journal.save(intent.transition(State.STALE));
    } else if (automatic || intent.publicSummary().isPresent()) {
      final DreamReviewDbo logging = intent.transition(State.LOGGING);
      journal.save(logging);
      log(logging);
    } else {
      journal.save(intent.transition(State.ACCEPTED));
    }
  }

  private void log(DreamReviewDbo review) throws IOException {
    final DreamFinding item = review.finding();
    log.append(new DreamPostDbo(review.id(), review.decided().orElseThrow(), item.action(),
        item.kind(), review.publicSummary()));
    journal.save(review.transition(review.publicSummary().isPresent()
        ? State.ACCEPTED : State.AUTOMATIC));
  }

  private static DreamReviewDbo decide(DreamReviewDbo review, State state) {
    return review.toBuilder().state(state).decided(Optional.of(Instant.now())).build();
  }
}
